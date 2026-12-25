package com.c207.drive

import android.os.Bundle
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.c207.drive.domain.LifecycleBound
import com.c207.drive.journal.BoardJournalOwner
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SettingsRepository
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.ui.compose.cockpit.CockpitApp
import com.c207.drive.ui.compose.cockpit.CockpitIntent
import com.c207.drive.ui.compose.cockpit.CockpitVehicleStateHolder
import com.c207.drive.ui.compose.cockpit.CockpitViewModel
import com.c207.drive.ui.compose.theme.CockpitComposeTheme
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.OemActionGate
import com.c207.drive.windowing.VirtualDisplayZoneHost
import com.c207.drive.windowing.ZoneFrameOverlay
import com.c207.drive.windowing.ZoneTransitionVeilOverlay
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var settingsBackupManager: com.c207.drive.system.SettingsBackupManager
    @Inject lateinit var boardJournalOwner: BoardJournalOwner
    @Inject lateinit var sysVarAdapter: SysVarAdapter
    @Inject lateinit var wifiAdbAdapter: WifiAdbAdapter
    @Inject lateinit var boardJournalServiceInjected: com.c207.drive.journal.BoardJournalService
    @Inject lateinit var vehicleStateHolder: CockpitVehicleStateHolder
    @Inject lateinit var quickControlsStateHolder: com.c207.drive.ui.controllers.QuickControlsStateHolder
    @Inject lateinit var journalStateHolder: com.c207.drive.ui.controllers.JournalStateHolder
    @Inject lateinit var debugDiagnosticsOwner: com.c207.drive.system.DebugDiagnosticsOwner
    private val cockpitViewModel: CockpitViewModel by viewModels {
        object : androidx.lifecycle.ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return CockpitViewModel(
                    vehicleStateHolder,
                    object : com.c207.drive.ui.compose.cockpit.CockpitSettingsSource {
                        override val settings = settingsRepository.settingsFlow()
                        override suspend fun update(transform: (DriveSettings) -> DriveSettings) = settingsRepository.update(transform)
                    },
                    quickControlsStateHolder,
                    journalStateHolder
                ) as T
            }
        }
    }

    private val settingsState = MutableStateFlow(DriveSettings())
    private val currentSettings: DriveSettings get() = settingsState.value
    private lateinit var oemGate: OemActionGate
    private lateinit var vdHostController: com.c207.drive.ui.controllers.VdHostController
    private lateinit var iEventServiceBridge: IEventServiceBridge
    private lateinit var telemetryController: TelemetryController
    private lateinit var debugToolsController: DebugToolsController
    private lateinit var platformActions: com.c207.drive.ui.controllers.PlatformActionsController

    @Volatile private var latestVehicleState: com.c207.drive.core.model.VehicleState = com.c207.drive.core.model.VehicleState()

    // Test hook: when set, onStart/onStop/onDestroy delegate to this list.
    @JvmField internal var testControllers: List<LifecycleBound>? = null

    private val runtimeControllers: List<LifecycleBound>
        get() = testControllers ?: listOf(
            object : LifecycleBound {
                override fun start() {
                    if (!telemetryRunning) {
                        telemetryRunning = true
                        telemetryController.start(accSleeping = oemGate.accSleeping() == true)
                    }
                }
                override fun stop() { /* telemetry stops on destroy */ }
                override fun release() {
                    if (telemetryRunning) {
                        telemetryController.stop()
                        telemetryRunning = false
                    }
                }
            },
            debugToolsController,
            object : LifecycleBound {
                override fun release() { if (::vdHostController.isInitialized) vdHostController.release() }
            }
        )

    private var telemetryRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)

        iEventServiceBridge = IEventServiceBridge(this, sysVarAdapter)
        oemGate = OemActionGate(this)
        platformActions = com.c207.drive.ui.controllers.PlatformActionsController(this, lifecycleScope, oemGate, sysVarAdapter, wifiAdbAdapter, iEventServiceBridge, quickControlsStateHolder)

        vdHostController = com.c207.drive.ui.controllers.VdHostController(
            context = this,
            settingsProvider = { currentSettings }
        )

        val runtimeFactory = com.c207.drive.app.MainRuntimeFactory()
        telemetryController = runtimeFactory.createTelemetry(
            activity = this,
            speedSource = currentSettings.speedSource,
            boardJournalService = boardJournalServiceInjected,
            onVehicleStateChanged = { state ->
                latestVehicleState = state
                vehicleStateHolder.update(state)
            }
        )

        debugToolsController = runtimeFactory.createDebugTools(
            activity = this,
            diagnosticsOwner = debugDiagnosticsOwner,
            getSettings = { currentSettings },
            setSettings = { updated ->
                updateSettings { it.copy(debugHttpEnabled = updated.debugHttpEnabled) }
            },
            stateSupplier = { latestVehicleState },
            diagnosticsEventsSupplier = { "" },
            vdSummarySupplier = { vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized" },
            eventServiceStatusSupplier = { iEventServiceBridge.summaryStatus() },
            eventServiceEventsSupplier = { iEventServiceBridge.recentEventsDump(120) },
            sysVarAdapter = sysVarAdapter,
            wifiAdbAdapter = wifiAdbAdapter
        )

        lifecycleScope.launch {
            settingsRepository.settingsFlow().collect { loaded ->
                settingsState.value = loaded
                if (::telemetryController.isInitialized) {
                    telemetryController.updateSpeedSource(loaded.speedSource)
                }
                if (::vdHostController.isInitialized && vdHostController.activeProfileId == null) {
                    vdHostController.applyProfile(loaded.activeProfileId)
                }
            }
        }

        setContent {
            CockpitComposeTheme {
                CockpitApp(
                    viewModel = cockpitViewModel,
                    vdHostFactory = ::createVdHostContainer,
                    onIntent = ::handleIntent
                )
            }
        }
        handleSceneIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        runtimeControllers.forEach { it.start() }
        if (::platformActions.isInitialized) platformActions.refreshQuickControlsState()
        if (::journalStateHolder.isInitialized) journalStateHolder.start()
        if (::vdHostController.isInitialized) vdHostController.restoreCurrentScene()
    }

    override fun onStop() {
        if (::journalStateHolder.isInitialized) journalStateHolder.stop()
        if (::vdHostController.isInitialized) vdHostController.stop()
        runtimeControllers.forEach { it.stop() }
        super.onStop()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSceneIntent(intent)
    }

    override fun onDestroy() {
        runtimeControllers.forEach { it.release() }
        super.onDestroy()
    }

    private fun updateSettings(transform: (DriveSettings) -> DriveSettings) {
        settingsState.value = transform(settingsState.value)
        lifecycleScope.launch(Dispatchers.IO) {
            settingsRepository.update(transform)
        }
    }

    private fun handleSceneIntent(intent: android.content.Intent?) {
        val profileId = intent?.getStringExtra("switch_profile") ?: return
        if (::vdHostController.isInitialized) vdHostController.applyProfile(profileId)
        updateSettings { it.copy(activeProfileId = profileId) }
    }

    private fun handleIntent(intent: CockpitIntent) {
        when (intent) {
            CockpitIntent.QuickActionScreenOff -> platformActions.screenOff()
            CockpitIntent.QuickActionOpenHeadUnitSettings -> platformActions.openHeadUnitSettings()
            CockpitIntent.QuickActionNightDrive -> platformActions.dimForNightDrive()
            CockpitIntent.QuickActionOpenAllSettings -> platformActions.openAllSettings()
            CockpitIntent.QuickActionToggleWifiAdb -> platformActions.toggleWifiAdb()
            CockpitIntent.QuickActionConnectPreferredWifi -> platformActions.connectPreferredWifi()
            is CockpitIntent.QuickActionSetBrightness -> platformActions.applyBrightness(intent.value)
            CockpitIntent.JournalAddMarker -> boardJournalServiceInjected.addEventMarker()
            CockpitIntent.JournalResetSmartJourney -> boardJournalServiceInjected.resetSmartJourney()
            CockpitIntent.JournalCalibrateTpms -> boardJournalServiceInjected.calibrateTpms { }
            CockpitIntent.JournalRequestRefresh -> boardJournalServiceInjected.requestRefresh()
            is CockpitIntent.SwitchScene -> {
                if (::vdHostController.isInitialized) vdHostController.applyProfile(intent.profileId)
                updateSettings { it.copy(activeProfileId = intent.profileId) }
            }
            else -> cockpitViewModel.onIntent(intent)
        }
    }

    private fun createVdHostContainer(context: android.content.Context): FrameLayout = vdHostController.createContainer()
}

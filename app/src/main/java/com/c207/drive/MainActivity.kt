package com.c207.drive

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.c207.drive.app.MainRuntimeFactory
import com.c207.drive.core.model.VehicleState
import com.c207.drive.domain.LifecycleBound
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SettingsRepository
import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.SettingsBackupManager
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.ui.compose.cockpit.CockpitSettingsSource
import com.c207.drive.ui.compose.cockpit.CockpitVehicleStateHolder
import com.c207.drive.ui.compose.cockpit.CockpitViewModel
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.ui.controllers.JournalStateHolder
import com.c207.drive.ui.controllers.PlatformActionsController
import com.c207.drive.ui.controllers.QuickControlsStateHolder
import com.c207.drive.ui.controllers.VdHostController
import com.c207.drive.ui.shell.CockpitShellBinder
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.OemActionGate
import com.c207.drive.vehicle.VehicleStatus
import dagger.hilt.android.AndroidEntryPoint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var settingsBackupManager: SettingsBackupManager
    @Inject lateinit var sysVarAdapter: SysVarAdapter
    @Inject lateinit var wifiAdbAdapter: WifiAdbAdapter
    @Inject lateinit var boardJournalService: BoardJournalService
    @Inject lateinit var vehicleStateHolder: CockpitVehicleStateHolder
    @Inject lateinit var quickControlsStateHolder: QuickControlsStateHolder
    @Inject lateinit var journalStateHolder: JournalStateHolder
    @Inject lateinit var debugDiagnosticsOwner: DebugDiagnosticsOwner

    private val cockpitViewModel: CockpitViewModel by viewModels {
        object : androidx.lifecycle.ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return CockpitViewModel(
                    vehicleStateHolder,
                    object : CockpitSettingsSource {
                        override val settings = settingsRepository.settingsFlow()
                        override suspend fun update(transform: (DriveSettings) -> DriveSettings) =
                            settingsRepository.update(transform)
                    },
                    quickControlsStateHolder,
                    journalStateHolder
                ) as T
            }
        }
    }

    private val settingsState = MutableStateFlow(DriveSettings())
    private val currentSettings: DriveSettings get() = settingsState.value
    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.US)
    private var recentAppsCache: List<String> = emptyList()
    private var clockShowsSpeed = false
    private var telemetryRunning = false
    @Volatile private var latestVehicleState: VehicleState = VehicleState()

    private lateinit var oemGate: OemActionGate
    private lateinit var vdHostController: VdHostController
    private lateinit var iEventServiceBridge: IEventServiceBridge
    private lateinit var telemetryController: TelemetryController
    private lateinit var debugToolsController: DebugToolsController
    private lateinit var platformActions: PlatformActionsController
    private lateinit var shellBinder: CockpitShellBinder

    @JvmField internal var testControllers: List<LifecycleBound>? = null

    private val clockTick = object : Runnable {
        override fun run() {
            val timeStr = clockFormat.format(Date())
            val status = VehicleStatus.from(latestVehicleState)
            val display = if (clockShowsSpeed && status.speed != null) "${status.speed} км/ч" else timeStr
            if (::shellBinder.isInitialized) {
                shellBinder.shellHost.updateClock(display)
                shellBinder.quickAndSettings.updateNightDrive(timeStr, status.speed)
            }
            clockHandler.postDelayed(this, 10_000L)
        }
    }

    private val runtimeControllers: List<LifecycleBound>
        get() = testControllers ?: listOf(
            object : LifecycleBound {
                override fun start() {
                    if (!telemetryRunning) {
                        telemetryRunning = true
                        iEventServiceBridge.start()
                        telemetryController.start(accSleeping = oemGate.accSleeping() == true)
                    }
                }
                override fun stop() = Unit
                override fun release() {
                    if (telemetryRunning) {
                        telemetryController.stop()
                        iEventServiceBridge.stop()
                        telemetryRunning = false
                    }
                }
            },
            debugToolsController,
            object : LifecycleBound {
                override fun release() {
                    if (::shellBinder.isInitialized) shellBinder.release()
                    if (::vdHostController.isInitialized) vdHostController.release()
                }
            }
        )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.statusBars() or androidx.core.view.WindowInsetsCompat.Type.navigationBars())
        }
        iEventServiceBridge = IEventServiceBridge(this, sysVarAdapter)
        oemGate = OemActionGate(this)
        platformActions = PlatformActionsController(this, lifecycleScope, oemGate, sysVarAdapter, wifiAdbAdapter, iEventServiceBridge, quickControlsStateHolder)
        vdHostController = VdHostController(context = this, settingsProvider = { currentSettings })
        val runtimeFactory = MainRuntimeFactory()
        telemetryController = runtimeFactory.createTelemetry(this, currentSettings.speedSource, boardJournalService) { state ->
            latestVehicleState = state
            vehicleStateHolder.update(state)
            runOnUiThread { if (::shellBinder.isInitialized) shellBinder.renderVehicle(VehicleStatus.from(state), state) }
        }
        debugToolsController = runtimeFactory.createDebugTools(
            this, debugDiagnosticsOwner, { currentSettings },
            { updated -> updateSettings { it.copy(debugHttpEnabled = updated.debugHttpEnabled) } },
            { latestVehicleState }, { iEventServiceBridge.recentEventsDump(120) },
            { vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized" },
            { iEventServiceBridge.summaryStatus() }, { iEventServiceBridge.recentEventsDump(120) },
            sysVarAdapter, wifiAdbAdapter
        )
        shellBinder = CockpitShellBinder(
            activity = this,
            settingsProvider = { currentSettings },
            updateSettings = ::updateSettings,
            vdHostController = vdHostController,
            boardJournalService = boardJournalService,
            debugToolsController = debugToolsController,
            platformActions = platformActions,
            iEventServiceBridge = iEventServiceBridge,
            latestVehicleState = { latestVehicleState },
            recentAppsProvider = { recentAppsCache },
            onRecordRecentApp = { pkg -> lifecycleScope.launch(Dispatchers.IO) { settingsRepository.recordRecentApp(pkg); recentAppsCache = settingsRepository.recentApps() } },
            onComandRequested = { platformActions.openHeadUnitSettings() },
            onClockToggleSpeed = { clockShowsSpeed = !clockShowsSpeed; clockTick.run() }
        )
        setContentView(shellBinder.attach().root)
        lifecycleScope.launch(Dispatchers.IO) { recentAppsCache = settingsRepository.recentApps() }
        lifecycleScope.launch {
            settingsRepository.settingsFlow().collect { loaded ->
                settingsState.value = loaded
                telemetryController.updateSpeedSource(loaded.speedSource)
                shellBinder.shellHost.applyTheme(loaded.cockpitTheme, loaded.cockpitAppearance, loaded.accentTheme, loaded.motionMode)
                shellBinder.quickAndSettings.renderSettings(loaded)
                shellBinder.applyActiveProfile(loaded.activeProfileId, persist = false)
            }
        }
        handleSceneIntent(intent)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::shellBinder.isInitialized) shellBinder.inputRouter.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        if (::shellBinder.isInitialized && shellBinder.inputRouter.onKeyDown(keyCode)) true else super.onKeyDown(keyCode, event)

    override fun onStart() {
        super.onStart()
        runtimeControllers.forEach { it.start() }
        clockHandler.post(clockTick)
        platformActions.refreshQuickControlsState()
        journalStateHolder.start()
        vdHostController.restoreCurrentScene()
    }

    override fun onStop() {
        clockHandler.removeCallbacks(clockTick)
        journalStateHolder.stop()
        vdHostController.stop()
        runtimeControllers.forEach { it.stop() }
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSceneIntent(intent)
    }

    override fun onDestroy() {
        clockHandler.removeCallbacks(clockTick)
        runtimeControllers.forEach { it.release() }
        super.onDestroy()
    }

    private fun handleSceneIntent(intent: Intent?) {
        val id = intent?.getStringExtra("switch_profile") ?: return
        if (::shellBinder.isInitialized) shellBinder.applyActiveProfile(id, persist = true)
    }

    private fun updateSettings(transform: (DriveSettings) -> DriveSettings) {
        settingsState.value = transform(settingsState.value)
        lifecycleScope.launch(Dispatchers.IO) { settingsRepository.update(transform) }
    }
}

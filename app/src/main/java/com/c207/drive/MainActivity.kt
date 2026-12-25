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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var settingsBackupManager: com.c207.drive.system.SettingsBackupManager
    @Inject lateinit var boardJournalOwner: BoardJournalOwner
    @Inject lateinit var sysVarAdapter: SysVarAdapter
    @Inject lateinit var wifiAdbAdapter: WifiAdbAdapter
    @Inject lateinit var boardJournalServiceInjected: com.c207.drive.journal.BoardJournalService

    private val vehicleStateHolder = CockpitVehicleStateHolder()
    private val cockpitViewModel: CockpitViewModel by viewModels {
        object : androidx.lifecycle.ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
                @Suppress("UNCHECKED_CAST")
                return CockpitViewModel(
                    vehicleStateHolder,
                    object : com.c207.drive.ui.compose.cockpit.CockpitSettingsSource {
                        override val settings = settingsRepository.settingsFlow()
                        override suspend fun update(transform: (DriveSettings) -> DriveSettings) = settingsRepository.update(transform)
                    }
                ) as T
            }
        }
    }

    private lateinit var settings: DriveSettings
    private lateinit var oemGate: OemActionGate
    private lateinit var vdHost: VirtualDisplayZoneHost
    private var zoneWindowController: com.c207.drive.ui.controllers.ZoneWindowController? = null
    private lateinit var zoneFrameOverlay: ZoneFrameOverlay
    private lateinit var veilOverlay: ZoneTransitionVeilOverlay
    private lateinit var iEventServiceBridge: IEventServiceBridge
    private lateinit var telemetryController: TelemetryController
    private lateinit var debugToolsController: DebugToolsController

    private var vdHostContainer: FrameLayout? = null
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
                override fun release() {
                    if (::vdHost.isInitialized) vdHost.release()
                    if (::zoneFrameOverlay.isInitialized) zoneFrameOverlay.hideAll()
                    if (::veilOverlay.isInitialized) veilOverlay.hideAllImmediate()
                }
            }
        )

    private var telemetryRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)

        settings = runBlocking { settingsRepository.load() }
        oemGate = OemActionGate(this)
        iEventServiceBridge = IEventServiceBridge(this, sysVarAdapter)

        zoneFrameOverlay = ZoneFrameOverlay(this)
        veilOverlay = ZoneTransitionVeilOverlay(this)

        telemetryController = TelemetryController(
            context = this,
            speedSource = settings.speedSource,
            onVehicleStateChanged = { state ->
                latestVehicleState = state
                vehicleStateHolder.update(state)
            },
            boardJournalService = boardJournalServiceInjected
        )

        debugToolsController = DebugToolsController(
            context = this,
            diagnosticsOwner = (application as com.c207.drive.app.C207DriveApp).debugDiagnosticsOwner,
            getSettings = { settings },
            setSettings = { updated ->
                settings = updated
                runBlocking { settingsRepository.save(updated) }
            },
            onMessage = { msg -> Toast.makeText(this, msg, Toast.LENGTH_SHORT).show() },
            stateSupplier = { latestVehicleState },
            diagnosticsEventsSupplier = { "" },
            vdSummarySupplier = { if (::vdHost.isInitialized) vdHost.diagnosticsSummary() else "vd:not-initialized" },
            eventServiceStatusSupplier = { iEventServiceBridge.summaryStatus() },
            eventServiceEventsSupplier = { iEventServiceBridge.recentEventsDump(120) },
            sysVarSnapshotSupplier = { sysVarAdapter.dumpSnapshot(this) },
            memorySnapshotSupplier = { com.c207.drive.system.SensorProbe.memorySummary(this) },
            adbStatusSupplier = { wifiAdbAdapter.probeStatus(checkSocket = true).formatLine() },
            runOnUi = { r -> runOnUiThread(r) },
            isUiAlive = { !isDestroyed && !isFinishing }
        )

        setContent {
            CockpitComposeTheme {
                CockpitApp(
                    viewModel = cockpitViewModel,
                    vdHostFactory = ::createVdHostContainer,
                    onIntent = ::handleIntent
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        runtimeControllers.forEach { it.start() }
    }

    override fun onStop() {
        runtimeControllers.forEach { it.stop() }
        super.onStop()
    }

    override fun onDestroy() {
        runtimeControllers.forEach { it.release() }
        super.onDestroy()
    }

    private fun handleIntent(intent: CockpitIntent) {
        when (intent) {
            CockpitIntent.QuickActionScreenOff -> screenOff()
            CockpitIntent.QuickActionOpenHeadUnitSettings -> openHeadUnitSettings()
            CockpitIntent.QuickActionNightDrive -> dimForNightDrive()
            CockpitIntent.QuickActionOpenAllSettings -> openAllSettings()
            CockpitIntent.QuickActionToggleWifiAdb -> toggleWifiAdb()
            CockpitIntent.QuickActionConnectPreferredWifi -> connectPreferredWifi()
            is CockpitIntent.QuickActionSetBrightness -> applyBrightness(intent.value)
            CockpitIntent.JournalAddMarker -> boardJournalServiceInjected.addEventMarker()
            CockpitIntent.JournalResetSmartJourney -> boardJournalServiceInjected.resetSmartJourney()
            CockpitIntent.JournalCalibrateTpms -> boardJournalServiceInjected.calibrateTpms { }
            CockpitIntent.JournalRequestRefresh -> boardJournalServiceInjected.requestRefresh()
            else -> cockpitViewModel.onIntent(intent)
        }
    }

    private fun screenOff() {
        val res = oemGate.triggerScreenOff()
        if (!res.success && !isDestroyed) {
            Toast.makeText(this, "Screen off failed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openHeadUnitSettings() {
        runCatching {
            startActivity(packageManager.getLaunchIntentForPackage("com.szchoiceway.settings"))
        }.onFailure {
            Toast.makeText(this, "Settings app not found", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAllSettings() {
        runCatching {
            startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS))
        }
    }

    private fun dimForNightDrive() {
        applyBrightness(10)
    }

    private fun toggleWifiAdb() {
        lifecycleScope.launch(Dispatchers.IO) {
            val res = if (wifiAdbAdapter.isTcpEnabled()) wifiAdbAdapter.disableTcp() else wifiAdbAdapter.enableTcp5555()
            val msg = res.getOrElse { "ADB error: ${it.message}" }
            withContext(Dispatchers.Main) {
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun connectPreferredWifi() {
        Toast.makeText(this, "Wi-Fi: auto-connect unavailable", Toast.LENGTH_SHORT).show()
    }

    private fun applyBrightness(value: Int) {
        val clamped = value.coerceIn(5, 100)
        lifecycleScope.launch(Dispatchers.IO) {
            val sysValue = ((clamped * 255f) / 100f).toInt().coerceIn(10, 255)
            runCatching {
                android.provider.Settings.System.putInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, sysValue)
            }
            val light = sysVarAdapter.readInt(this@MainActivity, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
            val key = when (light) {
                0 -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"
                1 -> "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT"
                else -> null
            }
            if (key != null) {
                if (iEventServiceBridge.putSettingInt(key, clamped)) iEventServiceBridge.commitSetting()
            }
            val day = sysVarAdapter.readInt(this@MainActivity, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS") ?: clamped
            val night = sysVarAdapter.readInt(this@MainActivity, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT") ?: clamped
            val nextDay = if (light == 0) clamped else day
            val nextNight = if (light == 1) clamped else night
            iEventServiceBridge.setBacklight(nextDay, nextNight)
        }
    }

    private fun createVdHostContainer(context: android.content.Context): FrameLayout {
        val container = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        vdHostContainer = container
        if (!::vdHost.isInitialized) {
            vdHost = VirtualDisplayZoneHost(
                this,
                container,
                onZoneTouched = { zoneId -> vdHost.setFocusedZone(zoneId) },
                onZoneClosed = { zoneId -> vdHost.hideZone(zoneId) }
            )
            vdHost.setDensityDpi(settings.vdDpi)
            zoneWindowController = com.c207.drive.ui.controllers.ZoneWindowController(
                host = vdHost,
                profileProvider = { id -> com.c207.drive.core.model.BuiltInProfiles.byId(id) },
                isOperationCurrent = { true }
            )
            container.post { applyDefaultSceneIfPossible() }
        }
        return container
    }

    private fun applyDefaultSceneIfPossible() {
        if (!::vdHost.isInitialized) return
        val w = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val h = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val leftW = (w * 0.7f).toInt().coerceIn(1, (w - 1).coerceAtLeast(1))
        val nav = settings.defaultNavPackage.ifBlank { "ru.yandex.yandexnavi" }
        val media = settings.preferredMediaPackage?.takeIf { it.isNotBlank() } ?: "com.yandex.music"
        val expected = linkedMapOf(
            "nav" to (nav to android.graphics.Rect(0, 0, leftW, h)),
            "media" to (media to android.graphics.Rect(leftW, 0, w, h))
        )
        runCatching { vdHost.applyZones(expected) }
    }
}

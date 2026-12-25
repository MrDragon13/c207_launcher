package com.c207.drive

import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.c207.drive.app.ActivityMediaAndPriorityHelper
import com.c207.drive.app.MainRuntimeFactory
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.VehicleState
import com.c207.drive.domain.LifecycleBound
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.media.AccSleepSessionGate
import com.c207.drive.media.MediaSessionController
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SettingsRepository
import com.c207.drive.settings.StartupMode
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.PreferredWifiController
import com.c207.drive.system.SettingsBackupManager
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.ui.compose.cockpit.CockpitVehicleStateHolder
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.ui.controllers.JournalStateHolder
import com.c207.drive.ui.controllers.MediaAutostartCoordinator
import com.c207.drive.ui.controllers.PlatformActionsController
import com.c207.drive.ui.controllers.QuickControlsStateHolder
import com.c207.drive.ui.controllers.VdHostController
import com.c207.drive.ui.shell.CockpitShellBinder
import com.c207.drive.vehicle.CanReading
import com.c207.drive.vehicle.EventCenterBridge
import com.c207.drive.vehicle.FactoryClimate
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.LiveFrameCache
import com.c207.drive.vehicle.McuLogObserver
import com.c207.drive.vehicle.OemActionGate
import com.c207.drive.vehicle.RawEventRecord
import com.c207.drive.vehicle.VehicleStatus
import com.c207.drive.windowing.WarmMusicDisplayHost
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

    private val settingsState = MutableStateFlow(DriveSettings())
    private val currentSettings: DriveSettings get() = settingsState.value
    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.US)
    private val rawFrameCache = LiveFrameCache()
    private var recentAppsCache: List<String> = emptyList()
    private var useCountsCache: Map<String, Long> = emptyMap()
    private var lastWifiStatus: String? = null
    private var accSleeping = false
    private var started = false
    private var initialSceneApplied = false
    private var pendingSceneIntentId: String? = null
    @Volatile private var latestVehicleState: VehicleState = VehicleState()

    private lateinit var oemGate: OemActionGate
    private lateinit var vdHostController: VdHostController
    private lateinit var iEventServiceBridge: IEventServiceBridge
    private lateinit var telemetryController: TelemetryController
    private lateinit var debugToolsController: DebugToolsController
    private lateinit var platformActions: PlatformActionsController
    private lateinit var mediaSessionController: MediaSessionController
    private lateinit var mediaAutostartCoordinator: MediaAutostartCoordinator
    private lateinit var preferredWifiController: PreferredWifiController
    private lateinit var warmMusicHost: WarmMusicDisplayHost
    private lateinit var mcuLogObserver: McuLogObserver
    private lateinit var eventCenterBridge: EventCenterBridge
    private lateinit var hardwareLifecycle: LifecycleBound
    private lateinit var shellBinder: CockpitShellBinder
    private lateinit var mediaAndPriority: ActivityMediaAndPriorityHelper
    private val accSleepSessionGate = AccSleepSessionGate()
    private var displayManager: DisplayManager? = null
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = onDisplayChanged(displayId)
        override fun onDisplayRemoved(displayId: Int) = onDisplayChanged(displayId)
        override fun onDisplayChanged(displayId: Int) { if (::mediaAndPriority.isInitialized && ::oemGate.isInitialized) mediaAndPriority.comandDisplayActive = oemGate.originalDisplayActive() == true }
    }
    private val updateFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null && ::mediaAndPriority.isInitialized) mediaAndPriority.verifyAndInstallSelectedApk(this, uri, settingsBackupManager) { busy -> if (::shellBinder.isInitialized) runOnUiThread { shellBinder.quickAndSettings.setUpdateApkBusy(busy) } } }
    private val journalBackupPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null && ::mediaAndPriority.isInitialized) mediaAndPriority.confirmAndRestoreJournalBackup(this, uri, boardJournalService) }

    @JvmField internal var testControllers: List<LifecycleBound>? = null

    private val clockTick = object : Runnable {
        override fun run() {
            val timeStr = clockFormat.format(Date())
            val status = VehicleStatus.from(latestVehicleState)
            val showSpeed = currentSettings.clockShowsSpeed
            val display = if (showSpeed) status.speed?.let { "$it км/ч" } ?: "— км/ч" else timeStr
            if (::shellBinder.isInitialized) {
                shellBinder.shellHost.updateClock(display, stale = showSpeed && status.speedStale)
                shellBinder.shellHost.updateNetworkBadgeFromContext(this@MainActivity)
                shellBinder.quickAndSettings.updateNightDrive(timeStr, status.speed)
            }
            clockHandler.removeCallbacks(this); clockHandler.postDelayed(this, 10_000L)
        }
    }

    private val runtimeControllers: List<LifecycleBound>
        get() = testControllers ?: listOf(hardwareLifecycle, debugToolsController)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false); hideSystemBars()
        initRuntime()
        setContentView(shellBinder.attach().root)
        displayManager = getSystemService(DisplayManager::class.java)?.also { it.registerDisplayListener(displayListener, clockHandler) }
        observeState()
        handleSceneIntent(intent)
        debugToolsController.handleDebugIntent(intent)
    }

    private fun initRuntime() {
        val factory = MainRuntimeFactory()
        iEventServiceBridge = IEventServiceBridge(this, sysVarAdapter) { connected ->
            if (connected) lifecycleScope.launch(Dispatchers.IO) { iEventServiceBridge.readGearType()?.let { g -> runOnUiThread { telemetryController.updateCanState(CanReading.Gear(g)) } } }
            runOnUiThread { if (::shellBinder.isInitialized) shellBinder.onServiceConnectionChanged() }
        }
        oemGate = OemActionGate(this)
        accSleeping = oemGate.accSleeping() == true
        accSleepSessionGate.sync(accSleeping)
        preferredWifiController = factory.createPreferredWifiController(this) { status ->
            lastWifiStatus = status
            runOnUiThread { if (::shellBinder.isInitialized) shellBinder.quickAndSettings.renderQuickControls(quickControlsStateHolder.state.value.brightnessPercent, status) }
        }
        warmMusicHost = factory.createWarmMusicHost(this)
        mediaSessionController = factory.createMediaSessionController(this, { ms -> runOnUiThread { if (::shellBinder.isInitialized) shellBinder.renderMedia(ms) } }, { if (::mediaAutostartCoordinator.isInitialized) mediaAutostartCoordinator.onUserPaused() }, { if (::mediaAutostartCoordinator.isInitialized) mediaAutostartCoordinator.onPlaybackStarted() })
        mediaAndPriority = ActivityMediaAndPriorityHelper(mediaSessionController, { if (::mediaAutostartCoordinator.isInitialized) mediaAutostartCoordinator.onAccSleepStarted() }, { mediaAndPriority.hasPriorityTakeover() }, { accSleeping }).apply { this.accSleeping = this@MainActivity.accSleeping }
        mediaAutostartCoordinator = factory.createMediaAutostartCoordinator(this, { currentSettings }, { ShellStateV3(accSleeping = accSleeping, oemCameraActive = mediaAndPriority.oemCameraActive, systemCallActive = mediaAndPriority.systemCallActive, comandDisplayActive = mediaAndPriority.comandDisplayActive) }, { started && !isDestroyed && !mediaAndPriority.hasPriorityTakeover() }, mediaSessionController, warmMusicHost)
        platformActions = PlatformActionsController(this, lifecycleScope, oemGate, sysVarAdapter, wifiAdbAdapter, iEventServiceBridge, quickControlsStateHolder, preferredWifiController)
        vdHostController = VdHostController(this, { currentSettings }, { factory.createDisplayLayout(this) }, profileResolver = { id -> if (::shellBinder.isInitialized) shellBinder.resolveVdProfile(id) else currentSettings.profile(id) }, onZoneClosedListener = { z -> runOnUiThread { if (::shellBinder.isInitialized) shellBinder.onZoneClosed(z) } }, onZoneTouchedListener = { z -> if (::shellBinder.isInitialized) shellBinder.onZoneTouched(z) })
        telemetryController = factory.createTelemetry(this, currentSettings.speedSource, boardJournalService) { state ->
            latestVehicleState = state; vehicleStateHolder.update(state); if (::debugToolsController.isInitialized) debugToolsController.publishSnapshot(state)
            runOnUiThread { if (::shellBinder.isInitialized) { shellBinder.renderVehicle(VehicleStatus.from(state), state); if (currentSettings.clockShowsSpeed) { clockHandler.removeCallbacks(clockTick); clockHandler.post(clockTick) } } }
        }
        mcuLogObserver = factory.createMcuLogObserver(rawFrameCache, ::recordFactoryFrame, { f -> if (!isDestroyed && !accSleeping && iEventServiceBridge.ownsCan1Stream()) { telemetryController.onRawCanBatch(f); true } else false }, { f, ts -> if (!isDestroyed) { val o = !accSleeping && iEventServiceBridge.ownsCan1Stream(); boardJournalService.setCanStreamOwned(o); if (o) { telemetryController.onRawCanObserved(f, SystemClock.elapsedRealtime()); boardJournalService.onRawCanBatch(f, ts) } } }, { ws, ts -> if (!isDestroyed && !accSleeping && iEventServiceBridge.ownsCan1Stream()) boardJournalService.onHighRateWheelSpeeds(ws.frontLeftKmh, ws.frontRightKmh, ws.rearLeftKmh, ws.rearRightKmh, ts) })
        eventCenterBridge = factory.createEventCenterBridge(this, ::recordFactoryFrame, { val s = currentSettings; lifecycleScope.launch(Dispatchers.IO) { settingsRepository.saveConfirmed(s) }; boardJournalService.onAccSleeping(true) }, telemetryController::updateCanState, ::handleAccSleepChanged, { a -> mediaAndPriority.systemCallActive = a }, { oemGate.bluetoothCallStatus() }, { mediaAndPriority.comandDisplayActive = oemGate.originalDisplayActive() == true }, { mediaAndPriority.oemCameraActive = true; if (::shellBinder.isInitialized) shellBinder.quickAndSettings.exitNightDrive(false) }, { mediaAndPriority.oemCameraActive = false; if (currentSettings.autoRestoreAfter360 && ::shellBinder.isInitialized) runOnUiThread { shellBinder.applyActiveProfile(currentSettings.activeProfileId, false) } }, { if (::shellBinder.isInitialized) shellBinder.inputRouter.onKnobAction(it) }, { runOnUiThread { if (::shellBinder.isInitialized) shellBinder.refreshDiagnosticEventsIfVisible() } }, { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_NEXT, "can") }, { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "can") }, { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "can") }, { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PLAY, "can") }, { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PAUSE, "can") })
        debugToolsController = factory.createDebugTools(this, debugDiagnosticsOwner, { currentSettings }, { u -> updateSettings { it.copy(debugHttpEnabled = u.debugHttpEnabled) } }, { latestVehicleState }, { if (::shellBinder.isInitialized) shellBinder.buildDiagnosticsSummary() else "" }, { eventCenterBridge.getRecentLogs().joinToString("\n") }, { vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized" }, { iEventServiceBridge.summaryStatus() }, { iEventServiceBridge.recentEventsDump(120) }, sysVarAdapter, wifiAdbAdapter, rawFrameCache, { if (::shellBinder.isInitialized) shellBinder.refreshDiagnosticsIfVisible() })
        hardwareLifecycle = factory.createHardwareLifecycle(iEventServiceBridge, telemetryController, mcuLogObserver, eventCenterBridge, mediaSessionController, mediaAutostartCoordinator, preferredWifiController, warmMusicHost, { accSleeping }, { currentSettings.preferredWifiAutoConnect }, { if (::shellBinder.isInitialized) shellBinder.release(); if (::vdHostController.isInitialized) vdHostController.release() })
        shellBinder = CockpitShellBinder(
            this, lifecycleScope, { currentSettings }, ::updateSettings, vdHostController,
            boardJournalService, debugToolsController, platformActions, settingsBackupManager,
            wifiAdbAdapter, iEventServiceBridge, mediaSessionController, { latestVehicleState },
            { recentAppsCache }, { useCountsCache }, { eventCenterBridge.getRecentLogs().joinToString("\n") },
            { enabled -> mcuLogObserver.highRateWheelEnabled = enabled },
            { pkg -> lifecycleScope.launch(Dispatchers.IO) { settingsRepository.recordRecentApp(pkg); refreshAppUsageCaches() } },
            { oemGate.openComand() },
            { updateSettings { it.copy(clockShowsSpeed = !it.clockShowsSpeed) }; clockHandler.removeCallbacks(clockTick); clockHandler.post(clockTick) },
            { if (::mediaAutostartCoordinator.isInitialized) mediaAutostartCoordinator.diagnosticsSummary() else "idle" },
            onRequestUpdateApkPicker = { updateFilePicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) },
            onRequestJournalBackupPicker = { journalBackupPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
            onOpenCamera360 = { oemGate.openCamera360() },
            onHardwareMediaKey = { key, src, rep -> mediaAndPriority.handleHardwareMedia(key, src, repeatCount = rep) },
            onThirdPartyMediaChanged = { active -> if (::eventCenterBridge.isInitialized) eventCenterBridge.notifyThirdPartyMediaActive(active) },
            wifiStatusProvider = { lastWifiStatus }, rawFrameCacheProvider = { rawFrameCache },
            onTransactionalSettingsImport = { loaded, done ->
                val prev = currentSettings
                lifecycleScope.launch(Dispatchers.IO) {
                    val ok = settingsRepository.saveConfirmed(loaded)
                    runOnUiThread { if (ok) { settingsState.value = loaded; done(true) } else lifecycleScope.launch(Dispatchers.IO) { settingsRepository.saveConfirmed(prev); runOnUiThread { done(false) } } }
                }
            }
        )
    }

    private fun observeState() {
        lifecycleScope.launch(Dispatchers.IO) {
            settingsRepository.pendingHostImport()?.let { rollback -> settingsRepository.finishHostImport(rollback) }
            refreshAppUsageCaches()
        }
        lifecycleScope.launch { quickControlsStateHolder.state.collect { qc -> shellBinder.quickAndSettings.renderQuickControls(qc.brightnessPercent, lastWifiStatus) } }
        lifecycleScope.launch {
            settingsRepository.settingsFlow().collect { loaded ->
                settingsState.value = loaded
                telemetryController.updateSpeedSource(loaded.speedSource)
                telemetryController.updateWindowSmartLogic(loaded.windowSmartLogic)
                vdHostController.vdHost?.setDensityDpi(loaded.vdDpi)
                mediaAutostartCoordinator.onSettingChanged()
                debugToolsController.syncHttp()
                shellBinder.applyTheme(loaded.cockpitTheme, loaded.cockpitAppearance, loaded.accentTheme, loaded.motionMode)
                shellBinder.quickAndSettings.renderSettings(loaded)
                if (!initialSceneApplied) {
                    initialSceneApplied = true
                    val target = pendingSceneIntentId ?: if (loaded.startupMode == StartupMode.DRIVING_7030) BuiltInProfiles.ID_CITY_70_30 else loaded.activeProfileId
                    pendingSceneIntentId = null
                    shellBinder.applyActiveProfile(target, persist = false)
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::shellBinder.isInitialized && shellBinder.inputRouter.onTouchEvent(ev)) { MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }.also { super.dispatchTouchEvent(it); it.recycle() }; return true }
        return super.dispatchTouchEvent(ev)
    }
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK && started && event.action == KeyEvent.ACTION_UP && !event.isCanceled && ::shellBinder.isInitialized && event.eventTime - event.downTime >= android.view.ViewConfiguration.getLongPressTimeout()) { shellBinder.openApplicationsOverlay(); return true }
        return super.dispatchKeyEvent(event)
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean = if (::shellBinder.isInitialized && shellBinder.inputRouter.onKeyDown(keyCode, event?.repeatCount ?: 0)) true else super.onKeyDown(keyCode, event)
    override fun onStart() { super.onStart(); started = true; runtimeControllers.forEach { it.start() }; clockHandler.removeCallbacks(clockTick); clockHandler.post(clockTick); platformActions.refreshQuickControlsState(); journalStateHolder.start(); if (initialSceneApplied) vdHostController.restoreCurrentScene(pendingSceneIntentId); mediaAutostartCoordinator.onLauncherReady() }
    override fun onResume() { super.onResume(); hideSystemBars(); mediaAutostartCoordinator.onResume(accSleeping) }
    override fun onPostResume() { super.onPostResume(); if (!initialSceneApplied && ::shellBinder.isInitialized) shellBinder.ensureInitialLayout() }
    override fun onPause() { if (::shellBinder.isInitialized) shellBinder.stopBlinker(); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemBars() }
    private fun hideSystemBars() { WindowInsetsControllerCompat(window, window.decorView).apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; show(WindowInsetsCompat.Type.statusBars()); hide(WindowInsetsCompat.Type.navigationBars()) } }
    override fun onStop() { started = false; clockHandler.removeCallbacks(clockTick); if (::platformActions.isInitialized) platformActions.restoreNightDriveBrightness(); journalStateHolder.stop(); vdHostController.stop(); runtimeControllers.forEach { it.stop() }; super.onStop() }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_RUNNING_LOW && ::vdHostController.isInitialized) vdHostController.vdHost?.let { vd -> vd.releaseInactiveZones(setOfNotNull("nav".takeIf { vd.activePackageForZone("nav") != null }, "media".takeIf { vd.activePackageForZone("media") != null })) } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handleSceneIntent(intent); if (::debugToolsController.isInitialized) debugToolsController.handleDebugIntent(intent) }
    override fun onDestroy() { clockHandler.removeCallbacks(clockTick); displayManager?.unregisterDisplayListener(displayListener); if (::platformActions.isInitialized) platformActions.restoreNightDriveBrightness(); if (::mediaAndPriority.isInitialized) mediaAndPriority.release(); runtimeControllers.forEach { it.release() }; super.onDestroy() }

    private suspend fun refreshAppUsageCaches() { recentAppsCache = settingsRepository.recentApps(); useCountsCache = settingsRepository.appUseCounts() }
    private fun handleAccSleepChanged(sleeping: Boolean) {
        val sleepStarted = accSleepSessionGate.onOemAccSleepState(sleeping)
        accSleeping = sleeping; mediaAndPriority.accSleeping = sleeping; telemetryController.setAccSleeping(sleeping); boardJournalService.onAccSleeping(sleeping)
        if (sleeping) { if (::shellBinder.isInitialized) shellBinder.quickAndSettings.exitNightDrive(animate = false); if (sleepStarted) mediaAutostartCoordinator.onAccSleepStarted(); mediaSessionController.pauseForSuspend() }
        else { mediaAutostartCoordinator.onAccWake(); if (currentSettings.autoRestoreAfterAcc && ::shellBinder.isInitialized) runOnUiThread { shellBinder.applyActiveProfile(currentSettings.activeProfileId, persist = false) } }
    }
    private fun recordFactoryFrame(bytes: ByteArray) { val kind = if (FactoryClimate.decode(bytes) != null) "AIR" else "MCU"; iEventServiceBridge.recordExternal(RawEventRecord(kind, 0, 0, 0, IEventServiceBridge.formatHex(bytes), null, SystemClock.elapsedRealtime())); telemetryController.updateCanState(CanReading.Raw(bytes)) }
    private fun handleSceneIntent(intent: Intent?) { val id = intent?.getStringExtra("switch_profile") ?: return; pendingSceneIntentId = id; if (::shellBinder.isInitialized) { initialSceneApplied = true; shellBinder.applyActiveProfile(id, persist = true) } }
    private fun updateSettings(transform: (DriveSettings) -> DriveSettings) { settingsState.value = transform(settingsState.value); lifecycleScope.launch(Dispatchers.IO) { settingsRepository.update(transform) } }
}

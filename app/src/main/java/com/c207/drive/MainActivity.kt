package com.c207.drive

import android.app.Activity
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.*
import android.view.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.c207.drive.app.*
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.VehicleState
import com.c207.drive.domain.LifecycleBound
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.media.AccSleepSessionGate
import com.c207.drive.settings.*
import com.c207.drive.system.*
import com.c207.drive.ui.compose.cockpit.CockpitVehicleStateHolder
import com.c207.drive.ui.controllers.JournalStateHolder
import com.c207.drive.ui.controllers.QuickControlsStateHolder
import com.c207.drive.vehicle.*
import dagger.hilt.android.AndroidEntryPoint
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : AppCompatActivity(), MainRuntimeHost {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject override lateinit var settingsBackupManager: SettingsBackupManager
    @Inject override lateinit var sysVarAdapter: SysVarAdapter
    @Inject override lateinit var wifiAdbAdapter: WifiAdbAdapter
    @Inject override lateinit var boardJournalService: BoardJournalService
    @Inject lateinit var vehicleStateHolder: CockpitVehicleStateHolder
    @Inject override lateinit var quickControlsStateHolder: QuickControlsStateHolder
    @Inject lateinit var journalStateHolder: JournalStateHolder
    @Inject override lateinit var debugDiagnosticsOwner: DebugDiagnosticsOwner
    @Inject override lateinit var vehicleStateStore: com.c207.drive.vehicle.domain.VehicleStateStore

    private val settingsState = MutableStateFlow(DriveSettings())
    override val activity: Activity get() = this
    override val scope: CoroutineScope get() = lifecycleScope
    override val currentSettings: DriveSettings get() = settingsState.value
    override val rawFrameCache = LiveFrameCache()
    override var recentAppsCache: List<String> = emptyList()
    override var useCountsCache: Map<String, Long> = emptyMap()
    override var lastWifiStatus: String? = null
    override var isAccSleeping = false
    override var isStarted = false
    @Volatile override var latestVehicleState: VehicleState = VehicleState()

    private val clockHandler = Handler(Looper.getMainLooper())
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.US)
    private val accSleepSessionGate = AccSleepSessionGate()
    private var initialSceneApplied = false
    private var pendingSceneIntentId: String? = null
    private lateinit var runtime: MainActivityRuntime
    private val hasRuntime: Boolean get() = ::runtime.isInitialized
    private val oemGate get() = runtime.oemGate
    private val iEventServiceBridge get() = runtime.iEventServiceBridge
    private val mcuLogObserver get() = runtime.mcuLogObserver
    private val eventCenterBridge get() = runtime.eventCenterBridge
    private val mediaSessionController get() = runtime.mediaSessionController
    private val mediaAutostartCoordinator get() = runtime.mediaAutostartCoordinator
    private val preferredWifiController get() = runtime.preferredWifiController
    private val warmMusicHost get() = runtime.warmMusicHost
    private val shellBinder get() = runtime.shellBinder
    private val vdHostController get() = runtime.vdHostController
    private val debugToolsController get() = runtime.debugToolsController
    private val platformActions get() = runtime.platformActions
    private val mediaAndPriority get() = runtime.mediaAndPriority
    private val telemetryController get() = runtime.telemetryController
    private var displayManager: DisplayManager? = null

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = onDisplayChanged(displayId)
        override fun onDisplayRemoved(displayId: Int) = onDisplayChanged(displayId)
        override fun onDisplayChanged(displayId: Int) {
            if (hasRuntime) mediaAndPriority.comandDisplayActive = oemGate.originalDisplayActive() == true
        }
    }

    private val updateFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || !hasRuntime) return@registerForActivityResult
        mediaAndPriority.verifyAndInstallSelectedApk(this, uri, settingsBackupManager) { busy ->
            runOnUiThread { if (hasRuntime) shellBinder.quickAndSettings.setUpdateApkBusy(busy) }
        }
    }

    private val journalBackupPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || !hasRuntime) return@registerForActivityResult
        mediaAndPriority.confirmAndRestoreJournalBackup(this, uri, boardJournalService)
    }

    @JvmField internal var testControllers: List<LifecycleBound>? = null

    private val clockTick = object : Runnable {
        override fun run() {
            val timeStr = clockFormat.format(Date())
            val status = VehicleStatus.from(latestVehicleState)
            val showSpeed = currentSettings.clockShowsSpeed
            val display = if (showSpeed) status.speed?.let { "$it км/ч" } ?: "— км/ч" else timeStr
            if (hasRuntime) {
                shellBinder.shellHost.updateClock(display, stale = showSpeed && status.speedStale)
                shellBinder.shellHost.updateNetworkBadgeFromContext(this@MainActivity)
                shellBinder.quickAndSettings.updateNightDrive(timeStr, status.speed)
            }
            clockHandler.removeCallbacks(this)
            clockHandler.postDelayed(this, 10_000L)
        }
    }

    private val runtimeControllers: List<LifecycleBound>
        get() = testControllers ?: listOf(runtime.hardwareLifecycle, debugToolsController)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        hideSystemBars()
        runtime = MainRuntimeWiring.createRuntime(this)
        setContentView(shellBinder.attach().root)
        displayManager = getSystemService(DisplayManager::class.java)
            ?.also { it.registerDisplayListener(displayListener, clockHandler) }
        observeState()
        handleSceneIntent(intent)
        debugToolsController.handleDebugIntent(intent)
    }

    private fun observeState() {
        lifecycleScope.launch(Dispatchers.IO) {
            settingsRepository.pendingHostImport()?.let { settingsRepository.finishHostImport(it) }
            refreshAppUsageCaches()
        }
        lifecycleScope.launch {
            quickControlsStateHolder.state.collect { qc ->
                shellBinder.quickAndSettings.renderQuickControls(qc.brightnessPercent, lastWifiStatus)
            }
        }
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
                    val target = pendingSceneIntentId
                        ?: if (loaded.startupMode == StartupMode.DRIVING_7030) BuiltInProfiles.ID_CITY_70_30 else loaded.activeProfileId
                    pendingSceneIntentId = null
                    shellBinder.applyActiveProfile(target, persist = false)
                }
            }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (hasRuntime && shellBinder.inputRouter.onTouchEvent(ev)) {
            MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }.also { super.dispatchTouchEvent(it); it.recycle() }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val longBack = event.keyCode == KeyEvent.KEYCODE_BACK && isStarted && event.action == KeyEvent.ACTION_UP &&
            !event.isCanceled && event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
        if (longBack && hasRuntime) { shellBinder.openApplicationsOverlay(); return true }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        if (hasRuntime && shellBinder.inputRouter.onKeyDown(keyCode, event?.repeatCount ?: 0)) true else super.onKeyDown(keyCode, event)

    override fun onStart() {
        super.onStart(); isStarted = true; runtimeControllers.forEach { it.start() }
        clockHandler.removeCallbacks(clockTick); clockHandler.post(clockTick)
        platformActions.refreshQuickControlsState(); journalStateHolder.start()
        if (initialSceneApplied) vdHostController.restoreCurrentScene(pendingSceneIntentId)
        mediaAutostartCoordinator.onLauncherReady()
    }

    override fun onResume() { super.onResume(); hideSystemBars(); mediaAutostartCoordinator.onResume(isAccSleeping) }
    override fun onPostResume() { super.onPostResume(); if (!initialSceneApplied && hasRuntime) shellBinder.ensureInitialLayout() }
    override fun onPause() { if (hasRuntime) shellBinder.stopBlinker(); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemBars() }
    private fun hideSystemBars() = WindowInsetsControllerCompat(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        show(WindowInsetsCompat.Type.statusBars()); hide(WindowInsetsCompat.Type.navigationBars())
    }
    override fun onStop() {
        isStarted = false; clockHandler.removeCallbacks(clockTick)
        if (hasRuntime) platformActions.restoreNightDriveBrightness()
        journalStateHolder.stop(); vdHostController.stop(); runtimeControllers.forEach { it.stop() }; super.onStop()
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level < TRIM_MEMORY_RUNNING_LOW || !hasRuntime) return
        vdHostController.vdHost?.let { vd ->
            val keep = setOfNotNull("nav".takeIf { vd.activePackageForZone("nav") != null }, "media".takeIf { vd.activePackageForZone("media") != null })
            vd.releaseInactiveZones(keep)
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); handleSceneIntent(intent)
        if (hasRuntime) debugToolsController.handleDebugIntent(intent)
    }
    override fun onDestroy() {
        clockHandler.removeCallbacks(clockTick); displayManager?.unregisterDisplayListener(displayListener)
        if (hasRuntime) { platformActions.restoreNightDriveBrightness(); mediaAndPriority.release() }
        runtimeControllers.forEach { it.release() }; super.onDestroy()
    }

    override fun updateSettings(transform: (DriveSettings) -> DriveSettings) {
        settingsState.value = transform(settingsState.value)
        lifecycleScope.launch(Dispatchers.IO) { settingsRepository.update(transform) }
    }
    override suspend fun saveSettingsConfirmed(settings: DriveSettings): Boolean = settingsRepository.saveConfirmed(settings)
    override fun onVehicleStateUpdated(state: VehicleState) {
        latestVehicleState = state; vehicleStateHolder.update(state)
        if (currentSettings.clockShowsSpeed) runOnUiThread { clockHandler.removeCallbacks(clockTick); clockHandler.post(clockTick) }
    }
    override fun onRecordRecentApp(pkg: String) {
        lifecycleScope.launch(Dispatchers.IO) { settingsRepository.recordRecentApp(pkg); refreshAppUsageCaches() }
    }
    override fun onWifiStatusChanged(status: String) { lastWifiStatus = status }
    override fun onSeedAccSleeping(sleeping: Boolean) { isAccSleeping = sleeping; accSleepSessionGate.sync(sleeping) }
    override fun onComandRequested() { oemGate.openComand() }
    override fun onToggleClockSpeed() {
        updateSettings { it.copy(clockShowsSpeed = !it.clockShowsSpeed) }
        clockHandler.removeCallbacks(clockTick); clockHandler.post(clockTick)
    }
    override fun onRequestUpdateApkPicker() = updateFilePicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
    override fun onRequestJournalBackupPicker() = journalBackupPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
    override fun onTransactionalSettingsImport(loaded: DriveSettings, done: (Boolean) -> Unit) {
        val prev = currentSettings
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = settingsRepository.saveConfirmed(loaded)
            if (ok) runOnUiThread { settingsState.value = loaded; done(true) }
            else { settingsRepository.saveConfirmed(prev); runOnUiThread { done(false) } }
        }
    }
    override fun onAccSleepChanged(sleeping: Boolean) {
        val sleepStarted = accSleepSessionGate.onOemAccSleepState(sleeping)
        isAccSleeping = sleeping; mediaAndPriority.accSleeping = sleeping
        telemetryController.setAccSleeping(sleeping); boardJournalService.onAccSleeping(sleeping)
        if (sleeping) {
            if (hasRuntime) shellBinder.quickAndSettings.exitNightDrive(animate = false)
            if (sleepStarted) mediaAutostartCoordinator.onAccSleepStarted(); mediaSessionController.pauseForSuspend()
        } else {
            mediaAutostartCoordinator.onAccWake()
            if (currentSettings.autoRestoreAfterAcc && hasRuntime) runOnUiThread { shellBinder.applyActiveProfile(currentSettings.activeProfileId, false) }
        }
    }
    override fun onFactoryFrame(bytes: ByteArray) {
        val kind = if (FactoryClimate.decode(bytes) != null) "AIR" else "MCU"
        iEventServiceBridge.recordExternal(RawEventRecord(kind, 0, 0, 0, IEventServiceBridge.formatHex(bytes), null, SystemClock.elapsedRealtime()))
        telemetryController.updateCanState(CanReading.Raw(bytes))
    }
    private suspend fun refreshAppUsageCaches() { recentAppsCache = settingsRepository.recentApps(); useCountsCache = settingsRepository.appUseCounts() }
    private fun handleSceneIntent(intent: Intent?) {
        val id = intent?.getStringExtra("switch_profile") ?: return; pendingSceneIntentId = id
        if (hasRuntime) { initialSceneApplied = true; shellBinder.applyActiveProfile(id, persist = true) }
    }
}

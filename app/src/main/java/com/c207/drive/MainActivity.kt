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
import com.c207.drive.core.model.VehicleState
import com.c207.drive.domain.LifecycleBound
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.settings.*
import com.c207.drive.system.*
import com.c207.drive.ui.compose.cockpit.CockpitVehicleStateHolder
import com.c207.drive.ui.controllers.JournalStateHolder
import com.c207.drive.ui.controllers.QuickControlsStateHolder
import com.c207.drive.vehicle.*
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged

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
    private val session by lazy { RuntimeSession(this, runtime) }
    private lateinit var runtime: MainActivityRuntime
    private val hasRuntime: Boolean get() = ::runtime.isInitialized
    private val oemGate get() = runtime.oemGate
    private val shellBinder get() = runtime.shellBinder
    private val mediaAndPriority get() = runtime.mediaAndPriority
    private var displayManager: DisplayManager? = null

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = onDisplayChanged(displayId)
        override fun onDisplayRemoved(displayId: Int) = onDisplayChanged(displayId)
        override fun onDisplayChanged(displayId: Int) {
            if (hasRuntime) syncDisplay()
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

    private val clockTick = CockpitClock(clockHandler, { isStarted }, { latestVehicleState },
        { currentSettings.clockShowsSpeed }, { shellBinder }, this)

    private val runtimeControllers: List<LifecycleBound>
        get() = testControllers ?: listOf(runtime.hardwareLifecycle, runtime.debugToolsController)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        hideSystemBars()
        runtime = MainRuntimeWiring.createRuntime(this)
        setContentView(shellBinder.attach().container)
        displayManager = getSystemService(DisplayManager::class.java)
            ?.also { it.registerDisplayListener(displayListener, clockHandler) }
        observeState()
        handleSceneIntent(intent)
        runtime.debugToolsController.handleDebugIntent(intent)
    }

    private fun observeState() {
        lifecycleScope.launch(Dispatchers.IO) {
            refreshAppUsageCaches()
        }
        lifecycleScope.launch {
            quickControlsStateHolder.state.collect { qc ->
                shellBinder.quickAndSettings.renderQuickControls(qc.brightnessPercent, lastWifiStatus)
            }
        }
        lifecycleScope.launch {
            if (!settingsRepository.recoverHostImport()) {
                android.widget.Toast.makeText(this@MainActivity, "Не удалось восстановить настройки", 1).show()
                return@launch
            }
            settingsRepository.settingsFlow().distinctUntilChanged().collect { loaded ->
                val refreshApps = !session.settingsReady || currentSettings.showSystemApps != loaded.showSystemApps
                settingsState.value = loaded
                if (refreshApps) shellBinder.catalogController.reloadInstalledApps()
                runtime.telemetryController.updateSpeedSource(loaded.speedSource)
                runtime.telemetryController.updateWindowSmartLogic(loaded.windowSmartLogic)
                runtime.vdHostController.vdHost?.setDensityDpi(loaded.vdDpi)
                runtime.mediaAutostartCoordinator.onSettingChanged()
                runtime.debugToolsController.syncHttp()
                shellBinder.applyTheme(loaded.cockpitTheme, loaded.cockpitAppearance, loaded.accentTheme, loaded.motionMode)
                shellBinder.quickAndSettings.renderSettings(loaded)
                session.settingsReady = true
                onPriorityChanged()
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
        if (isStarted && hasRuntime && shellBinder.dispatchPhysicalKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        if (hasRuntime && shellBinder.inputRouter.onKeyDown(keyCode, event?.repeatCount ?: 0)) true else super.onKeyDown(keyCode, event)

    override fun onStart() {
        super.onStart()
        oemGate.accSleeping()?.let { if (it != isAccSleeping) onAccSleepChanged(it) }
        syncDisplay()
        runtimeControllers.forEach { it.start() }
        isStarted = true
        shellBinder.setForeground(true)
        clockHandler.post(clockTick)
        runtime.platformActions.refreshQuickControlsState()
        journalStateHolder.start()
        onPriorityChanged()
    }

    override fun onResume() {
        super.onResume()
        shellBinder.setResumed(true)
        hideSystemBars()
        if (session.settingsReady && !mediaAndPriority.hasPriorityTakeover()) runtime.mediaAutostartCoordinator.onResume(false)
    }
    override fun onPause() { if (hasRuntime) shellBinder.setResumed(false); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) hideSystemBars() }
    private fun hideSystemBars() = WindowInsetsControllerCompat(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        show(WindowInsetsCompat.Type.statusBars()); hide(WindowInsetsCompat.Type.navigationBars())
    }
    override fun onStop() {
        isStarted = false; clockHandler.removeCallbacks(clockTick)
        shellBinder.setForeground(false)
        session.stop()
        shellBinder.quickAndSettings.exitNightDrive(false)
        runtime.platformActions.restoreNightDriveBrightness()
        journalStateHolder.stop(); runtime.vdHostController.stop(); runtimeControllers.forEach { it.stop() }; super.onStop()
    }
    override fun onConfigurationChanged(config: android.content.res.Configuration) {
        super.onConfigurationChanged(config)
        session.sceneGate.defer()
        window.decorView.post { if (!isDestroyed) onPriorityChanged() }
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level < TRIM_MEMORY_RUNNING_LOW || !hasRuntime) return
        runtime.vdHostController.vdHost?.let { vd ->
            val keep = setOfNotNull("nav".takeIf { vd.activePackageForZone("nav") != null }, "media".takeIf { vd.activePackageForZone("media") != null })
            vd.releaseInactiveZones(keep)
        }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent); handleSceneIntent(intent)
        if (hasRuntime) runtime.debugToolsController.handleDebugIntent(intent)
    }
    override fun onDestroy() {
        clockHandler.removeCallbacksAndMessages(null); displayManager?.unregisterDisplayListener(displayListener)
        if (hasRuntime) { runtime.platformActions.restoreNightDriveBrightness(); mediaAndPriority.release() }
        runtimeControllers.forEach { it.release() }; super.onDestroy()
    }

    override fun updateSettings(transform: (DriveSettings) -> DriveSettings) {
        settingsState.value = transform(settingsState.value)
        val write = settingsRepository.enqueue(transform)
        lifecycleScope.launch {
            if (!write.await()) {
                settingsState.value = settingsRepository.load()
                shellBinder.applyActiveProfile(currentSettings.activeProfileId, false)
                android.widget.Toast.makeText(this@MainActivity, "Настройки не сохранены", 1).show()
            }
        }
    }
    override suspend fun flushSettings() { settingsRepository.flush() }
    override fun onVehicleStateUpdated(state: VehicleState) {
        latestVehicleState = state; vehicleStateHolder.update(state)
        if (isStarted && (currentSettings.clockShowsSpeed || shellBinder.quickAndSettings.isNightDriveActive)) runOnUiThread { clockHandler.removeCallbacks(clockTick); clockHandler.post(clockTick) }
    }
    override fun onRecordRecentApp(pkg: String) {
        lifecycleScope.launch(Dispatchers.IO) { settingsRepository.recordRecentApp(pkg); refreshAppUsageCaches() }
    }
    override fun onWifiStatusChanged(status: String) { lastWifiStatus = status }
    override fun onSeedAccSleeping(sleeping: Boolean) { isAccSleeping = sleeping }
    override fun onComandRequested() {
        if (oemGate.openComand().success) {
            mediaAndPriority.comandDisplayActive = true
            onPriorityChanged()
            clockHandler.postDelayed({
                mediaAndPriority.comandDisplayActive = oemGate.originalDisplayActive() == true
                onPriorityChanged()
            }, 1500L)
        }
    }
    private fun syncDisplay() {
        oemGate.originalDisplayActive()?.let { mediaAndPriority.comandDisplayActive = it }
        onPriorityChanged()
    }
    override fun onToggleClockSpeed() {
        updateSettings { it.copy(clockShowsSpeed = !it.clockShowsSpeed) }
        clockHandler.removeCallbacks(clockTick); clockHandler.post(clockTick)
    }
    override fun onRequestUpdateApkPicker() = updateFilePicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
    override fun onRequestJournalBackupPicker() = journalBackupPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
    override fun onTransactionalSettingsImport(loaded: DriveSettings, done: (Boolean) -> Unit) {
        lifecycleScope.launch {
            val candidate = loaded.copy(wifiAdbAutoStart = false, debugHttpEnabled = currentSettings.debugHttpEnabled)
            val ok = settingsRepository.importWithPlacement(candidate) {
                shellBinder.previewImport(candidate)
            }
            if (!ok && isStarted && !mediaAndPriority.hasPriorityTakeover() && !runtime.vdHostController.inTransition) {
                shellBinder.applyActiveProfile(currentSettings.activeProfileId, false)
            }
            done(ok)
        }
    }
    override fun onAccSleepChanged(sleeping: Boolean) = session.onAccSleepChanged(sleeping)
    override fun onPriorityChanged() { if (hasRuntime) session.reconcile() }
    override fun onFactoryFrame(bytes: ByteArray) {
        val kind = if (FactoryClimate.decode(bytes) != null) "AIR" else "MCU"
        runtime.iEventServiceBridge.recordExternal(RawEventRecord(kind, 0, 0, 0, IEventServiceBridge.formatHex(bytes), null, SystemClock.elapsedRealtime()))
        runtime.telemetryController.updateCanState(CanReading.Raw(bytes))
    }
    private suspend fun refreshAppUsageCaches() { recentAppsCache = settingsRepository.recentApps(); useCountsCache = settingsRepository.appUseCounts() }
    private fun handleSceneIntent(intent: Intent?) {
        val id = intent?.getStringExtra("switch_profile") ?: return
        intent.removeExtra("switch_profile")
        session.sceneGate.request(id)
        onPriorityChanged()
    }
}

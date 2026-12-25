package com.c207.drive.app

import android.app.Activity
import android.os.SystemClock
import android.view.KeyEvent
import com.c207.drive.core.model.VehicleState
import com.c207.drive.domain.LifecycleBound
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.media.MediaSessionController
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.PreferredWifiController
import com.c207.drive.system.SettingsBackupManager
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.ui.controllers.MediaAutostartCoordinator
import com.c207.drive.ui.controllers.PlatformActionsController
import com.c207.drive.ui.controllers.QuickControlsStateHolder
import com.c207.drive.ui.controllers.VdHostController
import com.c207.drive.ui.shell.CockpitShellBinder
import com.c207.drive.vehicle.CanReading
import com.c207.drive.vehicle.EventCenterBridge
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.KnobAction
import com.c207.drive.vehicle.LiveFrameCache
import com.c207.drive.vehicle.McuLogObserver
import com.c207.drive.vehicle.OemActionGate
import com.c207.drive.windowing.WarmMusicDisplayHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Holds all activity-scoped runtime collaborators created by [MainRuntimeWiring.createRuntime].
 */
internal class MainActivityRuntime(
    val gearSnapshot: GearSnapshot,
    val oemGate: OemActionGate,
    val iEventServiceBridge: IEventServiceBridge,
    val preferredWifiController: PreferredWifiController,
    val warmMusicHost: WarmMusicDisplayHost,
    val mediaSessionController: MediaSessionController,
    val mediaAndPriority: ActivityMediaAndPriorityHelper,
    val mediaAutostartCoordinator: MediaAutostartCoordinator,
    val platformActions: PlatformActionsController,
    val vdHostController: VdHostController,
    val telemetryController: TelemetryController,
    val mcuLogObserver: McuLogObserver,
    val eventCenterBridge: EventCenterBridge,
    val debugToolsController: DebugToolsController,
    val hardwareLifecycle: LifecycleBound,
    val shellBinder: CockpitShellBinder,
)

internal interface MainRuntimeHost {
    val activity: Activity
    val scope: CoroutineScope
    val sysVarAdapter: SysVarAdapter
    val wifiAdbAdapter: WifiAdbAdapter
    val settingsBackupManager: SettingsBackupManager
    val boardJournalService: BoardJournalService
    val quickControlsStateHolder: QuickControlsStateHolder
    val debugDiagnosticsOwner: DebugDiagnosticsOwner
    val vehicleStateStore: com.c207.drive.vehicle.domain.VehicleStateStore
    val rawFrameCache: LiveFrameCache
    val currentSettings: DriveSettings
    val latestVehicleState: VehicleState
    val recentAppsCache: List<String>
    val useCountsCache: Map<String, Long>
    val lastWifiStatus: String?
    val isStarted: Boolean
    var isAccSleeping: Boolean
    fun updateSettings(transform: (DriveSettings) -> DriveSettings)
    suspend fun flushSettings()
    fun onVehicleStateUpdated(state: VehicleState)
    fun onRecordRecentApp(pkg: String)
    fun onWifiStatusChanged(status: String)
    fun onSeedAccSleeping(sleeping: Boolean)
    fun onAccSleepChanged(sleeping: Boolean)
    fun onFactoryFrame(bytes: ByteArray)
    fun onPriorityChanged()
    fun onComandRequested()
    fun onToggleClockSpeed()
    fun onRequestUpdateApkPicker()
    fun onRequestJournalBackupPicker()
    fun onTransactionalSettingsImport(loaded: DriveSettings, done: (Boolean) -> Unit)
}

/**
 * Clean multi-line assembly helpers extracted from MainActivity so it remains
 * a readable thin composition root without single-line compression.
 */
internal object MainRuntimeWiring {

    fun createRuntime(host: MainRuntimeHost): MainActivityRuntime = createRuntime(
        activity = host.activity,
        scope = host.scope,
        sysVarAdapter = host.sysVarAdapter,
        wifiAdbAdapter = host.wifiAdbAdapter,
        settingsBackupManager = host.settingsBackupManager,
        boardJournalService = host.boardJournalService,
        quickControlsStateHolder = host.quickControlsStateHolder,
        debugDiagnosticsOwner = host.debugDiagnosticsOwner,
        vehicleStateStore = host.vehicleStateStore,
        rawFrameCache = host.rawFrameCache,
        getSettings = { host.currentSettings },
        updateSettings = host::updateSettings,
        flushSettings = host::flushSettings,
        getLatestVehicleState = { host.latestVehicleState },
        onVehicleStateUpdated = host::onVehicleStateUpdated,
        getRecentApps = { host.recentAppsCache },
        getUseCounts = { host.useCountsCache },
        onRecordRecentApp = host::onRecordRecentApp,
        getLastWifiStatus = { host.lastWifiStatus },
        onWifiStatusChanged = host::onWifiStatusChanged,
        isStarted = { host.isStarted },
        isAccSleeping = { host.isAccSleeping },
        onSeedAccSleeping = host::onSeedAccSleeping,
        onAccSleepChanged = host::onAccSleepChanged,
        onFactoryFrame = host::onFactoryFrame,
        onComandRequested = host::onComandRequested,
        onPriorityChanged = host::onPriorityChanged,
        onToggleClockSpeed = host::onToggleClockSpeed,
        onRequestUpdateApkPicker = host::onRequestUpdateApkPicker,
        onRequestJournalBackupPicker = host::onRequestJournalBackupPicker,
        onTransactionalSettingsImport = host::onTransactionalSettingsImport,
    )

    fun createRuntime(
        activity: Activity,
        scope: CoroutineScope,
        sysVarAdapter: SysVarAdapter,
        wifiAdbAdapter: WifiAdbAdapter,
        settingsBackupManager: SettingsBackupManager,
        boardJournalService: BoardJournalService,
        quickControlsStateHolder: QuickControlsStateHolder,
        debugDiagnosticsOwner: DebugDiagnosticsOwner,
        vehicleStateStore: com.c207.drive.vehicle.domain.VehicleStateStore? = null,
        rawFrameCache: LiveFrameCache,
        getSettings: () -> DriveSettings,
        updateSettings: ((DriveSettings) -> DriveSettings) -> Unit,
        flushSettings: suspend () -> Unit,
        getLatestVehicleState: () -> VehicleState,
        onVehicleStateUpdated: (VehicleState) -> Unit,
        getRecentApps: () -> List<String>,
        getUseCounts: () -> Map<String, Long>,
        onRecordRecentApp: (String) -> Unit,
        getLastWifiStatus: () -> String?,
        onWifiStatusChanged: (String) -> Unit,
        isStarted: () -> Boolean,
        isAccSleeping: () -> Boolean,
        onSeedAccSleeping: (Boolean) -> Unit,
        onAccSleepChanged: (Boolean) -> Unit,
        onFactoryFrame: (ByteArray) -> Unit,
        onComandRequested: () -> Unit,
        onToggleClockSpeed: () -> Unit,
        onRequestUpdateApkPicker: () -> Unit,
        onRequestJournalBackupPicker: () -> Unit,
        onTransactionalSettingsImport: (DriveSettings, (Boolean) -> Unit) -> Unit,
        onPriorityChanged: () -> Unit = {},
    ): MainActivityRuntime {
        val factory = MainRuntimeFactory()
        lateinit var shellBinder: CockpitShellBinder
        lateinit var telemetryController: TelemetryController
        lateinit var debugToolsController: DebugToolsController
        lateinit var mediaAutostartCoordinator: MediaAutostartCoordinator
        lateinit var mediaAndPriority: ActivityMediaAndPriorityHelper
        lateinit var vdHostController: VdHostController
        lateinit var iEventServiceBridge: IEventServiceBridge
        val uiAlive = { !activity.isDestroyed && !activity.isFinishing }

        val gearSnapshot = GearSnapshot(scope,
            { uiAlive() && !isAccSleeping() && iEventServiceBridge.isConnected() },
            { iEventServiceBridge.readGearType() },
            { telemetryController.updateCanState(it) },
        )
        iEventServiceBridge = IEventServiceBridge(activity, sysVarAdapter) { connected ->
            gearSnapshot.invalidate()
            boardJournalService.setCanStreamOwned(false)
            if (connected) {
                gearSnapshot.refresh()
                scope.launch(Dispatchers.IO) { iEventServiceBridge.refreshInfo() }
            }
            if (uiAlive()) shellBinder.onServiceConnectionChanged()
        }
        val oemGate = OemActionGate(activity)
        val initialAcc = oemGate.accSleeping() == true
        onSeedAccSleeping(initialAcc)
        boardJournalService.onAccSleeping(initialAcc)
        val preferredWifiController = factory.createPreferredWifiController(activity) { status ->
            onWifiStatusChanged(status)
            val pct = quickControlsStateHolder.state.value.brightnessPercent
            activity.runOnUiThread { if (uiAlive()) shellBinder.quickAndSettings.renderQuickControls(pct, status) }
        }
        val warmMusicHost = factory.createWarmMusicHost(activity)
        val mediaSessionController = factory.createMediaSessionController(
            activity,
            { ms -> activity.runOnUiThread { if (uiAlive()) shellBinder.renderMedia(ms) } },
            { mediaAutostartCoordinator.onUserPaused() },
            { mediaAutostartCoordinator.onPlaybackStarted() },
        )
        mediaAndPriority = ActivityMediaAndPriorityHelper(
            mediaSessionController,
            { mediaAutostartCoordinator.onAccSleepStarted() },
            { mediaAndPriority.hasPriorityTakeover() || !isStarted() },
            isAccSleeping,
        ).apply { this.accSleeping = initialAcc }
        val musicVisible = {
            val vd = vdHostController.vdHost
            shellBinder.stageController.musicCompanionPanel.visibility == android.view.View.VISIBLE ||
                listOf("nav", "media").any { vd?.isZoneVisible(it, "ru.yandex.music") == true }
        }
        mediaAutostartCoordinator = factory.createMediaAutostartCoordinator(
            activity,
            getSettings,
            {
                ShellStateV3(
                    accSleeping = isAccSleeping(),
                    oemCameraActive = mediaAndPriority.oemCameraActive,
                    cameraLaunchPending = mediaAndPriority.cameraLaunchPending,
                    systemCallActive = mediaAndPriority.systemCallActive,
                    comandDisplayActive = mediaAndPriority.comandDisplayActive,
                )
            },
            { isStarted() && !activity.isDestroyed && !mediaAndPriority.hasPriorityTakeover() },
            mediaSessionController,
            warmMusicHost,
            readVisible = musicVisible,
        )
        val platformActions = PlatformActionsController(
            activity, scope, oemGate, sysVarAdapter, wifiAdbAdapter,
            iEventServiceBridge, quickControlsStateHolder, preferredWifiController,
        )
        vdHostController = VdHostController(
            activity,
            getSettings,
            { factory.createDisplayLayout(activity) },
            profileResolver = { id -> shellBinder.resolveVdProfile(id) },
            onZoneClosedListener = { z -> activity.runOnUiThread { if (uiAlive()) shellBinder.onZoneClosed(z) } },
            onZoneTouchedListener = { z -> shellBinder.onZoneTouched(z) },
        )
        telemetryController = factory.createTelemetry(activity, getSettings().speedSource, boardJournalService, vehicleStateStore) { state ->
            onVehicleStateUpdated(state)
            debugToolsController.publishSnapshot(state)
            activity.runOnUiThread {
                if (uiAlive()) shellBinder.renderVehicle(com.c207.drive.vehicle.VehicleStatus.from(state), state)
            }
        }
        val mcuLogObserver = buildMcuLogObserver(
            factory, rawFrameCache, { !activity.isDestroyed }, isAccSleeping,
            iEventServiceBridge, telemetryController, boardJournalService, onFactoryFrame,
        )
        val eventCenterBridge = buildEventCenterBridge(
            activity, scope, factory, oemGate, mediaAndPriority, telemetryController, boardJournalService,
            flushSettings, onFactoryFrame, onAccSleepChanged,
            { shellBinder.quickAndSettings.exitNightDrive(false) },
            onPriorityChanged, gearSnapshot::onReading,
            { if (isStarted() && !mediaAndPriority.hasPriorityTakeover()) shellBinder.inputRouter.onKnobAction(it) },
            { activity.runOnUiThread { if (uiAlive()) shellBinder.refreshDiagnosticEventsIfVisible() } },
        )
        debugToolsController = buildDebugTools(
            activity, factory, debugDiagnosticsOwner, getSettings,
            { enabled -> updateSettings { it.copy(debugHttpEnabled = enabled) } },
            getLatestVehicleState, { shellBinder.buildDiagnosticsSummary() },
            eventCenterBridge, vdHostController, iEventServiceBridge, sysVarAdapter, wifiAdbAdapter, rawFrameCache,
            { shellBinder.refreshDiagnosticsIfVisible() },
        )
        val hardwareLifecycle = factory.createHardwareLifecycle(
            iEventServiceBridge, telemetryController, mcuLogObserver, eventCenterBridge, mediaSessionController,
            mediaAutostartCoordinator, preferredWifiController, warmMusicHost,
            isAccSleeping,
            { boardJournalService.setCanStreamOwned(false); shellBinder.release(); vdHostController.release() },
        )
        shellBinder = buildShellBinder(
            activity, scope, getSettings, updateSettings, vdHostController, boardJournalService,
            debugToolsController, platformActions, settingsBackupManager, wifiAdbAdapter, iEventServiceBridge,
            mediaSessionController, eventCenterBridge, mcuLogObserver, mediaAndPriority, getLatestVehicleState,
            getRecentApps, getUseCounts, onRecordRecentApp, onComandRequested, {
                if (oemGate.openCamera360().success) {
                    mediaAndPriority.cameraLaunchPending = true
                    onPriorityChanged()
                    scope.launch {
                        kotlinx.coroutines.delay(2000L)
                        mediaAndPriority.cameraLaunchPending = false
                        onPriorityChanged()
                    }
                }
            },
            onToggleClockSpeed, { mediaAutostartCoordinator.diagnosticsSummary() },
            onRequestUpdateApkPicker, onRequestJournalBackupPicker, getLastWifiStatus, { rawFrameCache },
            onTransactionalSettingsImport,
            { id -> mediaAutostartCoordinator.onSceneApplied(id) },
            { mediaAutostartCoordinator.onMusicVisibilityChanged(musicVisible()) },
            telemetryController::isTurnSignalSourceFresh,
        )
        return MainActivityRuntime(
            gearSnapshot, oemGate, iEventServiceBridge, preferredWifiController, warmMusicHost, mediaSessionController,
            mediaAndPriority, mediaAutostartCoordinator, platformActions, vdHostController, telemetryController,
            mcuLogObserver, eventCenterBridge, debugToolsController, hardwareLifecycle, shellBinder,
        )
    }

    fun buildMcuLogObserver(
        factory: MainRuntimeFactory,
        rawFrameCache: LiveFrameCache,
        isAlive: () -> Boolean,
        isAccSleeping: () -> Boolean,
        iEventServiceBridge: IEventServiceBridge,
        telemetryController: TelemetryController,
        boardJournalService: BoardJournalService,
        onFactoryFrame: (ByteArray) -> Unit,
    ): McuLogObserver = factory.createMcuLogObserver(
        rawFrameCache = rawFrameCache,
        onFrame = onFactoryFrame,
        onRawCanBatch = { frames ->
            if (isAlive() && !isAccSleeping() && iEventServiceBridge.ownsCan1Stream()) {
                telemetryController.onRawCanBatch(frames)
                true
            } else {
                false
            }
        },
        onRawCanObservation = { frames, ts ->
            if (isAlive()) {
                val owned = !isAccSleeping() && iEventServiceBridge.ownsCan1Stream()
                boardJournalService.setCanStreamOwned(owned)
                if (owned) {
                    telemetryController.onRawCanObserved(frames, SystemClock.elapsedRealtime())
                    boardJournalService.onRawCanBatch(frames, ts)
                }
            }
        },
        onHighRateWheelSpeeds = { ws, ts ->
            if (isAlive() && !isAccSleeping() && iEventServiceBridge.ownsCan1Stream()) {
                boardJournalService.onHighRateWheelSpeeds(
                    ws.frontLeftKmh,
                    ws.frontRightKmh,
                    ws.rearLeftKmh,
                    ws.rearRightKmh,
                    ts,
                )
            }
        },
    )

    fun buildEventCenterBridge(
        activity: Activity,
        scope: CoroutineScope,
        factory: MainRuntimeFactory,
        oemGate: OemActionGate,
        mediaAndPriority: ActivityMediaAndPriorityHelper,
        telemetryController: TelemetryController,
        boardJournalService: BoardJournalService,
        flushSettings: suspend () -> Unit,
        onFactoryFrame: (ByteArray) -> Unit,
        onAccSleepChanged: (Boolean) -> Unit,
        onExitNightDrive: () -> Unit,
        onPriorityChanged: () -> Unit,
        onReading: (CanReading) -> Unit,
        onKnobAction: (KnobAction) -> Unit,
        onDiagnosticLogEvent: () -> Unit,
    ): EventCenterBridge = factory.createEventCenterBridge(
        activity = activity,
        onFactoryFrame = onFactoryFrame,
        onAccPrepare = {
            scope.launch { flushSettings() }
            boardJournalService.prepareForSuspend()
        },
        onCanUpdated = onReading,
        onAccSleepChanged = onAccSleepChanged,
        onSystemCallChanged = { active -> mediaAndPriority.systemCallActive = active; onPriorityChanged() },
        readBluetoothCallStatus = { oemGate.bluetoothCallStatus() },
        onComandDisplayHint = {
            oemGate.originalDisplayActive()?.let { mediaAndPriority.comandDisplayActive = it }
            onPriorityChanged()
        },
        onCameraStarted = {
            mediaAndPriority.cameraLaunchPending = false
            mediaAndPriority.oemCameraActive = true
            telemetryController.onCamera360Changed(true)
            onPriorityChanged()
            onExitNightDrive()
        },
        onCameraClosed = {
            mediaAndPriority.cameraLaunchPending = false
            mediaAndPriority.oemCameraActive = false
            telemetryController.onCamera360Changed(false)
            onPriorityChanged()
        },
        onKnobAction = onKnobAction,
        onCanLogEvent = { onDiagnosticLogEvent() },
        onMediaNext = { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_NEXT, "can") },
        onMediaPrev = { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "can") },
        onMediaPlayPause = { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "can") },
        onMediaPlay = { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PLAY, "can") },
        onMediaPause = { mediaAndPriority.handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PAUSE, "can") },
    )

    fun buildDebugTools(
        activity: Activity,
        factory: MainRuntimeFactory,
        diagnosticsOwner: DebugDiagnosticsOwner,
        getSettings: () -> DriveSettings,
        updateHttpEnabled: (Boolean) -> Unit,
        stateSupplier: () -> VehicleState,
        summarySupplier: () -> String,
        eventCenterBridge: EventCenterBridge,
        vdHostController: VdHostController,
        iEventServiceBridge: IEventServiceBridge,
        sysVarAdapter: SysVarAdapter,
        wifiAdbAdapter: WifiAdbAdapter,
        rawFrameCache: LiveFrameCache,
        onStatusChanged: () -> Unit,
    ): DebugToolsController = factory.createDebugTools(
        activity = activity,
        diagnosticsOwner = diagnosticsOwner,
        getSettings = getSettings,
        setSettings = { updated -> updateHttpEnabled(updated.debugHttpEnabled) },
        stateSupplier = stateSupplier,
        diagnosticsSummarySupplier = summarySupplier,
        diagnosticsEventsSupplier = { eventCenterBridge.getRecentLogs().joinToString("\n") },
        vdSummarySupplier = { vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized" },
        eventServiceStatusSupplier = { iEventServiceBridge.summaryStatus() },
        eventServiceEventsSupplier = { iEventServiceBridge.recentEventsDump(120) },
        sysVarAdapter = sysVarAdapter,
        wifiAdbAdapter = wifiAdbAdapter,
        rawFrameCache = rawFrameCache,
        onStatusChanged = onStatusChanged,
    )

    fun buildShellBinder(
        activity: Activity,
        scope: CoroutineScope,
        settingsProvider: () -> DriveSettings,
        updateSettings: ((DriveSettings) -> DriveSettings) -> Unit,
        vdHostController: VdHostController,
        boardJournalService: BoardJournalService,
        debugToolsController: DebugToolsController,
        platformActions: PlatformActionsController,
        settingsBackupManager: SettingsBackupManager,
        wifiAdbAdapter: WifiAdbAdapter,
        iEventServiceBridge: IEventServiceBridge,
        mediaSessionController: MediaSessionController,
        eventCenterBridge: EventCenterBridge,
        mcuLogObserver: McuLogObserver,
        mediaAndPriority: ActivityMediaAndPriorityHelper,
        latestVehicleState: () -> VehicleState,
        recentAppsProvider: () -> List<String>,
        useCountsProvider: () -> Map<String, Long>,
        onRecordRecentApp: (String) -> Unit,
        onComandRequested: () -> Unit,
        onOpenCamera360: () -> Unit,
        onToggleClockSpeed: () -> Unit,
        autostartDiagnosticsProvider: () -> String,
        onRequestUpdateApkPicker: () -> Unit,
        onRequestJournalBackupPicker: () -> Unit,
        wifiStatusProvider: () -> String?,
        rawFrameCacheProvider: () -> LiveFrameCache,
        onTransactionalSettingsImport: (DriveSettings, (Boolean) -> Unit) -> Unit,
        onSceneApplied: (String) -> Unit,
        onMusicVisibilityChanged: (Boolean) -> Unit,
        turnSignalFresh: (Long) -> Boolean = { false },
    ): CockpitShellBinder = CockpitShellBinder(
        activity = activity,
        scope = scope,
        settingsProvider = settingsProvider,
        updateSettings = updateSettings,
        vdHostController = vdHostController,
        boardJournalService = boardJournalService,
        debugToolsController = debugToolsController,
        platformActions = platformActions,
        settingsBackupManager = settingsBackupManager,
        wifiAdbAdapter = wifiAdbAdapter,
        iEventServiceBridge = iEventServiceBridge,
        mediaSessionController = mediaSessionController,
        latestVehicleState = latestVehicleState,
        recentAppsProvider = recentAppsProvider,
        useCountsProvider = useCountsProvider,
        eventCenterDumpProvider = { eventCenterBridge.getRecentLogs().joinToString("\n") },
        onHighFreqWheelChanged = { enabled -> mcuLogObserver.highRateWheelEnabled = enabled },
        onRecordRecentApp = onRecordRecentApp,
        onComandRequested = onComandRequested,
        onToggleClockSpeed = onToggleClockSpeed,
        autostartDiagnosticsProvider = autostartDiagnosticsProvider,
        onRequestUpdateApkPicker = onRequestUpdateApkPicker,
        onRequestJournalBackupPicker = onRequestJournalBackupPicker,
        onOpenCamera360 = onOpenCamera360,
        onHardwareMediaKey = { key, src, rep -> mediaAndPriority.handleHardwareMedia(key, src, repeatCount = rep) },
        onThirdPartyMediaChanged = { active -> eventCenterBridge.notifyThirdPartyMediaActive(active) },
        wifiStatusProvider = wifiStatusProvider,
        rawFrameCacheProvider = rawFrameCacheProvider,
        onTransactionalSettingsImport = onTransactionalSettingsImport,
        onSceneAppliedCallback = onSceneApplied,
        onMusicVisibilityChangedCallback = onMusicVisibilityChanged,
        turnSignalFresh = turnSignalFresh,
    )
}

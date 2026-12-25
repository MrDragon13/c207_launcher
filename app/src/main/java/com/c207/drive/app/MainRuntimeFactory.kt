package com.c207.drive.app

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.VehicleState
import com.c207.drive.domain.LifecycleBound
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.media.AutostartScheduler
import com.c207.drive.media.MediaSessionController
import com.c207.drive.media.MediaUiState
import com.c207.drive.media.MusicAutostartController
import com.c207.drive.media.MusicAutostartPolicy
import com.c207.drive.media.MusicAutostartStore
import com.c207.drive.media.MusicSessionPort
import com.c207.drive.media.WarmMusicPort
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SpeedSource
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.PreferredWifiController
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.ui.controllers.MediaAutostartCoordinator
import com.c207.drive.vehicle.CanReading
import com.c207.drive.vehicle.CandidateSignals
import com.c207.drive.vehicle.EventCenterBridge
import com.c207.drive.vehicle.KnobAction
import com.c207.drive.vehicle.LiveFrameCache
import com.c207.drive.vehicle.McuLogObserver
import com.c207.drive.vehicle.RawCanC207Decoder
import com.c207.drive.windowing.WarmMusicDisplayHost

internal class MainRuntimeFactory {
    fun createTelemetry(
        activity: Activity,
        speedSource: SpeedSource,
        boardJournalService: BoardJournalService,
        vehicleStateStore: com.c207.drive.vehicle.domain.VehicleStateStore? = null,
        onVehicleStateChanged: (VehicleState) -> Unit,
    ): TelemetryController = TelemetryController(
        context = activity,
        speedSource = speedSource,
        onVehicleStateChanged = onVehicleStateChanged,
        boardJournalService = boardJournalService,
        vehicleStateStore = vehicleStateStore,
    )

    fun createDebugTools(
        activity: Activity,
        diagnosticsOwner: DebugDiagnosticsOwner,
        getSettings: () -> DriveSettings,
        setSettings: (DriveSettings) -> Unit,
        stateSupplier: () -> VehicleState,
        diagnosticsSummarySupplier: () -> String = { "" },
        diagnosticsEventsSupplier: () -> String,
        vdSummarySupplier: () -> String,
        eventServiceStatusSupplier: () -> String,
        eventServiceEventsSupplier: () -> String,
        sysVarAdapter: SysVarAdapter,
        wifiAdbAdapter: WifiAdbAdapter,
        rawFrameCache: LiveFrameCache = LiveFrameCache(),
        onStatusChanged: () -> Unit = {},
        onBeforeShare: () -> Unit = {},
    ): DebugToolsController = DebugToolsController(
        context = activity,
        diagnosticsOwner = diagnosticsOwner,
        getSettings = getSettings,
        setSettings = setSettings,
        onMessage = { msg -> Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show() },
        stateSupplier = stateSupplier,
        candidatesSupplier = { nowMs -> runCatching { CandidateSignals.build(rawFrameCache, nowMs) }.getOrDefault(emptyList()) },
        diagnosticsSummarySupplier = diagnosticsSummarySupplier,
        diagnosticsEventsSupplier = diagnosticsEventsSupplier,
        vdSummarySupplier = vdSummarySupplier,
        eventServiceStatusSupplier = eventServiceStatusSupplier,
        eventServiceEventsSupplier = eventServiceEventsSupplier,
        sysVarSnapshotSupplier = { sysVarAdapter.dumpSnapshot(activity) },
        sensorSnapshotSupplier = { com.c207.drive.system.SensorProbe.sensorSummary(activity) },
        memorySnapshotSupplier = { com.c207.drive.system.SensorProbe.memorySummary(activity) },
        adbStatusSupplier = { wifiAdbAdapter.probeStatus(checkSocket = true).formatLine() },
        runOnUi = { r -> activity.runOnUiThread(r) },
        isUiAlive = { !activity.isDestroyed && !activity.isFinishing },
        onStatusChanged = onStatusChanged,
        onBeforeShare = onBeforeShare
    )

    fun createMediaSessionController(
        activity: Activity,
        onStateChanged: (MediaUiState) -> Unit,
        onUserPaused: () -> Unit = {},
        onPlaybackStarted: () -> Unit = {},
    ): MediaSessionController = MediaSessionController(
        context = activity,
        onStateChanged = onStateChanged,
        onUserPaused = onUserPaused,
        onPlaybackStarted = onPlaybackStarted
    )

    fun createWarmMusicHost(activity: Activity): WarmMusicDisplayHost = WarmMusicDisplayHost(activity)

    fun createPreferredWifiController(
        activity: Activity,
        onStatus: (String) -> Unit,
    ): PreferredWifiController = PreferredWifiController(activity, onStatus)

    fun createMcuLogObserver(
        rawFrameCache: LiveFrameCache,
        onFrame: (ByteArray) -> Unit,
        onRawCanBatch: (Map<Int, RawCanC207Decoder.Reading>) -> Boolean,
        onRawCanObservation: (Map<Int, RawCanC207Decoder.Reading>, Long?) -> Unit = { _, _ -> },
        onHighRateWheelSpeeds: ((RawCanC207Decoder.Reading.WheelSpeeds, Long) -> Unit)? = null,
    ): McuLogObserver = McuLogObserver(
        onFrame = onFrame,
        onRawCanBatch = onRawCanBatch,
        onRawCanObservation = onRawCanObservation,
        onHighRateWheelSpeeds = onHighRateWheelSpeeds
    ).apply { this.rawFrameCache = rawFrameCache }

    fun createEventCenterBridge(
        activity: Activity,
        onFactoryFrame: (ByteArray) -> Unit,
        onAccPrepare: () -> Unit = {},
        onCanUpdated: (CanReading) -> Unit,
        onAccSleepChanged: (Boolean) -> Unit,
        onSystemCallChanged: (Boolean) -> Unit,
        readBluetoothCallStatus: () -> Int?,
        onComandDisplayHint: () -> Unit = {},
        onCameraStarted: () -> Unit = {},
        onCameraClosed: () -> Unit = {},
        onKnobAction: (KnobAction) -> Unit,
        onCanLogEvent: (String) -> Unit,
        onMediaNext: () -> Unit,
        onMediaPrev: () -> Unit,
        onMediaPlayPause: () -> Unit,
        onMediaPlay: () -> Unit = {},
        onMediaPause: () -> Unit = {},
    ): EventCenterBridge = EventCenterBridge(
        context = activity,
        onFactoryFrame = onFactoryFrame,
        onAccPrepare = onAccPrepare,
        onCanUpdated = onCanUpdated,
        onAccSleepChanged = onAccSleepChanged,
        onSystemCallChanged = onSystemCallChanged,
        readBluetoothCallStatus = readBluetoothCallStatus,
        onComandDisplayHint = onComandDisplayHint,
        onCameraStarted = onCameraStarted,
        onCameraClosed = onCameraClosed,
        onKnobAction = onKnobAction,
        onCanLogEvent = onCanLogEvent,
        onMediaNext = onMediaNext,
        onMediaPrev = onMediaPrev,
        onMediaPlayPause = onMediaPlayPause,
        onMediaPlay = onMediaPlay,
        onMediaPause = onMediaPause
    )

    fun createMediaAutostartCoordinator(
        activity: Activity,
        getSettings: () -> DriveSettings,
        getShellState: () -> ShellStateV3,
        canAttempt: () -> Boolean,
        mediaSessionController: MediaSessionController,
        warmMusicHost: WarmMusicDisplayHost,
        readVisible: (() -> Boolean)? = null,
    ): MediaAutostartCoordinator {
        val store = MusicAutostartStore(activity)
        val mainHandler = Handler(Looper.getMainLooper())
        val controller = MusicAutostartController(
            settingsEnabled = { getSettings().musicAutostart },
            canAttempt = canAttempt,
            session = object : MusicSessionPort {
                override fun activePackage(): String? = mediaSessionController.activePackage()
                override fun isPlayingPackage(packageName: String): Boolean = mediaSessionController.isPlayingPackage(packageName)
                override fun isListenerGranted(): Boolean = mediaSessionController.isListenerGranted()
                override fun isPackageInstalled(packageName: String): Boolean = runCatching {
                    activity.packageManager.getPackageInfo(packageName, 0)
                }.isSuccess
                override fun play() { mediaSessionController.play() }
                override fun requestBackgroundPlay() { mediaSessionController.requestBackgroundPlay() }
            },
            warm = object : WarmMusicPort {
                override fun ensureLaunched(packageName: String): Boolean {
                    val s = getSettings()
                    val dm = activity.resources.displayMetrics
                    warmMusicHost.setTargetSize(dm.widthPixels.coerceAtLeast(800), dm.heightPixels.coerceAtLeast(400), s.vdDpi)
                    return warmMusicHost.ensureLaunched(packageName)
                }
                override fun release() { warmMusicHost.release() }
            },
            policy = MusicAutostartPolicy(store, clockMs = System::currentTimeMillis),
            scheduler = object : AutostartScheduler {
                override fun schedule(delayMs: Long, task: () -> Unit) { mainHandler.postDelayed(task, delayMs) }
                override fun cancelAll() { mainHandler.removeCallbacksAndMessages(null) }
            },
            bootCount = {
                android.provider.Settings.Global.getInt(
                    activity.contentResolver,
                    android.provider.Settings.Global.BOOT_COUNT,
                    -1
                )
            }
        )
        val visibilityHandler = Handler(Looper.getMainLooper())
        return MediaAutostartCoordinator(controller, getShellState, readVisible = readVisible, schedule = { task, delay ->
            visibilityHandler.postDelayed(task, delay)
        }, cancelTask = { visibilityHandler.removeCallbacks(it) })
    }

    fun createDisplayLayout(activity: Activity): DisplayLayoutSnapshot {
        val dm = activity.resources.displayMetrics
        return if (dm.widthPixels >= 800 && dm.heightPixels >= 400) {
            DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE.copy(widthPx = dm.widthPixels, heightPx = dm.heightPixels)
        } else {
            DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE
        }
    }

    fun createHardwareLifecycle(
        iEventServiceBridge: com.c207.drive.vehicle.IEventServiceBridge,
        telemetryController: TelemetryController,
        mcuLogObserver: McuLogObserver,
        eventCenterBridge: EventCenterBridge,
        mediaSessionController: MediaSessionController,
        mediaAutostartCoordinator: MediaAutostartCoordinator,
        preferredWifiController: PreferredWifiController,
        warmMusicHost: WarmMusicDisplayHost,
        isAccSleeping: () -> Boolean,
        onReleaseUi: () -> Unit,
    ): LifecycleBound = object : LifecycleBound {
        private var running = false
        private var telemetryStarted = false
        override fun start() {
            if (running) return
            running = true
            if (!telemetryStarted) {
                telemetryStarted = true
                telemetryController.start(accSleeping = isAccSleeping())
                iEventServiceBridge.start()
                iEventServiceBridge.setCanGatherStreamEnabled(!isAccSleeping(), busIndex = 1)
                if (!isAccSleeping()) mcuLogObserver.start()
                eventCenterBridge.start()
                mediaSessionController.start()
            } else {
                eventCenterBridge.refreshCallStatus()
            }
        }
        override fun stop() {
            if (!running) return
            running = false
            // ACC, OEM overlays and trips continue while another activity owns the screen.
            mediaAutostartCoordinator.stop()
            iEventServiceBridge.setMonitoringEnabled(false)
            preferredWifiController.stop()
        }
        override fun release() {
            if (running || telemetryStarted) {
                telemetryController.stop()
                telemetryStarted = false
                mediaAutostartCoordinator.cancel()
                eventCenterBridge.release()
                mcuLogObserver.stop()
                mediaSessionController.stop()
                preferredWifiController.close()
                warmMusicHost.release()
                iEventServiceBridge.stop()
                running = false
            }
            onReleaseUi()
        }
    }
}

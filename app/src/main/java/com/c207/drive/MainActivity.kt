package com.c207.drive

import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Process
import android.os.Trace
import android.text.Editable
import android.text.TextWatcher
import android.view.Display
import android.view.KeyEvent
import android.view.FocusFinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.catalog.AppCategory
import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.catalog.AppSort
import com.c207.drive.catalog.CuratedAppEntry
import com.c207.drive.catalog.RawAppInfo
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.geometry.WorkspaceGeometryEngine
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.SceneContent
import com.c207.drive.core.model.VehicleState
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.core.model.WorkspaceValidator
import com.c207.drive.media.AccSleepSessionGate
import com.c207.drive.media.AutostartScheduler
import com.c207.drive.media.MediaSessionController
import com.c207.drive.media.MediaUiState
import com.c207.drive.media.MusicAutostartController
import com.c207.drive.media.MusicAutostartPolicy
import com.c207.drive.media.MusicAutostartStore
import com.c207.drive.media.MusicSessionPort
import com.c207.drive.media.WarmMusicPort
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.DriveSettingsStore
import com.c207.drive.settings.FullCatalogTab
import com.c207.drive.settings.SpeedSource
import com.c207.drive.settings.StartupMode
import com.c207.drive.settings.SteeringThresholdSteps
import com.c207.drive.settings.WindowHostMode
import com.c207.drive.shell.v3.CockpitCommand
import com.c207.drive.shell.v3.CockpitEffectHandler
import com.c207.drive.shell.v3.CockpitStore
import com.c207.drive.shell.v3.CommandProgress
import com.c207.drive.shell.v3.CommandRouter
import com.c207.drive.shell.v3.ContextSlotKind
import com.c207.drive.shell.v3.ContextSlotState
import com.c207.drive.shell.v3.Destination
import com.c207.drive.shell.v3.MotionChoreographer
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.shell.v3.ObservedVisibility
import com.c207.drive.shell.v3.SceneDraft
import com.c207.drive.shell.v3.SceneLayoutDrawable
import com.c207.drive.shell.v3.ScenePresentation
import com.c207.drive.shell.v3.ShellEvent
import com.c207.drive.shell.v3.ShellOverlayWindowHost
import com.c207.drive.shell.v3.ShellPanel
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.shell.v3.TransactionPhase
import com.c207.drive.shell.v3.VisibilityHysteresis
import com.c207.drive.system.DebugHttpServer
import com.c207.drive.system.DebugRecorder
import com.c207.drive.system.DebugSnapshotFormatter
import com.c207.drive.system.DiagnosticsExporter
import com.c207.drive.system.SensorProbe
import com.c207.drive.system.SettingsBackup
import com.c207.drive.system.WifiAdbController
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.ui.BlinkerAnimator
import com.c207.drive.ui.RangeFormatter
import com.c207.drive.ui.SportCockpitView
import com.c207.drive.ui.VehicleStatusChips
import com.c207.drive.ui.art.CarRenderView
import com.c207.drive.ui.art.VehicleArtworkRenderer
import com.c207.drive.ui.art.blurAlbumBackdrop
import com.c207.drive.ui.climate.ClimateCanInput
import com.c207.drive.ui.climate.ClimateComposer
import com.c207.drive.ui.climate.ZoneMode
import com.c207.drive.ui.panels.DockSelectionIndicator
import com.c207.drive.ui.panels.GrandTouringMedia
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import com.c207.drive.ui.theme.CockpitThemeEngine
import com.c207.drive.vehicle.CanReading
import com.c207.drive.vehicle.EventCenterBridge
import com.c207.drive.vehicle.KnobAction
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.Ntg45TelemetrySanitizer
import com.c207.drive.vehicle.OemActionGate
import com.c207.drive.vehicle.SysVarProbe
import com.c207.drive.vehicle.VehicleStatus
import com.c207.drive.windowing.AppTaskController
import com.c207.drive.windowing.FreeformTaskController
import com.c207.drive.windowing.VirtualDisplayZoneHost
import com.c207.drive.windowing.WarmMusicDisplayHost
import com.c207.drive.windowing.ZoneFrameOverlay
import com.c207.drive.windowing.ZoneTransitionVeilOverlay
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var settingsStore: DriveSettingsStore
    private lateinit var settings: DriveSettings
    private lateinit var cockpitStore: CockpitStore
    private lateinit var commandRouter: CommandRouter
    private lateinit var taskController: AppTaskController
    private lateinit var vdHost: VirtualDisplayZoneHost
    private val useVirtualDisplay: Boolean get() = settings.windowHostMode == WindowHostMode.VIRTUAL_DISPLAY
    private lateinit var zoneFrameOverlay: ZoneFrameOverlay
    private lateinit var veilOverlay: ZoneTransitionVeilOverlay
    private lateinit var overlayHost: ShellOverlayWindowHost
    private lateinit var oemGate: OemActionGate
    private lateinit var mediaController: MediaSessionController
    private lateinit var warmMusicHost: WarmMusicDisplayHost
    private lateinit var musicAutostart: MusicAutostartController
    private lateinit var eventBridge: EventCenterBridge
    private val accSleepStartGate = AccSleepSessionGate()
    private val updateFilePicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) verifyAndInstallSelectedApk(uri)
    }
    private val journalBackupPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && ::boardJournalService.isInitialized) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Восстановить бортжурнал?")
                .setMessage("История из файла заменит текущую. Перед восстановлением будет сохранена резервная копия текущего журнала.")
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Восстановить") { _, _ ->
                    boardJournalService.restoreBackup(uri) { result ->
                        android.widget.Toast.makeText(this, result.fold({ "Журнал восстановлен" }, { "Ошибка: ${it.message}" }), android.widget.Toast.LENGTH_LONG).show()
                    }
                }.show()
        }
    }
    private lateinit var preferredWifi: com.c207.drive.system.PreferredWifiController
    private var preferredWifiStatus = "Открыть Wi-Fi"
    private var refreshQuickBrightness: (() -> Unit)? = null
    private val deviceWorker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val rawFrameCache = com.c207.drive.vehicle.LiveFrameCache()
    private lateinit var iEventServiceBridge: IEventServiceBridge
    private val mcuLogObserver = com.c207.drive.vehicle.McuLogObserver(
        onFrame = { frame ->
            if (!isDestroyed && !cockpitStore.state.accSleeping) {
                val cmd = frame[4].toInt() and 0xFF
                android.util.Log.d("C207McuRaw", "mcuCmd=0x${cmd.toString(16)}" +
                    (com.c207.drive.vehicle.FactoryMcuFrame.driverDoor(frame)?.let { " driverDoor=$it" } ?: ""))
                receiveVehicleReading(CanReading.Raw(frame))
            }
        },
        onRawCanBatch = { frames ->
            if (!isDestroyed && !cockpitStore.state.accSleeping && iEventServiceBridge.ownsCan1Stream()) {
                telemetryController.onRawCanBatch(frames)
                true
            } else false
        },
        onRawCanObservation = { frames, wheelTimestamp ->
            if (!isDestroyed && ::boardJournalService.isInitialized) {
                val owned = !cockpitStore.state.accSleeping && iEventServiceBridge.ownsCan1Stream()
                boardJournalService.setCanStreamOwned(owned)
                if (owned && ::telemetryController.isInitialized) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (telemetryController.onRawCanObserved(frames, now)) renderBlinker(now)
                }
                if (owned) boardJournalService.onRawCanBatch(frames, wheelTimestamp)
            }
        },
        onHighRateWheelSpeeds = { ws, ts ->
            if (!isDestroyed && !cockpitStore.state.accSleeping && iEventServiceBridge.ownsCan1Stream() && ::boardJournalService.isInitialized) {
                boardJournalService.onHighRateWheelSpeeds(
                    ws.frontLeftKmh, ws.frontRightKmh, ws.rearLeftKmh, ws.rearRightKmh, ts
                )
            }
        }
    )
    private lateinit var boardJournalService: com.c207.drive.journal.BoardJournalService
    private lateinit var boardJournalOverlay: com.c207.drive.journal.BoardJournalOverlay
    private var telemetryRunning = false
    private var cockpitResumed = false
    private lateinit var telemetryController: TelemetryController
    private var latestVehicleState: VehicleState = VehicleState()
    private var gearObservationGeneration = 0L
    private var lastGearSnapshotAt = -10000L
    private var gearSnapshotPending = false
    private var lastThirdPartyMediaActive: Boolean? = null
    private var nightDriveVisible = false
    private var nightDriveClosing = false
    private data class NavigationGestureReturn(
        val sceneId: String,
        val previousMaximized: String?,
        val visibleZones: Set<String>,
        val focusZoneId: String
    )
    private var navigationGestureReturn: NavigationGestureReturn? = null
    private var navigationGestureRestoring = false
    private var navigationGestureEntering = false
    private var pendingGestureClearGeneration: Long? = null
    private var pendingImportRollback: DriveSettings? = null
    private var pendingHostImportRollback: DriveSettings? = null
    private var pendingImportRollbackGeneration: Long? = null
    private var gestureConsumed = false
    private val twoFingerSwipe = com.c207.drive.ui.TwoFingerSwipeDetector(180f)
    private val threeFingerSwipeDown = com.c207.drive.ui.ThreeFingerSwipeDownDetector(140f)

    private var layoutSnapshot = DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE
    private val musicVisibilityHysteresis = VisibilityHysteresis(holdMs = 220L, initial = ObservedVisibility.VISIBLE)
    private val motion = MotionChoreographer()
    private lateinit var themeEngine: CockpitThemeEngine

    private var navZoneBounds = Rect(14, 126, 1665, 882)
    private var mediaZoneBounds = Rect(1679, 126, 2386, 882)
    private var fullContentBounds = Rect(14, 126, 2386, 882)

    private var draftProfileId = BuiltInProfiles.ID_CITY_70_30
    private var draftPrimaryPercent = 70
    private var draftContent = SceneContent("ru.yandex.yandexnavi", null)
    private var studioAppsPopup: android.widget.ListPopupWindow? = null

    private var catalogExpanded = false
    private var catalogSearchOpen = false
    private var catalogTab = "FREQ"
    private var catalogRenderKey: String? = null
    private var renderedDockSceneKey: List<Pair<String, Int>>? = null
    private var dockMediaTextKey: Pair<String, String>? = null
    private lateinit var dockSelectionIndicator: DockSelectionIndicator
    private var searchQuery = ""
    private var curatedApps = emptyList<CuratedAppEntry>()
    private var catalogLoaded = false
    private val appLabelCache = HashMap<String, String>()
    private val appIconCache = HashMap<String, Drawable?>()
    private lateinit var dockFocusRoot: ViewGroup
    private var panelOpener: View? = null
    private var handlingPanelBackKey = false
    private var panelDefaultFocus: View? = null
    private val panelFocusHistory = mutableMapOf<ShellPanel, View>()
    private var renderedPanel = ShellPanel.NONE
    private var renderedTransitionActive = false
    private var renderedContextSurface: View? = null
    private var pendingSceneStatus: Runnable? = null
    private var pendingSceneAfterPanel: Runnable? = null
    private var waitingForDisplayReturn = false
    private var restoreAfterPriority = true
    private var displayWasTakenOver = false
    private var cameraRequestAtMs = 0L
    private var comandRequestAtMs = 0L
    private val displayReturnCheck = Runnable { recheckDisplayOwnership() }
    private var renderedNetworkLabel: Int? = null
    private var latestMedia: MediaUiState? = null
    private var renderedNativeMedia: MediaUiState? = null
    private var measuredSceneLayout = false
    private var initialSceneDispatched = false
    private var cockpitStarted = false
    private var pendingForegroundRestore: Runnable? = null
    private val scenePickerButtons by lazy {
        mapOf(
            BuiltInProfiles.ID_CITY_70_30 to R.id.btnSceneCity,
            BuiltInProfiles.ID_SPLIT_50_50 to R.id.btnScene5050,
            BuiltInProfiles.ID_INFO_50_25_25 to R.id.btnSceneInfo,
            BuiltInProfiles.ID_FOCUS_100 to R.id.btnSceneFocus,
            BuiltInProfiles.ID_MEDIA_100 to R.id.btnSceneMedia,
            BuiltInProfiles.ID_CUSTOM to R.id.btnSceneCustom
        ).mapValues { (_, id) -> scenePickerPanel.findViewById<Button>(id) }
    }
    private val snapBackHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val displayManager by lazy { getSystemService(DisplayManager::class.java) }
    private val cockpitDisplayId: Int
        get() = display?.displayId ?: Display.DEFAULT_DISPLAY
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = onDisplayChanged(displayId)
        override fun onDisplayRemoved(displayId: Int) = onDisplayChanged(displayId)

        override fun onDisplayChanged(displayId: Int) {
            if (cockpitStarted && displayId == cockpitDisplayId) refreshCockpitDisplayState()
        }
    }
    private val snapBackRunnable = object : Runnable {
        override fun run() {
            if (!waitingForDisplayReturn) refreshComandDisplayOwnership()
            val st = cockpitStore.state
            if (st.activePanel == ShellPanel.NONE) reconcileSceneGeometry(st)
            updateObservedMusicVisibility()
            updateTopClockAndConn()
            snapBackHandler.postDelayed(this, 1200L)
        }
    }

    // Shell & Overlay Views
    private lateinit var overlayScrim: View
    private lateinit var startMenuPanel: View
    private lateinit var scenePickerPanel: View
    private lateinit var zoneActionsPanel: View
    private lateinit var vehicleCenterPanel: View
    private lateinit var quickControlsPanel: View
    private lateinit var settingsV3Panel: View
    private lateinit var workspaceStudioPanel: View
    private lateinit var appTargetPickerPanel: View

    // Dock Views
    private lateinit var dockApps: View
    private lateinit var dockScene: View
    private lateinit var dockSceneIcon: ImageView
    private lateinit var dockVehicle: View
    private lateinit var dockMediaPill: View
    private lateinit var dockMediaBackdrop: View
    private lateinit var dockMediaActions: View
    private lateinit var dockIdleClockBar: View
    private lateinit var tvDockClock: TextView
    private lateinit var dockSystemShade: View
    private lateinit var dockSystemShadeIcon: ImageView
    private lateinit var dockSystemShadeLabel: TextView
    private lateinit var vTopBarAmberLine: View
    private lateinit var dockStatusCapsule: View
    private lateinit var viewContextDot: View
    private lateinit var tvContextTitle: TextView
    private lateinit var tvContextSubtitle: TextView
    private lateinit var dockQuickControls: View
    private lateinit var tvDockEmblem: TextView
    private lateinit var ivDockCover: ImageView
    private lateinit var tvDockTrack: TextView
    private lateinit var tvDockArtist: TextView
    private lateinit var btnDockPlayPause: ImageButton
    private lateinit var tvTargetPickerPackage: TextView

    // Companion & Cockpit Views
    private lateinit var leftZonePlaceholder: View
    private lateinit var musicCompanionPanel: View
    private lateinit var musicArtwork: View
    private lateinit var musicArtworkGestures: View.OnTouchListener
    private var openingMusicFrameGeneration: Long? = null
    private var temporaryMusicSceneId: String? = null
    private lateinit var mediaControlDeck: View
    private lateinit var mediaPresentation: GrandTouringMedia
    private var musicWidgetExposed = false
    private lateinit var vehicleZoneCard: View
    private lateinit var launchNavigatorButton: Button
    private var navigatorForStandby: String? = null
    private lateinit var ivCover: ImageView
    private lateinit var ivModernAlbum: ImageView
    private lateinit var ivMediaBackgroundTexture: View
    private var backdropSource: Bitmap? = null
    private var backdropBlurred = false
    private var softArtworkCache: Pair<Bitmap, Bitmap>? = null
    private lateinit var ivMediaPlaceholder: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvArtist: TextView
    private lateinit var seekTrack: SeekBar
    private lateinit var tvElapsed: TextView
    private lateinit var tvDuration: TextView
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnLike: ImageButton
    private lateinit var btnDislike: ImageButton

    // Start Menu Views
    private lateinit var etStartSearch: EditText
    private lateinit var catalogGrid: GridView
    private lateinit var catalogFloatingControls: View
    private lateinit var btnCatalogFloatingClose: ImageButton
    private lateinit var btnCatalogSearchToggle: ImageButton
    private lateinit var btnPanelFloatingClose: ImageButton

    // Vehicle Center & CAN Lab Views
    private lateinit var diagnosticsPanel: View
    private lateinit var tvVehicleStatus: TextView
    private lateinit var tvZone3CanStatus: TextView
    private lateinit var miniCockpitWidget: com.c207.drive.ui.MiniCockpitWidgetView
    private lateinit var tvZone3TripFooter: TextView
    private lateinit var tvZone3Gear: TextView
    private lateinit var tvZone3Speed: TextView
    private lateinit var tvZone3Rpm: TextView
    private lateinit var tvZone3Temps: TextView
    private lateinit var tvZone3Power: TextView
    private lateinit var tvZone3ClimL: TextView
    private lateinit var tvZone3ClimR: TextView
    private lateinit var tvZone3ClimStatus: TextView
    private lateinit var pbZone3ClimFan: android.widget.ProgressBar
    private lateinit var zone3GearContainer: View
    private lateinit var zone3TelemetryContainer: View
    private lateinit var zone3ClimateContainer: View
    private lateinit var tvZone3EmptyStatus: TextView
    private lateinit var btnToggleAccRestore: Button
    @Volatile private var lastAdbProbe: com.c207.drive.system.AdbProbeStatus? = null
    private var lastAdbProbeMs: Long = 0L
    private var musicPreviewCallback: (() -> Unit)? = null
    private var previewBlurredFor: Bitmap? = null
    private var previewBlurredBitmap: Bitmap? = null
    private lateinit var tvDiagnosticEvents: TextView
    private lateinit var tvDiagnosticsInfo: TextView
    private var lastDiagReport: java.io.File? = null
    private var debugHttpServer: DebugHttpServer? = null
    private var debugRecorder: DebugRecorder? = null
    @Volatile private var debugHttpStarting: Boolean = false
    private val debugRecordExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "debug-recorder").apply { isDaemon = true }
    }
    private val debugSnapshotRef = java.util.concurrent.atomic.AtomicReference(
        DebugSnapshotPayload(
            state = VehicleState(),
            candidates = emptyList(),
            nowMs = 0L,
            httpEnabled = false,
            httpRunning = false,
            recording = false,
            recordFile = null
        )
    )
    @Volatile private var lastDebugRecordAtMs: Long = 0L
    @Volatile private var lastDebugRecordSignature: String = ""

    private data class DebugSnapshotPayload(
        val state: VehicleState,
        val candidates: List<com.c207.drive.journal.SignalRow>,
        val nowMs: Long,
        val httpEnabled: Boolean,
        val httpRunning: Boolean,
        val recording: Boolean,
        val recordFile: String?
    )

    // Quick Controls Views
    private lateinit var btnToggleStartup: Button
    private lateinit var btnToggleAccent: Button
    private lateinit var btnToggleSpeedSource: Button
    private lateinit var btnToggleWheelArtwork: Button
    private lateinit var btnSteeringThreshold: Button
    private lateinit var btnBlinkerSpeed: Button
    private lateinit var btnToggleWindowHost: Button
    private lateinit var btnToggleVdDpi: Button
    private lateinit var btnToggleWifiAdbAuto: Button
    private lateinit var btnToggleDebugHttp: Button
    private lateinit var btnToggleDebugRecord: Button
    private lateinit var btnToggleWifiAdb: Button
    private lateinit var btnRestartZoneApp: Button
    private lateinit var tvSettingsTopBarHeight: TextView
    private lateinit var sportCockpitGauge: SportCockpitView
    private lateinit var nightDriveOverlay: View
    private lateinit var tvNightDriveClock: TextView
    private lateinit var tvNightDriveSpeed: TextView
    private lateinit var seekQuickBrightness: SeekBar
    private lateinit var tvQuickBrightnessVal: TextView
    private lateinit var tvOutsideUnderTitle: TextView
    private lateinit var tvVehicleBadges: TextView
    private lateinit var vehiclePillRow: LinearLayout
    private lateinit var vehicleHeroCar: CarRenderView
    private lateinit var vehicleWidgetCar: CarRenderView
    private lateinit var navigationStandbyCar: CarRenderView
    private lateinit var vehicleArtworkRenderer: VehicleArtworkRenderer
    private lateinit var carTelemetryOverlay: com.c207.drive.ui.CarTelemetryOverlayView
    private var lastVehiclePillKey = ""
    private val blinkerAnimator = BlinkerAnimator()
    private val blinkerTickRunnable = Runnable { renderBlinker() }
    private var lastRenderedStatus: VehicleStatus = VehicleStatus(null, false, null)
    private lateinit var tvClimateTempLeft: TextView
    private lateinit var tvClimateTempRight: TextView
    private lateinit var tvClimateModes: TextView
    private lateinit var tvClimateStatus: TextView
    private lateinit var pbClimateFan: android.widget.ProgressBar
    private var selectedSettingsTab: View? = null
    private lateinit var topVisorStrip: View
    private lateinit var vTopAccentBar: View

    // Workspace Studio Views
    private lateinit var previewZone1: View
    private lateinit var previewZone2: View
    private lateinit var previewZone3: View
    private lateinit var tvPreviewZone1Title: TextView
    private lateinit var tvPreviewZone1Dims: TextView
    private lateinit var tvPreviewZone2Title: TextView
    private lateinit var tvPreviewZone2Dims: TextView
    private lateinit var tvPreviewZone3Title: TextView
    private lateinit var tvPreviewZone3Dims: TextView
    private lateinit var seekZoneRatio: SeekBar
    private lateinit var tvStudioValidation: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        setContentView(R.layout.activity_main)
        themeEngine = CockpitThemeEngine(findViewById(android.R.id.content))

        settingsStore = DriveSettingsStore(this)
        pendingHostImportRollback = settingsStore.pendingHostImport()
        settings = settingsStore.load().let { loaded ->
            if (loaded.hideStatusBar) loaded.copy(hideStatusBar = false).also { settingsStore.save(it) } else loaded
        }
        cockpitStore = CockpitStore(
            ShellStateV3(
                selectedSceneId = settings.activeProfileId,
                appliedSceneId = settings.activeProfileId,
                lastSplitSceneId = settings.lastSplitSceneId,
                activeNavPackage = settings.sceneContent(settings.activeProfileId).navPackage,
                activeMediaPackage = settings.sceneContent(settings.activeProfileId).mediaPackage ?: "ru.yandex.music",
                motionMode = settings.motionMode
            )
        )
        taskController = FreeformTaskController()
        zoneFrameOverlay = ZoneFrameOverlay(this)
        veilOverlay = ZoneTransitionVeilOverlay(this)
        overlayHost = ShellOverlayWindowHost(this, ::handlePanelBackKey, ::returnKeyboardToWorkspace,
            onBackLongPressed = { openPanelFromDock(dockApps, CockpitCommand.OpenApplications) },
            onMediaKey = { handleHardwareMedia(it, "android") },
            onObservedKey = { observeHardwareKey(it, "overlay") },
            onKnobRotateKey = ::handleKnobRotateKey,
            onTouchInteraction = ::clearKnobFocusVisuals)
        oemGate = OemActionGate(this)
        accSleepStartGate.sync(oemGate.accSleeping() == true)
        commandRouter = CommandRouter(cockpitStore, createEffectHandler())

        bindViews()
        dockSelectionIndicator = DockSelectionIndicator(findViewById(R.id.shellDock))
        vdHost = VirtualDisplayZoneHost(
            this,
            findViewById(R.id.workspaceLayer),
            onZoneTouched = { zoneId ->
                cockpitStore.dispatch(ShellEvent.FocusZone(zoneId))
                vdHost.setFocusedZone(zoneId)
            },
            onZoneClosed = { zoneId ->
                if (zoneId == "media" && temporaryMusicSceneId != null) {
                    temporaryMusicSceneId = null
                    openingMusicFrameGeneration = null
                    if (!cockpitStore.state.isSceneTransitionActive) updateSceneLayout(settings.profile(settings.activeProfileId))
                }
                if (zoneId in settings.activeZoneApps) {
                    settings = settings.copy(activeZoneApps = settings.activeZoneApps - zoneId)
                    settingsStore.save(settings)
                }
                if (zoneId == "media" && cockpitStore.state.activeZoneId == "media" && vdHost.activePackageForZone("nav") != null) {
                    cockpitStore.dispatch(ShellEvent.FocusZone("nav"))
                    vdHost.setFocusedZone("nav")
                } else if (zoneId == "nav" && cockpitStore.state.activeZoneId == "nav" && vdHost.activePackageForZone("media") != null) {
                    cockpitStore.dispatch(ShellEvent.FocusZone("media"))
                    vdHost.setFocusedZone("media")
                } else {
                    vdHost.setFocusedZone(cockpitStore.state.activeZoneId)
                }
                updateObservedMusicVisibility(immediate = true)
                if (!cockpitStore.state.isSceneTransitionActive && !cockpitStore.state.windowChangesSuspended && cockpitStarted) {
                    val native = if (zoneId == "nav") leftZonePlaceholder else musicCompanionPanel
                    if (zoneId == "nav" || musicWidgetExposed) motion.revealContent(native, cockpitStore.state.motionMode, 180L)
                }
                updateDiagnosticsView()
            }
        )
        vdHost.setDensityDpi(settings.vdDpi)
        val metrics = windowManager.currentWindowMetrics
        layoutSnapshot = displayLayout(metrics.windowInsets, metrics.bounds)
        updateSceneLayout(presentedProfile(liveProfile(settings.activeProfileId), cockpitStore.state.maximizedZoneId))
        setupInsets()
        setupCoreControllers()
        setupDockListeners()
        setupWorkspaceListeners()
        setupStartMenuListeners()
        setupScenePickerListeners()
        setupVehicleCenterListeners()
        setupQuickControlsListeners()
        setupSettingsV3Listeners()
        setupAppearanceControls()
        setupWorkspaceStudioListeners()
        setupAppTargetPickerListeners()
        val shellDockView = findViewById<ViewGroup>(R.id.shellDock)
        dockFocusRoot = shellDockView
        dockFocusRoot.isFocusableInTouchMode = true
        dockFocusRoot.defaultFocusHighlightEnabled = false
        dockFocusRoot.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        motion.animateCockpitEntrance(
            listOf(leftZonePlaceholder, musicCompanionPanel),
            shellDockView,
            cockpitStore.state.motionMode
        )
        motion.attachTactilePress(
            listOf<View>(
                launchNavigatorButton,
                findViewById(R.id.btnNavigationZoneActions),
                findViewById(R.id.btnPlayPause),
                findViewById(R.id.btnPrev),
                findViewById(R.id.btnNext),
                btnLike, btnDislike, btnDockPlayPause,
                findViewById(R.id.btnDockPrev),
                findViewById(R.id.btnDockNext),
                findViewById(R.id.btnSceneCity),
                findViewById(R.id.btnScene5050),
                findViewById(R.id.btnSceneInfo),
                findViewById(R.id.btnSceneFocus),
                findViewById(R.id.btnSceneMedia),
                findViewById(R.id.btnOpenSceneEditorFromPicker),
                btnToggleAccent,
                findViewById(R.id.btnQuickScreenOff),
                findViewById(R.id.btnOpenAllSettings)
            )
        ) { cockpitStore.state.motionMode }
        val overlayPanels = findViewById<View>(R.id.overlayPanels)
        overlayHost.attach(
            dock = shellDockView,
            scrim = overlayPanels,
            layout = layoutSnapshot
        )
        setupBackHandler()
        startMenuPanel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionCatalogFloatingControls() }
        scenePickerPanel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionPanelFloatingClose(scenePickerPanel) }
        settingsV3Panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionPanelFloatingClose(settingsV3Panel) }
        quickControlsPanel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionPanelFloatingClose(quickControlsPanel, fromLeft = true) }
        var renderedState: ShellStateV3? = null
        var renderedSlot: ContextSlotState? = null
        cockpitStore.addListener { state, slot ->
            val previous = renderedState
            val modeChanged = previous?.motionMode != state.motionMode
            renderedState = state
            if (previous?.transactionPhase?.inProgress == true && !state.transactionPhase.inProgress) {
                pendingHostImportRollback?.let { prior ->
                    val committed = state.transactionPhase == TransactionPhase.COMMITTED
                    if (settingsStore.finishHostImport(if (committed) null else prior)) {
                        pendingHostImportRollback = null
                        if (!committed) {
                            settings = prior
                            snapBackHandler.post { if (!isDestroyed) recreate() }
                            return@addListener
                        }
                    }
                }
                pendingImportRollback?.takeIf {
                    pendingImportRollbackGeneration == null ||
                        pendingImportRollbackGeneration == state.transactionGeneration
                }?.let { prior ->
                    pendingImportRollback = null
                    pendingImportRollbackGeneration = null
                    if (state.transactionPhase == TransactionPhase.COMMITTED) {
                        Toast.makeText(this, "Настройки применены", Toast.LENGTH_SHORT).show()
                    } else {
                        settings = prior
                        settingsStore.saveConfirmed(prior)
                        snapBackHandler.post { if (!isDestroyed) recreate() }
                    }
                }
                val committed = state.transactionPhase == TransactionPhase.COMMITTED
                val gestureEntering = navigationGestureEntering
                navigationGestureEntering = false
                if (navigationGestureRestoring) {
                    if (committed) navigationGestureReturn = null
                    navigationGestureRestoring = false
                    pendingGestureClearGeneration = null
                } else {
                    if (pendingGestureClearGeneration == state.transactionGeneration) {
                        pendingGestureClearGeneration = null
                        if (committed) navigationGestureReturn = null
                    }
                    if (!committed && state.maximizedZoneId != "nav") {
                        navigationGestureReturn = null
                    }
                }
                if (gestureEntering && !committed && state.maximizedZoneId != "nav") {
                    navigationGestureReturn = null
                }
            }
            applySystemPriority(previous, state)
            if (modeChanged && settings.motionMode != state.motionMode) {
                settings = settings.copy(motionMode = state.motionMode)
                settingsStore.save(settings)
            }
            if (modeChanged && ::miniCockpitWidget.isInitialized) miniCockpitWidget.motionMode = state.motionMode
            if (modeChanged && state.motionMode == MotionMode.OFF) {
                motion.cancelAll()
                veilOverlay.hideAllImmediate()
                renderedContextSurface = null
            }
            if (previous == null || overlayStateChanged(previous, state)) syncOverlayViews(state)
            val newTransition = slot.kind == ContextSlotKind.SCENE_TRANSITION &&
                previous?.transactionGeneration != state.transactionGeneration
            if (newTransition) cancelSceneStatus()
            if (cockpitStarted && !state.windowChangesSuspended && !waitingForDisplayReturn &&
                (renderedSlot != slot || modeChanged || newTransition)
            ) updateDockContextSlot(slot)
            renderedSlot = slot
            if (modeChanged || previous?.appliedSceneId != state.appliedSceneId) applyThemeAndLabels()
        }
        applyStatusBarMode()
        applyThemeAndLabels()

        // Start persistent car & media listeners across foreground/background transitions
        mediaController.start()
        eventBridge.start()
        iEventServiceBridge.start()
        syncOemAccSleeping()
        telemetryController.start(accSleeping = cockpitStore.state.accSleeping)
        telemetryRunning = true
        mcuLogObserver.rawFrameCache = rawFrameCache
        if (!cockpitStore.state.accSleeping) mcuLogObserver.start()
        if (!cockpitStore.state.accSleeping) {
            iEventServiceBridge.setCanGatherStreamEnabled(true, busIndex = 1)
        }
        if (settings.wifiAdbAutoStart) {
            Thread { WifiAdbController.enableTcp5555() }.start()
        }
        syncDebugTools()
        window.decorView.post { if (!isDestroyed && ::musicAutostart.isInitialized) musicAutostart.onLauncherReady() }
    }

    override fun onResume() {
        super.onResume()
        cockpitResumed = true
        if (useVirtualDisplay && !cockpitStore.state.accSleeping) {
            vdHost.setDisplayAwake("nav", true, "resume")
            vdHost.setFocusedZone(cockpitStore.state.activeZoneId)
        }
        applyThemeAndLabels()
        renderBlinker()
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val currentHome = packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        val launcherLabel = currentHome?.takeUnless { it.activityInfo.packageName == "android" }
            ?.loadLabel(packageManager)
        settingsV3Panel.findViewById<Button>(R.id.btnChooseHomeApp).text = if (launcherLabel == null) {
            getString(R.string.settings_home_app)
        } else {
            getString(R.string.settings_home_app_current, launcherLabel)
        }
        // Return to the main screen: claim the knob for the shell when settled
        // (no-op while a scene transition is still running; the settled-main
        // path in syncOverlayViews claims it when the transition finishes).
        if (cockpitStarted && cockpitStore.state.activePanel == ShellPanel.NONE) {
            focusMainDisplayForShell()
            claimDockKeyboard(panelOpener ?: dockVehicle, fromTouch = true)
        }
        if (::musicAutostart.isInitialized) musicAutostart.onLauncherReady()
    }

    override fun onPause() {
        cockpitResumed = false
        stopBlinker()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        if (::preferredWifi.isInitialized && settings.preferredWifiAutoConnect && !cockpitStore.state.accSleeping) preferredWifi.start()
        cockpitStarted = true
        displayManager.registerDisplayListener(displayListener, snapBackHandler)
        refreshCockpitDisplayState()
        syncOemAccSleeping()
        refreshComandDisplayOwnership()
        eventBridge.refreshCallStatus()
        if (waitingForDisplayReturn || cockpitStore.state.windowChangesSuspended) {
            scheduleDisplayOwnershipCheck()
        } else if (freeformTasks.observePackageVisibility("com.ivicar.avm") == ObservedVisibility.VISIBLE) {
            cockpitStore.dispatch(ShellEvent.CameraLaunchChanged(true))
        } else {
            overlayHost.setDockVisible(true)
            renderDockContextSlot(cockpitStore.currentContextSlot(), instant = true)
            scheduleForegroundRestore()
        }
        updateTopClockAndConn()
        snapBackHandler.postDelayed(snapBackRunnable, 1200L)
        syncZoneFrames()
    }

    private fun syncOemAccSleeping() {
        val sleeping = oemGate.accSleeping() ?: return
        accSleepStartGate.sync(sleeping)
        cockpitStore.dispatch(ShellEvent.AccSleepChanged(sleeping))
    }

    private fun applySystemPriority(previous: ShellStateV3?, state: ShellStateV3) {
        if (::telemetryController.isInitialized && state.accSleeping != previous?.accSleeping) {
            gearObservationGeneration++
            lastGearSnapshotAt = -10000L
            telemetryController.setAccSleeping(state.accSleeping)
            if (::boardJournalService.isInitialized) boardJournalService.onAccSleeping(state.accSleeping)
            if (telemetryRunning && previous != null) {
                if (state.accSleeping) mcuLogObserver.stop() else mcuLogObserver.start()
                iEventServiceBridge.setCanGatherStreamEnabled(!state.accSleeping)
            }
            // Sleep starts are recorded only by AccSleepSessionGate from observed OEM
            // broadcasts, not from startup state reconciliation.
            if (::musicAutostart.isInitialized && !state.accSleeping) {
                musicAutostart.onLauncherReady()
            }
        }
        val wasSuspended = previous?.windowChangesSuspended == true
        if (state.cameraLaunchPending && previous?.cameraLaunchPending != true) {
            cameraRequestAtMs = android.os.SystemClock.uptimeMillis()
        }
        if (state.comandLaunchPending && previous?.comandLaunchPending != true) {
            comandRequestAtMs = android.os.SystemClock.uptimeMillis()
        }
        if (state.windowChangesSuspended) {
            if (!wasSuspended && !waitingForDisplayReturn) {
                restoreAfterPriority = true
                displayWasTakenOver = false
            }
            if (state.accSleeping || !state.displayAwake || state.oemCameraActive ||
                state.systemCallActive || state.comandDisplayActive
            ) {
                displayWasTakenOver = true
            }
            if (state.accSleeping && previous?.accSleeping != true) {
                iEventServiceBridge.setMonitoringEnabled(false)
                if (::preferredWifi.isInitialized) preferredWifi.stop()
                restoreAfterPriority = restoreAfterPriority && settings.autoRestoreAfterAcc
                mediaController.pauseForSuspend()
                // ACC sleep pauses playback without a guaranteed MediaSession render;
                // clear the third-party broadcast explicitly if it was announced active.
                if (settings.thirdPartyMediaBroadcast && lastThirdPartyMediaActive == true) {
                    lastThirdPartyMediaActive = false
                    eventBridge.notifyThirdPartyMediaActive(false)
                }
                settingsStore.save(settings)
                hideTransientFullscreenOverlays()
                if (useVirtualDisplay) vdHost.setDisplayAwake("nav", false, "priority:acc")
            }
            if ((state.oemCameraActive || state.cameraLaunchPending) &&
                previous?.oemCameraActive != true && previous?.cameraLaunchPending != true
            ) restoreAfterPriority = restoreAfterPriority && settings.autoRestoreAfter360
            if (!wasSuspended) {
                stopBlinker()
                waitingForDisplayReturn = true
                pendingForegroundRestore?.let(snapBackHandler::removeCallbacks)
                pendingForegroundRestore = null
                cancelSceneAfterPanel()
                cancelSceneStatus()
                motion.cancelAll()
                renderedContextSurface = null
                taskController.setOemPriorityActive(true)
                overlayHost.setDockVisible(false)
                veilOverlay.hideAllImmediate()
                zoneFrameOverlay.hideAll()
            }
        }
        if (previous == null || wasSuspended != state.windowChangesSuspended ||
            previous.cameraLaunchPending != state.cameraLaunchPending ||
            previous.oemCameraActive != state.oemCameraActive ||
            previous.comandLaunchPending != state.comandLaunchPending ||
            previous.comandDisplayActive != state.comandDisplayActive ||
            previous.accSleeping != state.accSleeping ||
            previous.displayAwake != state.displayAwake
        ) scheduleDisplayOwnershipCheck()
        if (wasSuspended && !state.windowChangesSuspended) renderBlinker()
    }

    private fun scheduleDisplayOwnershipCheck(delayMs: Long = 160L) {
        snapBackHandler.removeCallbacks(displayReturnCheck)
        if (cockpitStarted && waitingForDisplayReturn) {
            snapBackHandler.postDelayed(displayReturnCheck, delayMs)
        }
    }

    private fun recheckDisplayOwnership() {
        if (!cockpitStarted) return
        refreshCockpitDisplayState()
        refreshComandDisplayOwnership()
        val state = cockpitStore.state
        if (!state.displayAwake || state.accSleeping || state.oemCameraActive || state.systemCallActive) return
        if (state.comandDisplayActive) {
            scheduleDisplayOwnershipCheck(400L)
            return
        }
        if (!freeformTasks.sceneCanResume(taskId, "com.ivicar.avm")) {
            displayWasTakenOver = true
            scheduleDisplayOwnershipCheck(400L)
            return
        }
        if (state.comandLaunchPending) {
            val remaining = 1800L - (android.os.SystemClock.uptimeMillis() - comandRequestAtMs)
            if (remaining > 0) {
                scheduleDisplayOwnershipCheck(remaining.coerceAtMost(320L))
            } else {
                restoreAfterPriority = restoreAfterPriority && displayWasTakenOver
                cockpitStore.dispatch(ShellEvent.ComandLaunchChanged(false))
            }
            return
        }
        if (state.cameraLaunchPending) {
            val remaining = 1800L - (android.os.SystemClock.uptimeMillis() - cameraRequestAtMs)
            if (remaining > 0) scheduleDisplayOwnershipCheck(remaining)
            else cockpitStore.dispatch(ShellEvent.CameraLaunchChanged(false))
            return
        }

        waitingForDisplayReturn = false
        if (::preferredWifi.isInitialized && settings.preferredWifiAutoConnect) preferredWifi.start()
        if (useVirtualDisplay) vdHost.setDisplayAwake("nav", true, "priority:restore")
        taskController.setOemPriorityActive(false)
        overlayHost.setDockVisible(true)
        updateObservedMusicVisibility(immediate = true)
        renderDockContextSlot(cockpitStore.currentContextSlot(), instant = true)
        syncZoneFrames()
        if (restoreAfterPriority || !initialSceneDispatched) scheduleForegroundRestore()
        if (::musicAutostart.isInitialized) musicAutostart.onLauncherReady()
    }

    private fun refreshCockpitDisplayState() {
        val awake = displayManager.getDisplay(cockpitDisplayId)?.state == Display.STATE_ON
        if (awake != cockpitStore.state.displayAwake) {
            cockpitStore.dispatch(ShellEvent.DisplayAwakeChanged(awake))
        }
    }

    private fun refreshComandDisplayOwnership() {
        val active = oemGate.originalDisplayActive() ?: return
        val state = cockpitStore.state
        if (state.comandDisplayActive == active) return
        cockpitStore.dispatch(ShellEvent.ComandDisplayChanged(active))
        if (active && state.comandLaunchPending) settingsStore.recordRecentApp("com.szchoiceway.customerui")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDebugIntent(intent)
        if (intent.flags and Intent.FLAG_ACTIVITY_REORDER_TO_FRONT == 0) {
            if (waitingForDisplayReturn) scheduleDisplayOwnershipCheck() else scheduleForegroundRestore()
        }
    }

    /** ADB-friendly toggle: adb shell am start -n com.c207.drive/.MainActivity -a com.c207.drive.action.DEBUG --ez http true --ez rec true */
    private fun handleDebugIntent(intent: Intent?) {
        if (intent?.action != "com.c207.drive.action.DEBUG") return
        var changed = false
        if (intent.hasExtra("http")) {
            val enabled = intent.getBooleanExtra("http", settings.debugHttpEnabled)
            if (enabled != settings.debugHttpEnabled) {
                settings = settings.copy(debugHttpEnabled = enabled)
                settingsStore.save(settings)
                syncDebugTools()
                changed = true
            } else {
                syncDebugTools()
            }
        }
        if (intent.hasExtra("rec")) {
            val wantRec = intent.getBooleanExtra("rec", debugRecorder?.isRunning() == true)
            val running = debugRecorder?.isRunning() == true
            if (wantRec && !running) startDebugRecorder() else if (!wantRec && running) stopDebugRecorder()
            changed = true
        }
        Toast.makeText(this, "Debug: http={settings.debugHttpEnabled} rec={debugRecorder?.isRunning() == true}", Toast.LENGTH_SHORT).show()
    }

    override fun onPostResume() {
        super.onPostResume()
        if (!initialSceneDispatched) {
            updateDisplayLayout(windowManager.currentWindowMetrics.windowInsets)
        }
    }

    private fun scheduleForegroundRestore() {
        pendingForegroundRestore?.let(snapBackHandler::removeCallbacks)
        val requestedAfterGeneration = cockpitStore.state.transactionGeneration
        val restore = Runnable {
            pendingForegroundRestore = null
            val state = cockpitStore.state
            if (!cockpitStarted || !measuredSceneLayout || state.windowChangesSuspended || waitingForDisplayReturn ||
                state.isSceneTransitionActive ||
                state.transactionGeneration != requestedAfterGeneration
            ) return@Runnable
            val command = if (initialSceneDispatched) {
                CockpitCommand.ReturnToCockpit
            } else {
                val scene = if (pendingHostImportRollback == null && settings.startupMode == StartupMode.DRIVING_7030) {
                    BuiltInProfiles.ID_CITY_70_30
                } else {
                    settings.activeProfileId
                }
                CockpitCommand.SwitchScene(scene)
            }
            val result = commandRouter.dispatch(command)
            if (command is CockpitCommand.SwitchScene &&
                (result.progress == CommandProgress.FAILED || result.progress == CommandProgress.BLOCKED)) {
                pendingHostImportRollback?.let { prior ->
                    if (settingsStore.finishHostImport(prior)) {
                        pendingHostImportRollback = null
                        settings = prior
                        recreate()
                    }
                }
            }
        }
        pendingForegroundRestore = restore
        snapBackHandler.post(restore)
    }

    override fun onStop() {
        super.onStop()
        stopBlinker()
        if (::preferredWifi.isInitialized) preferredWifi.stop()
        if (useVirtualDisplay) vdHost.setDisplayAwake("nav", false, "onStop")
        cockpitStarted = false
        displayManager.unregisterDisplayListener(displayListener)
        if (waitingForDisplayReturn) displayWasTakenOver = true
        snapBackHandler.removeCallbacks(displayReturnCheck)
        snapBackHandler.removeCallbacks(snapBackRunnable)
        cancelSceneAfterPanel()
        cancelSceneStatus()
        renderedContextSurface = null
        stopArtworkDemo()
        dockSelectionIndicator.select(null, MotionMode.OFF)
        motion.cancelAll()
        cockpitStore.dispatch(ShellEvent.ClosePanels)
        val state = cockpitStore.state
        if (state.isSceneTransitionActive) {
            freeformTasks.cancelPendingPlacements()
            cockpitStore.dispatch(ShellEvent.TransactionUpdated(state.transactionGeneration, TransactionPhase.IDLE, detail = null))
        }
        pendingForegroundRestore?.let(snapBackHandler::removeCallbacks)
        pendingForegroundRestore = null
        hideTransientFullscreenOverlays()
        overlayHost.setDockVisible(false)
        zoneFrameOverlay.hideAll()
        veilOverlay.hideAllImmediate()
        if (!useVirtualDisplay && !state.windowChangesSuspended && !waitingForDisplayReturn) {
            freeformTasks.demoteOrphanedFreeformZones()
        }
    }

    override fun onDestroy() {
        if (::preferredWifi.isInitialized) preferredWifi.close()
        if (::vehicleArtworkRenderer.isInitialized) vehicleArtworkRenderer.close()
        // Safety net: never leave the panel dimmed if destruction skips onStop's restore.
        restoreNightDriveBrightness()
        // Never leave a stale "third-party media active" announcement behind.
        if (::eventBridge.isInitialized && settings.thirdPartyMediaBroadcast && lastThirdPartyMediaActive == true) {
            lastThirdPartyMediaActive = false
            eventBridge.notifyThirdPartyMediaActive(false)
        }
        if (::dockSelectionIndicator.isInitialized) dockSelectionIndicator.release()
        stopDebugHttp()
        stopDebugRecorder()
        debugRecordExecutor.shutdownNow()
        super.onDestroy()
        snapBackHandler.removeCallbacksAndMessages(null)
        if (::musicAutostart.isInitialized) musicAutostart.cancel()
        if (::warmMusicHost.isInitialized) warmMusicHost.release()
        mediaController.stop()
        eventBridge.stop()
        mcuLogObserver.stop()
        iEventServiceBridge.setCanGatherStreamEnabled(false)
        iEventServiceBridge.stop()
        deviceWorker.shutdownNow()
        if (::boardJournalOverlay.isInitialized) boardJournalOverlay.hide()
        if (::boardJournalService.isInitialized) boardJournalService.shutdown()
        telemetryController.stop()
        overlayHost.release()
        veilOverlay.hideAllImmediate()
        vdHost.release()
        zoneFrameOverlay.release()
        taskController.release()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (useVirtualDisplay && level >= TRIM_MEMORY_RUNNING_LOW) {
            val keep = buildSet {
                if (vdHost.activePackageForZone("nav") != null) add("nav")
                if (vdHost.activePackageForZone("media") != null) add("media")
            }
            vdHost.releaseInactiveZones(keep)
        }
    }

    private var lastHardwareKey = 0
    private var lastHardwareSource = ""
    private var lastHardwareAt = 0L

    private fun handleHardwareMedia(key: Int, source: String, scanCode: Int = -1, eventTimeMs: Long = 0L): Boolean {
        val state = cockpitStore.state
        if (state.windowChangesSuspended || waitingForDisplayReturn || mediaController.activePackage() == null) {
            android.util.Log.d("C207MediaKey", "ignored key=$key source=$source scan=$scanCode suspended=" + state.windowChangesSuspended + " session=" + mediaController.activePackage())
            return false
        }
        val now = android.os.SystemClock.elapsedRealtime()
        // Cross-source dedupe: the same physical press can arrive via the Android
        // key path and EventCenter CAN within ~100 ms; dispatch exactly once.
        // Diagnostics log carries key/source/scanCode/eventTime only — never track names.
        if (lastHardwareKey == key && lastHardwareSource != source && now - lastHardwareAt <= 100) return true
        lastHardwareKey = key
        lastHardwareSource = source
        lastHardwareAt = now
        android.util.Log.d("C207MediaKey", "key=$key source=$source scan=$scanCode t=$eventTimeMs session=${mediaController.activePackage()}")
        if (key == KeyEvent.KEYCODE_MEDIA_PAUSE && oemGate.accSleeping() == true) {
            // EventService.mcuAccOff injects KEYCODE_MEDIA_PAUSE on ACC off; that is a
            // suspend pause, not a user pause, and must not latch manualPause.
            android.util.Log.d("C207MediaKey", "suspend pause during ACC sleep")
            if (::musicAutostart.isInitialized) musicAutostart.onAccSleepStarted()
            mediaController.pauseForSuspend()
            return true
        }
        val command = when (key) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> CockpitCommand.MediaNext
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> CockpitCommand.MediaPrev
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> CockpitCommand.MediaPlayPause
            KeyEvent.KEYCODE_MEDIA_PLAY -> { mediaController.play(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { mediaController.pause(); return true }
            else -> return false
        }
        commandRouter.dispatch(command)
        return true
    }

    private fun observeHardwareKey(event: KeyEvent, source: String) {
        // Unconditional trace: hardware keys are rare, and this is the only way
        // to prove whether a knob/key event reached the activity at all.
        android.util.Log.d("C207HardwareKey", "source=$source code=" + event.keyCode + " scan=" + event.scanCode +
            " action=" + event.action + " repeat=" + event.repeatCount + " src=" + event.source +
            " meta=" + event.metaState + " t=" + event.eventTime)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        observeHardwareKey(event, "activity")
        if (routeKnobKey(event, fromOverlay = false)) return true
        if (event.keyCode == KeyEvent.KEYCODE_BACK && cockpitStarted && !cockpitStore.state.windowChangesSuspended) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) {
                if (event.eventTime - event.downTime >= android.view.ViewConfiguration.getLongPressTimeout()) {
                    openPanelFromDock(dockApps, CockpitCommand.OpenApplications)
                } else if (!handleCockpitBack()) sendBackToActiveZone()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                if ((event?.repeatCount ?: 0) > 0) return true
                if (handleHardwareMedia(keyCode, "android", event?.scanCode ?: -1, event?.eventTime ?: 0L)) return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun bindViews() {
        overlayScrim = findViewById(R.id.overlayScrim)
        startMenuPanel = findViewById(R.id.startMenuPanel)
        scenePickerPanel = findViewById(R.id.scenePickerPanel)
        zoneActionsPanel = findViewById(R.id.zoneActionsPanel)
        vehicleCenterPanel = findViewById(R.id.vehicleCenterPanel)
        quickControlsPanel = findViewById(R.id.quickControlsPanel)
        settingsV3Panel = findViewById(R.id.settingsV3Panel)
        workspaceStudioPanel = findViewById(R.id.workspaceStudioPanel)
        appTargetPickerPanel = findViewById(R.id.appTargetPickerPanel)

        dockApps = findViewById(R.id.dockApps)
        dockScene = findViewById(R.id.dockScene)
        dockSceneIcon = findViewById(R.id.dockSceneIcon)
        dockVehicle = findViewById(R.id.dockVehicle)
        dockMediaPill = findViewById(R.id.dockMediaPill)
        dockMediaBackdrop = findViewById(R.id.dockMediaBackdrop)
        dockMediaActions = findViewById(R.id.dockMediaActions)
        dockIdleClockBar = findViewById(R.id.dockIdleClockBar)
        tvDockClock = findViewById(R.id.tvDockClock)
        dockSystemShade = findViewById(R.id.dockSystemShade)
        dockSystemShadeIcon = findViewById(R.id.dockSystemShadeIcon)
        dockSystemShadeLabel = findViewById(R.id.dockSystemShadeLabel)
        vTopBarAmberLine = findViewById(R.id.vTopBarAmberLine)
        dockStatusCapsule = findViewById(R.id.dockStatusCapsule)
        viewContextDot = findViewById(R.id.viewContextDot)
        tvContextTitle = findViewById(R.id.tvContextTitle)
        tvContextSubtitle = findViewById(R.id.tvContextSubtitle)
        dockQuickControls = findViewById(R.id.dockQuickControls)
        tvDockEmblem = findViewById(R.id.tvDockEmblem)
        ivDockCover = findViewById(R.id.ivDockCover)
        tvDockTrack = findViewById(R.id.tvDockTrack)
        tvDockArtist = findViewById(R.id.tvDockArtist)
        btnDockPlayPause = findViewById(R.id.btnDockPlayPause)
        tvTargetPickerPackage = findViewById(R.id.tvTargetPickerPackage)

        leftZonePlaceholder = findViewById(R.id.leftZonePlaceholder)
        musicCompanionPanel = findViewById(R.id.musicCompanionPanel)
        musicArtwork = findViewById(R.id.coverFrame)
        musicArtwork.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncZoneFrames() }
        vehicleZoneCard = findViewById(R.id.vehicleZoneCard)
        launchNavigatorButton = findViewById(R.id.btnLaunchNavigator)
        ivCover = findViewById(R.id.ivCover)
        ivModernAlbum = findViewById(R.id.ivModernAlbum)
        ivMediaBackgroundTexture = findViewById(R.id.ivMediaBackgroundTexture)
        ivMediaPlaceholder = findViewById(R.id.ivMediaPlaceholder)
        mediaControlDeck = findViewById(R.id.mediaControlDeck)
        mediaControlDeck.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncZoneFrames() }
        tvTitle = findViewById(R.id.tvTitle)
        tvArtist = findViewById(R.id.tvArtist)
        seekTrack = findViewById(R.id.seekTrack)
        tvElapsed = findViewById(R.id.tvElapsed)
        tvDuration = findViewById(R.id.tvDuration)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnLike = findViewById(R.id.btnLike)
        btnDislike = findViewById(R.id.btnDislike)
        mediaPresentation = GrandTouringMedia(musicCompanionPanel)
        musicCompanionPanel.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            mediaPresentation.resize(right - left)
        }
        for (control in listOf(seekTrack, mediaPresentation.console)) {
            control.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncZoneFrames() }
        }

        etStartSearch = findViewById(R.id.etStartSearch)
        catalogGrid = findViewById(R.id.catalogGrid)
        catalogFloatingControls = findViewById(R.id.catalogFloatingControls)
        btnPanelFloatingClose = findViewById(R.id.btnPanelFloatingClose)
        btnCatalogFloatingClose = findViewById(R.id.btnCatalogFloatingClose)
        btnCatalogSearchToggle = findViewById(R.id.btnCatalogSearchToggle)

        diagnosticsPanel = findViewById(R.id.diagnosticsPanel)
        tvVehicleStatus = findViewById(R.id.tvVehicleStatus)
        tvZone3CanStatus = findViewById(R.id.tvZone3CanStatus)
        miniCockpitWidget = findViewById(R.id.miniCockpitWidget)
        tvZone3TripFooter = findViewById(R.id.tvZone3TripFooter)
        tvZone3TripFooter.setOnClickListener {
            if (::boardJournalOverlay.isInitialized) {
                commandRouter.dispatch(CockpitCommand.OpenVehicleCenter)
                boardJournalOverlay.show(com.c207.drive.journal.BoardJournalOverlay.Tab.CURRENT)
                setPanelEntryFocus(cockpitStore.state, boardJournalOverlay.rootView as? ViewGroup)
            }
        }
        tvZone3Gear = findViewById(R.id.tvZone3Gear)
        tvZone3Speed = findViewById(R.id.tvZone3Speed)
        tvZone3Rpm = findViewById(R.id.tvZone3Rpm)
        tvZone3Temps = findViewById(R.id.tvZone3Temps)
        tvZone3Power = findViewById(R.id.tvZone3Power)
        tvZone3ClimL = findViewById(R.id.tvZone3ClimL)
        tvZone3ClimR = findViewById(R.id.tvZone3ClimR)
        tvZone3ClimStatus = findViewById(R.id.tvZone3ClimStatus)
        pbZone3ClimFan = findViewById(R.id.pbZone3ClimFan)
        zone3GearContainer = findViewById(R.id.zone3GearContainer)
        zone3TelemetryContainer = findViewById(R.id.zone3TelemetryContainer)
        zone3ClimateContainer = findViewById(R.id.zone3ClimateContainer)
        tvZone3EmptyStatus = findViewById(R.id.tvZone3EmptyStatus)
        btnToggleAccRestore = findViewById(R.id.btnToggleAccRestore)
        tvDiagnosticEvents = findViewById(R.id.tvDiagnosticEvents)
        tvDiagnosticsInfo = findViewById(R.id.tvDiagnosticsInfo)

        btnToggleStartup = findViewById(R.id.btnToggleStartup)
        btnToggleAccent = findViewById(R.id.btnToggleAccent)
        btnToggleSpeedSource = findViewById(R.id.btnToggleSpeedSource)
        btnToggleWheelArtwork = findViewById(R.id.btnToggleWheelArtwork)
        btnSteeringThreshold = findViewById(R.id.btnSteeringThreshold)
        btnBlinkerSpeed = findViewById(R.id.btnBlinkerSpeed)
        btnToggleWindowHost = findViewById(R.id.btnToggleWindowHost)
        btnToggleVdDpi = findViewById(R.id.btnToggleVdDpi)
        btnToggleWifiAdbAuto = findViewById(R.id.btnToggleWifiAdbAuto)
        btnToggleDebugHttp = findViewById(R.id.btnToggleDebugHttp)
        btnToggleDebugRecord = findViewById(R.id.btnToggleDebugRecord)
        btnToggleWifiAdb = findViewById(R.id.btnToggleWifiAdb)
        btnRestartZoneApp = findViewById(R.id.btnRestartZoneApp)
        tvSettingsTopBarHeight = findViewById(R.id.tvSettingsTopBarHeight)
        sportCockpitGauge = findViewById(R.id.sportCockpitGauge)
        nightDriveOverlay = findViewById(R.id.nightDriveOverlay)
        tvNightDriveClock = findViewById(R.id.tvNightDriveClock)
        tvNightDriveSpeed = findViewById(R.id.tvNightDriveSpeed)
        seekQuickBrightness = findViewById(R.id.seekQuickBrightness)
        tvQuickBrightnessVal = findViewById(R.id.tvQuickBrightnessVal)
        tvOutsideUnderTitle = findViewById(R.id.tvOutsideUnderTitle)
        tvVehicleBadges = findViewById(R.id.tvVehicleBadges)
        vehiclePillRow = findViewById(R.id.vehiclePillRow)
        vehicleHeroCar = findViewById(R.id.vehicleHeroCar)
        vehicleWidgetCar = findViewById(R.id.ivZone3Car)
        navigationStandbyCar = findViewById(R.id.navigationStandbyCar)
        vehicleArtworkRenderer = VehicleArtworkRenderer(this) { front, side, animate ->
            val duration = if (animate) when (settings.motionMode) {
                MotionMode.FULL -> 280L
                MotionMode.REDUCED -> 120L
                MotionMode.OFF -> 0L
            } else 0L
            vehicleHeroCar.setVehicleArtwork(front, duration)
            vehicleWidgetCar.setVehicleArtwork(front, duration)
            navigationStandbyCar.setVehicleArtwork(side, duration)
        }
        carTelemetryOverlay = findViewById(R.id.carTelemetryOverlay)
        tvClimateTempLeft = findViewById(R.id.tvClimateTempLeft)
        tvClimateTempRight = findViewById(R.id.tvClimateTempRight)
        tvClimateModes = findViewById(R.id.tvClimateModes)
        tvClimateStatus = findViewById(R.id.tvClimateStatus)
        pbClimateFan = findViewById(R.id.pbClimateFan)
        topVisorStrip = findViewById(R.id.topVisorStrip)
        vTopAccentBar = findViewById(R.id.vTopAccentBar)

        previewZone1 = findViewById(R.id.previewZone1)
        previewZone2 = findViewById(R.id.previewZone2)
        previewZone3 = findViewById(R.id.previewZone3)
        tvPreviewZone1Title = findViewById(R.id.tvPreviewZone1Title)
        tvPreviewZone1Dims = findViewById(R.id.tvPreviewZone1Dims)
        tvPreviewZone2Title = findViewById(R.id.tvPreviewZone2Title)
        tvPreviewZone2Dims = findViewById(R.id.tvPreviewZone2Dims)
        tvPreviewZone3Title = findViewById(R.id.tvPreviewZone3Title)
        tvPreviewZone3Dims = findViewById(R.id.tvPreviewZone3Dims)
        seekZoneRatio = findViewById(R.id.seekZoneRatio)
        tvStudioValidation = findViewById(R.id.tvStudioValidation)
    }

    private fun setupInsets() {
        val root = findViewById<View>(R.id.rootLayout)
        topVisorStrip.visibility = View.GONE
        applyWorkspaceInsets(root)
        root.setOnApplyWindowInsetsListener { _, insets ->
            updateDisplayLayout(insets)
            insets
        }
    }

    private fun displayLayout(insets: WindowInsets, bounds: Rect): DisplayLayoutSnapshot {
        val sys = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val statusBarTop = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        return DisplayLayoutSnapshot(
            widthPx = bounds.width(),
            heightPx = bounds.height(),
            insetLeft = sys.left,
            insetTop = sys.top,
            insetRight = sys.right,
            insetBottom = sys.bottom,
            densityDpi = resources.configuration.densityDpi,
            topCommandBarHeightPx = maxOf(
                statusBarTop,
                resources.getDimensionPixelSize(R.dimen.top_command_bar_height)
            )
        )
    }

    private fun updateDisplayLayout(insets: WindowInsets) {
        val oldLayout = layoutSnapshot
        layoutSnapshot = displayLayout(insets, windowManager.currentWindowMetrics.bounds)
        applyWorkspaceInsets(findViewById(R.id.rootLayout))
        cockpitStore.dispatch(ShellEvent.LayoutSnapshotChanged(layoutSnapshot))
        overlayHost.updateLayout(layoutSnapshot)
        updateTopBarHeightLabel()
        updateSceneLayout(presentedProfile(liveProfile(settings.activeProfileId), cockpitStore.state.maximizedZoneId))
        if (cockpitStore.state.activePanel == ShellPanel.SCENE_EDITOR && oldLayout != layoutSnapshot) {
            refreshStudioPreview()
        }
        measuredSceneLayout = layoutSnapshot.widthPx > layoutSnapshot.heightPx
        if (cockpitStarted) {
            if (!initialSceneDispatched) scheduleForegroundRestore()
            else if (oldLayout != layoutSnapshot) reconcileSceneGeometry(cockpitStore.state)
        }
        syncZoneFrames()
        updateObservedMusicVisibility()
        updateDiagnosticsView()
    }

    private fun applyWorkspaceInsets(root: View) {
        root.setPadding(
            layoutSnapshot.insetLeft, layoutSnapshot.effectiveInsetTop,
            layoutSnapshot.insetRight, layoutSnapshot.insetBottom
        )
    }

    private fun setupCoreControllers() {
        mediaController = MediaSessionController(
            this,
            onStateChanged = { state -> renderMedia(state) },
            onUserPaused = { if (::musicAutostart.isInitialized) musicAutostart.onUserPaused() },
            onPlaybackStarted = { if (::musicAutostart.isInitialized) musicAutostart.onPlaybackStarted() },
            isPauseExempt = { cockpitStore.state.windowChangesSuspended }
        )
        warmMusicHost = WarmMusicDisplayHost(this)
        val autostartStore = MusicAutostartStore(this)
        musicAutostart = MusicAutostartController(
            settingsEnabled = { settings.musicAutostart },
            canAttempt = {
                useVirtualDisplay && cockpitStarted && !isDestroyed &&
                    !cockpitStore.state.accSleeping && !cockpitStore.state.windowChangesSuspended &&
                    !waitingForDisplayReturn
            },
            session = object : MusicSessionPort {
                override fun activePackage(): String? = mediaController.activePackage()
                override fun isPlayingPackage(packageName: String): Boolean = mediaController.isPlayingPackage(packageName)
                override fun isListenerGranted(): Boolean = mediaController.isListenerGranted()
                override fun isPackageInstalled(packageName: String): Boolean = runCatching {
                    packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
                }.isSuccess
                override fun play() { mediaController.play() }
                override fun requestBackgroundPlay() { mediaController.requestBackgroundPlay() }
            },
            warm = object : WarmMusicPort {
                override fun ensureLaunched(packageName: String): Boolean {
                    vdHost.zoneSurfaceSize("media")?.let { (width, height) ->
                        warmMusicHost.setTargetSize(width, height, settings.vdDpi)
                    }
                    val launched = warmMusicHost.ensureLaunched(packageName)
                    if (launched) {
                        snapBackHandler.postDelayed({
                            if (!isDestroyed && activeSceneZonesMayBeAwake()) {
                                vdHost.reconcileExpectedZonesAwake("post_warm_launch", true)
                            }
                        }, 3200L)
                    }
                    return launched
                }
                override fun release() { warmMusicHost.release() }
            },
            policy = MusicAutostartPolicy(autostartStore, clockMs = System::currentTimeMillis),
            scheduler = object : AutostartScheduler {
                private val handler = android.os.Handler(android.os.Looper.getMainLooper())
                override fun schedule(delayMs: Long, task: () -> Unit) { handler.postDelayed(task, delayMs) }
                override fun cancelAll() { handler.removeCallbacksAndMessages(null) }
            },
            bootCount = { autostartStore.currentBootCount() },
            log = { message -> android.util.Log.d("C207AutoStart", message) }
        )
        telemetryController = TelemetryController(
            context = this,
            speedSource = settings.speedSource,
            onVehicleStateChanged = { vs -> renderVehicleState(vs) }
        )
        telemetryController.updateWindowSmartLogic(settings.windowSmartLogic)
        boardJournalService = com.c207.drive.journal.BoardJournalService(this) { highFreq ->
            mcuLogObserver.highRateWheelEnabled = highFreq
        }
        telemetryController.boardJournalService = boardJournalService
        boardJournalService.start()
        boardJournalOverlay = com.c207.drive.journal.BoardJournalOverlay(
            context = this,
            service = boardJournalService,
            onRestoreBackup = { journalBackupPicker.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
            onClose = { syncOverlayViews() }
        )
        (vehicleCenterPanel.parent as? android.view.ViewGroup)?.addView(
            boardJournalOverlay.rootView,
            android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        eventBridge = EventCenterBridge(
            context = this,
            onAccPrepare = { settingsStore.save(settings) },
            onFactoryFrame = { bytes ->
                val climate = com.c207.drive.vehicle.FactoryClimate.decode(bytes)
                iEventServiceBridge.recordExternal(com.c207.drive.vehicle.RawEventRecord(
                    if (climate != null) "AIR" else "MCU", 0, 0, 0, IEventServiceBridge.formatHex(bytes), null, android.os.SystemClock.elapsedRealtime()))
                receiveVehicleReading(CanReading.Raw(bytes))
            },
            onCanUpdated = ::receiveVehicleReading,
            onAccSleepChanged = { sleeping ->
                if (accSleepStartGate.onOemAccSleepState(sleeping) && ::musicAutostart.isInitialized) {
                    musicAutostart.onAccSleepStarted()
                }
                cockpitStore.dispatch(ShellEvent.AccSleepChanged(sleeping))
            },
            onSystemCallChanged = { active ->
                cockpitStore.dispatch(ShellEvent.SystemCallChanged(active))
            },
            readBluetoothCallStatus = oemGate::bluetoothCallStatus,
            onComandDisplayHint = ::refreshComandDisplayOwnership,
            onCameraStarted = {
                telemetryController.onCamera360Changed(true)
                cockpitStore.dispatch(ShellEvent.OemCameraChanged(true))
            },
            onCameraClosed = {
                telemetryController.onCamera360Changed(false)
                cockpitStore.dispatch(ShellEvent.OemCameraChanged(false))
            },
            onKnobAction = ::handleFactoryKnob,
            onCanLogEvent = {
                if (cockpitStore.state.activePanel == ShellPanel.DIAGNOSTICS) renderDiagnosticEvents()
            },
            onMediaNext = { handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_NEXT, "eventcenter") },
            onMediaPrev = { handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "eventcenter") },
            onMediaPlayPause = { handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "eventcenter") },
            onMediaPlay = { handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PLAY, "eventcenter") },
            onMediaPause = { handleHardwareMedia(KeyEvent.KEYCODE_MEDIA_PAUSE, "eventcenter") }
        )
        iEventServiceBridge = IEventServiceBridge(
            context = this,
            onConnectionChanged = { connected ->
                runOnUiThread {
                    if (!connected) gearObservationGeneration++
                    if (connected) {
                        deviceWorker.execute {
                            iEventServiceBridge.refreshInfo()
                            if (isDestroyed) return@execute
                            runOnUiThread {
                                if (cockpitStore.state.activePanel == ShellPanel.DIAGNOSTICS) updateDiagnosticsView()
                            }
                        }
                    }
                    if (cockpitStore.state.activePanel == ShellPanel.DIAGNOSTICS) updateDiagnosticsView()
                }
            }
        )
    }

    /** OEM knob broadcasts drive only our own focused controls, never inject
     * global Android events or touch the factory phone/camera interfaces.
     */
    private fun handleFactoryKnob(action: KnobAction) {
        val main = cockpitStore.state.activePanel == ShellPanel.NONE
        if (main && (action == KnobAction.ROTATE_RIGHT || action == KnobAction.ROTATE_LEFT)) {
            handleHardwareMedia(if (action == KnobAction.ROTATE_RIGHT) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS, "knob-broadcast")
        } else if (main && !overlayHost.dockKeysActive && action != KnobAction.ENTER) {
            moveWorkspaceFocus(action, fromDock = false)
        } else rotateFocus(action)
    }

    /** Returns true when the action was consumed by our focus handling. */
    private fun rotateFocus(action: KnobAction): Boolean {
        val state = cockpitStore.state
        android.util.Log.d("C207Knob", "handle action=$action panel=${state.activePanel} started=$cockpitStarted" +
            " suspended=${state.windowChangesSuspended} waiting=$waitingForDisplayReturn" +
            " transition=${state.isSceneTransitionActive} night=$nightDriveVisible dockKeys=${overlayHost.dockKeysActive}")
        if (!cockpitStarted || state.windowChangesSuspended || waitingForDisplayReturn ||
            state.isSceneTransitionActive || nightDriveVisible) return false
        val panel = state.activePanel
        val dock = panel == ShellPanel.NONE
        if (dock && action == KnobAction.DOWN) {
            moveWorkspaceFocus(KnobAction.DOWN, fromDock = overlayHost.dockKeysActive)
            return true
        }
        val newlyClaimed = dock && !overlayHost.dockKeysActive
        if (newlyClaimed && !claimDockKeyboard(panelOpener ?: dockVehicle, fromTouch = true)) return false
        val root = panelView(panel) ?: dockFocusRoot
        touchKnobFocusTimer()
        val current = root.findFocus()?.takeIf { it !== root && it.isShown && it.isEnabled }
        if (current == null) {
            (if (dock) panelOpener ?: dockVehicle else panelDefaultFocus)?.requestFocusFromTouch()
            return true
        }
        // Tilt adjusts the focused duration slider; rotation remains available
        // for navigating to another control. Use the same SeekBar key path as Android.
        if (current is SeekBar && current.id == R.id.seekArtworkMotion &&
            (action == KnobAction.LEFT || action == KnobAction.RIGHT)
        ) {
            val key = if (action == KnobAction.LEFT) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            val now = android.os.SystemClock.uptimeMillis()
            current.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0))
            current.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0))
            return true
        }
        if (action == KnobAction.ENTER) {
            if (!newlyClaimed) {
                if (current.isClickable) current.performClick()
                else {
                    val now = android.os.SystemClock.uptimeMillis()
                    current.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
                    current.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
                }
            }
            return true
        }
        val direction = when (action) {
            KnobAction.LEFT -> View.FOCUS_LEFT
            KnobAction.RIGHT -> View.FOCUS_RIGHT
            KnobAction.UP -> View.FOCUS_UP
            KnobAction.DOWN -> View.FOCUS_DOWN
            KnobAction.ROTATE_LEFT -> View.FOCUS_BACKWARD
            KnobAction.ROTATE_RIGHT -> View.FOCUS_FORWARD
            KnobAction.ENTER -> return true
        }
        val next = FocusFinder.getInstance().findNextFocus(root, current, direction)
        if (next != null) {
            next.requestFocusFromTouch()
            touchKnobFocusTimer()
        } else if (action == KnobAction.ROTATE_RIGHT || action == KnobAction.ROTATE_LEFT) {
            // Rotary navigation wraps around, like the stock COMAND lists:
            // past the last control comes the first one again, and back.
            val candidates = ArrayList<View>()
            fun collect(v: View) {
                if (v.isFocusable && v.isShown && v.isEnabled) candidates.add(v)
                if (v is ViewGroup) for (i in 0 until v.childCount) collect(v.getChildAt(i))
            }
            collect(root)
            val wrapped = if (action == KnobAction.ROTATE_RIGHT) candidates.firstOrNull()
                else candidates.lastOrNull()
            wrapped?.requestFocusFromTouch()
            if (wrapped != null) touchKnobFocusTimer()
        }
        return true
    }

    /**
     * Factory knob input arrives as injected keys (scanCode 0, captured on the
     * real car): rotation clockwise is TAB, counter-clockwise is DPAD_UP;
     * tilting away/toward is MEDIA_NEXT/MEDIA_PREVIOUS, tilting left/right is
     * DPAD_LEFT/RIGHT. Owner logic: rotation skips tracks (clockwise next,
     * counter-clockwise previous) on the main screen, and scrolls focus
     * sequentially while a subsystem panel is open; tilts navigate like
     * ordinary arrows, so the tilt-away/toward media codes are remapped to
     * FOCUS_UP/FOCUS_DOWN here in the overlays. Real media buttons
     * (non-zero scanCode) keep the media path in the host wrappers.
     */
    private fun handleKnobRotateKey(event: KeyEvent): Boolean = routeKnobKey(event, fromOverlay = true)

    private fun routeKnobKey(event: KeyEvent, fromOverlay: Boolean): Boolean {
        if (event.scanCode != 0 || event.source != android.view.InputDevice.SOURCE_KEYBOARD) return false
        val state = cockpitStore.state
        if (!cockpitStarted || state.windowChangesSuspended || waitingForDisplayReturn || nightDriveVisible) return false
        val action = when (event.keyCode) {
            KeyEvent.KEYCODE_TAB -> KnobAction.ROTATE_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> KnobAction.ROTATE_LEFT
            KeyEvent.KEYCODE_MEDIA_NEXT -> KnobAction.UP
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> KnobAction.DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> KnobAction.LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> KnobAction.RIGHT
            else -> return false
        }
        // Consume both halves of the mapped press, including ACTION_UP.
        // Otherwise Android forwards the original media code to Yandex.
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0) return true
        if (state.isSceneTransitionActive) return true
        if (state.activePanel != ShellPanel.NONE) {
            rotateFocus(action)
        } else if (action == KnobAction.ROTATE_RIGHT || action == KnobAction.ROTATE_LEFT) {
            val key = if (action == KnobAction.ROTATE_RIGHT) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS
            handleHardwareMedia(key, "knob", event.scanCode, event.eventTime)
        } else if (fromOverlay && overlayHost.dockKeysActive && action != KnobAction.DOWN) {
            rotateFocus(action)
        } else {
            moveWorkspaceFocus(action, fromDock = fromOverlay && overlayHost.dockKeysActive)
        }
        return true
    }

    private fun workspaceFocusTargets(): List<View> = listOf(
        launchNavigatorButton, findViewById<View>(R.id.btnNavigationZoneActions),
        btnLike, findViewById<View>(R.id.btnPrev), btnPlayPause,
        findViewById<View>(R.id.btnNext), btnDislike, vehicleZoneCard
    ).filter { it.isShown && it.isEnabled && it.isClickable }

    private fun moveWorkspaceFocus(action: KnobAction, fromDock: Boolean) {
        val targets = workspaceFocusTargets()
        val current = if (fromDock) dockFocusRoot.findFocus() else window.decorView.findFocus()
        fun center(view: View): Pair<Float, Float> {
            val xy = IntArray(2)
            view.getLocationOnScreen(xy)
            return (xy[0] + view.width / 2f) to (xy[1] + view.height / 2f)
        }
        val anchor = current?.let(::center)
        val next = if (fromDock || current !in targets) {
            if (targets.isEmpty()) null else if (fromDock && anchor != null) {
                targets.minByOrNull { kotlin.math.abs(center(it).first - anchor.first) + center(it).second * .12f }
            } else btnPlayPause.takeIf { it in targets } ?: targets.first()
        } else if (anchor != null) {
            targets.filter { it !== current }.mapNotNull { target ->
                val (x, y) = center(target)
                val dx = x - anchor.first
                val dy = y - anchor.second
                val (along, across) = when (action) {
                    KnobAction.LEFT -> -dx to kotlin.math.abs(dy)
                    KnobAction.RIGHT -> dx to kotlin.math.abs(dy)
                    KnobAction.UP -> -dy to kotlin.math.abs(dx)
                    KnobAction.DOWN -> dy to kotlin.math.abs(dx)
                    else -> 0f to 0f
                }
                if (along <= 8f) null else target to (along + across * 3f)
            }.minByOrNull { it.second }?.first
        } else null
        if (next != null) {
            if (fromDock) returnKeyboardToWorkspace()
            next.isFocusableInTouchMode = true
            next.requestFocusFromTouch()
            touchKnobFocusTimer()
            android.util.Log.d("C207Knob", "workspace focus action=$action id=" + resources.getResourceEntryName(next.id))
        } else if (!fromDock && action == KnobAction.UP) {
            focusMainDisplayForShell()
            claimDockKeyboard(panelOpener ?: dockVehicle, fromTouch = true)
            touchKnobFocusTimer()
        }
    }

    private val clearKnobFocusRunnable = Runnable { clearKnobFocusVisuals() }

    private fun touchKnobFocusTimer() {
        window.decorView.removeCallbacks(clearKnobFocusRunnable)
        window.decorView.postDelayed(clearKnobFocusRunnable, 15_000L)
    }

    /** Clears the visual knob focus ring after touch or 15 s of inactivity.
     * Leaves `dockKeysActive` intact so rotary track skipping keeps working. */
    private fun clearKnobFocusVisuals() {
        window.decorView.removeCallbacks(clearKnobFocusRunnable)
        val wsFocus = window.decorView.findFocus()
        if (wsFocus != null && wsFocus !is EditText) wsFocus.clearFocus()
        val dFocus = dockFocusRoot.findFocus()
        if (dFocus != null && dFocus !is EditText) dockFocusRoot.requestFocusFromTouch()
        val pFocus = panelView(cockpitStore.state.activePanel)?.findFocus()
        if (pFocus != null && pFocus !is EditText) pFocus.clearFocus()
        for (target in workspaceFocusTargets()) {
            target.isFocusableInTouchMode = false
        }
    }

    private fun claimDockKeyboard(anchor: View, fromTouch: Boolean = false): Boolean {
        val state = cockpitStore.state
        val guards = "started=$cockpitStarted panel=${state.activePanel} suspended=${state.windowChangesSuspended}" +
            " transition=${state.isSceneTransitionActive} waiting=$waitingForDisplayReturn"
        if (!cockpitStarted || state.activePanel != ShellPanel.NONE || state.windowChangesSuspended ||
            state.isSceneTransitionActive || waitingForDisplayReturn || !overlayHost.setDockKeyFocus(true)
        ) {
            android.util.Log.d("C207Knob", "claimDock FAILED guards=$guards dockKeys=${overlayHost.dockKeysActive}")
            return false
        }
        val focused = if (fromTouch) {
            dockFocusRoot.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            val ok = dockFocusRoot.requestFocusFromTouch()
            dockFocusRoot.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            ok
        } else {
            anchor.requestFocus()
        }
        android.util.Log.d("C207Knob", "claimDock focused=$focused dockKeys=${overlayHost.dockKeysActive}")
        if (!focused) overlayHost.setDockKeyFocus(false)
        return focused
    }

    /** Bring our own (main-display) task to the front so the main display
     * becomes the focused display for key input, ahead of VD zone tasks. */
    private fun focusMainDisplayForShell() {
        val ok = runCatching {
            (getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
                .appTasks.firstOrNull()?.moveToFront()
            true
        }.getOrDefault(false)
        android.util.Log.d("C207Knob", "focusMainDisplay moveToFront=$ok")
    }

    private fun returnKeyboardToWorkspace() {
        if (!overlayHost.setDockKeyFocus(false)) return
        val state = cockpitStore.state
        if (!cockpitStarted || state.activePanel != ShellPanel.NONE || state.windowChangesSuspended ||
            state.isSceneTransitionActive || waitingForDisplayReturn
        ) return
        if (!useVirtualDisplay) freeformTasks.bringZonesToFront(this, zonesToRefocus(state), state.activeZoneId)
    }

    private fun handlePanelBackKey(): Boolean {
        handlingPanelBackKey = true
        try {
            return handleCockpitBack()
        } finally {
            handlingPanelBackKey = false
        }
    }

    private fun handleCockpitBack(): Boolean {
        val state = cockpitStore.state
        if (state.windowChangesSuspended || waitingForDisplayReturn) return false
        if (::boardJournalOverlay.isInitialized && boardJournalOverlay.isVisible()) {
            boardJournalOverlay.hide()
            syncOverlayViews()
            return true
        }
        if (nightDriveVisible) {
            hideTransientFullscreenOverlays(animate = true)
            return true
        }
        val zoneCatalog = state.activePanel == ShellPanel.APPLICATIONS && state.zoneActionsTargetId != null
        // Search is a collapsible layer: the first Back closes it, the second
        // leaves the full catalog, matching one-level navigation.
        if (state.activePanel == ShellPanel.APPLICATIONS && catalogSearchOpen) {
            closeCatalogSearch()
            return true
        }
        if (state.activePanel == ShellPanel.APPLICATIONS &&
            (searchQuery.isNotEmpty() || (catalogExpanded && !zoneCatalog))
        ) {
            catalogExpanded = zoneCatalog
            catalogTab = settings.fullCatalogTab.name
            hideCatalogKeyboard()
            etStartSearch.setText("")
            refreshAppCatalog()
            return true
        }
        if (cockpitStore.onBackPressed()) return true
        val maximized = cockpitStore.state.maximizedZoneId ?: return false
        commandRouter.dispatch(CockpitCommand.RestoreZone(maximized))
        return true
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!handleCockpitBack()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    private fun openPanelFromDock(anchor: View, command: CockpitCommand) {
        if (cockpitStore.state.windowChangesSuspended || waitingForDisplayReturn) return
        panelOpener = anchor
        cockpitStore.dispatch(ShellEvent.LastFocusRecorded(resources.getResourceEntryName(anchor.id)))
        commandRouter.dispatch(command)
    }

    private fun openNestedPanel(opener: View, command: CockpitCommand) {
        panelFocusHistory[cockpitStore.state.activePanel] = opener
        commandRouter.dispatch(command)
    }

    private fun setupDockListeners() {
        dockApps.setOnClickListener {
            openPanelFromDock(dockApps, CockpitCommand.OpenApplications)
        }
        dockScene.setOnClickListener {
            openPanelFromDock(dockScene, CockpitCommand.OpenScenePicker)
        }
        dockVehicle.setOnClickListener {
            openPanelFromDock(dockVehicle, CockpitCommand.OpenVehicleCenter)
        }
        dockQuickControls.setOnClickListener {
            openPanelFromDock(dockQuickControls, CockpitCommand.OpenQuickControls)
        }

        findViewById<View>(R.id.dockMediaInfo).setOnClickListener {
            overlayHost.setDockKeyFocus(false)
            commandRouter.dispatch(CockpitCommand.ReturnToMusic)
        }
        findViewById<ImageButton>(R.id.btnDockPrev).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.MediaPrev)
        }
        btnDockPlayPause.setOnClickListener {
            commandRouter.dispatch(CockpitCommand.MediaPlayPause)
        }
        findViewById<ImageButton>(R.id.btnDockNext).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.MediaNext)
        }
        dockStatusCapsule.setOnClickListener {
            when (cockpitStore.currentContextSlot().kind) {
                ContextSlotKind.VERIFIED_VEHICLE_ALERT -> commandRouter.dispatch(CockpitCommand.OpenVehicleCenter)
                ContextSlotKind.SCENE_RECOVERY -> openPanelFromDock(dockScene, CockpitCommand.OpenScenePicker)
                else -> Unit
            }
        }

        findViewById<View>(R.id.dockBack).setOnLongClickListener {
            // Long-press on the ON-SCREEN back button opens the system recents
            // (task manager); physical Back long-press keeps the app catalog.
            expandSystemRecents()
            true
        }
        findViewById<View>(R.id.dockBack).setOnClickListener { view ->
            overlayHost.setDockKeyFocus(false)
            motion.pulseAnchorTap(view, cockpitStore.state.motionMode)
            if (nightDriveVisible) {
                hideTransientFullscreenOverlays(animate = true)
            } else if (!cockpitResumed) {
                // System Recents (or another fullscreen activity) is covering
                // the launcher; HOME brings E Coupé back cleanly because
                // CATEGORY_HOME launchers are excluded from Recents.
                startActivity(
                    Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                )
            } else if (!cockpitStore.onBackPressed()) {
                sendBackToActiveZone()
            }
        }
        var shadeTriggered = false
        var clockShadeTriggered = false
        val shadeSwipeDetector = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                shadeTriggered = false
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                val totalY = if (e1 != null) e2.y - e1.y else 0f
                val totalX = if (e1 != null) e2.x - e1.x else 0f
                if (!shadeTriggered && totalY > 30f && abs(totalY) > abs(totalX) * 1.15f) {
                    shadeTriggered = true
                    expandSystemShade()
                    return true
                }
                return false
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val totalY = if (e1 != null) e2.y - e1.y else 0f
                val totalX = if (e1 != null) e2.x - e1.x else 0f
                if (!shadeTriggered && totalY > 24f && abs(totalY) > abs(totalX) * 1.15f) {
                    shadeTriggered = true
                    expandSystemShade()
                    return true
                }
                return false
            }
        })
        val clockTapDetector = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                clockShadeTriggered = false
                return true
            }
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (clockShadeTriggered) return false
                settings = settings.copy(clockShowsSpeed = !settings.clockShowsSpeed)
                settingsStore.save(settings)
                updateTopClockAndConn()
                return true
            }
            override fun onScroll(e1: MotionEvent?, e2: MotionEvent, dx: Float, dy: Float): Boolean {
                val totalY = if (e1 != null) e2.y - e1.y else 0f
                val totalX = if (e1 != null) e2.x - e1.x else 0f
                if (!clockShadeTriggered && totalY > 30f && abs(totalY) > abs(totalX) * 1.15f) {
                    clockShadeTriggered = true
                    expandSystemShade()
                    return true
                }
                return false
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val totalY = if (e1 != null) e2.y - e1.y else 0f
                val totalX = if (e1 != null) e2.x - e1.x else 0f
                if (!clockShadeTriggered && totalY > 24f && abs(totalY) > abs(totalX) * 1.15f) {
                    clockShadeTriggered = true
                    expandSystemShade()
                    return true
                }
                return false
            }
        })
        val shadeTouch = View.OnTouchListener { _, ev -> shadeSwipeDetector.onTouchEvent(ev) }
        findViewById<View>(R.id.shellDock).setOnTouchListener(shadeTouch)
        dockIdleClockBar.setOnTouchListener { _, ev -> clockTapDetector.onTouchEvent(ev) }
        findViewById<Button>(R.id.btnDemoArtworkMotion)?.apply {
            val debuggable = (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
            visibility = if (debuggable) View.VISIBLE else View.GONE
            setOnClickListener { runArtworkMotionDemo() }
        }
        findViewById<View>(R.id.btnOpenVdLab)?.setOnClickListener {
            cockpitStore.dispatch(ShellEvent.ClosePanels)
            runCatching {
                startActivity(Intent(this, com.c207.drive.vdlab.VirtualDisplayLabActivity::class.java))
            }
        }
        findViewById<Button>(R.id.btnToggleEvtCallbacks)?.apply {
            val refresh = {
                text = if (iEventServiceBridge.monitoringEnabled) "SysVar: наблюдение" else "Наблюдать SysVar"
            }
            refresh()
            setOnClickListener {
                iEventServiceBridge.setMonitoringEnabled(!iEventServiceBridge.monitoringEnabled)
                refresh()
                Toast.makeText(
                    this@MainActivity,
                    if (iEventServiceBridge.monitoringEnabled) "Пассивное наблюдение включено" else "Наблюдение выключено",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        findViewById<View>(R.id.btnSaveDiagLog)?.setOnClickListener { exportDiagnostics(shareAfter = false) }
        findViewById<View>(R.id.btnShareDiagLog)?.setOnClickListener { exportDiagnostics(shareAfter = true) }
        btnToggleWifiAdb.setOnClickListener {
            btnToggleWifiAdb.isEnabled = false
            Thread {
                val res = if (WifiAdbController.isTcpEnabled()) WifiAdbController.disableTcp() else WifiAdbController.enableTcp5555()
                runOnUiThread {
                    btnToggleWifiAdb.isEnabled = true
                    val msg = res.getOrElse { "Ошибка ADB: ${it.message}" }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    updateWifiAdbLabel()
                    updateDiagnosticsView()
                }
            }.start()
        }
        btnToggleDebugRecord.setOnClickListener {
            if (debugRecorder?.isRunning() == true) stopDebugRecorder() else startDebugRecorder()
            updateDebugButtons()
            updateDiagnosticsView()
        }
        findViewById<View>(R.id.btnOpenWireGuard)?.setOnClickListener {
            val launch = packageManager.getLaunchIntentForPackage("com.wireguard.android")
            if (launch != null) {
                cockpitStore.dispatch(ShellEvent.ClosePanels)
                runCatching { startActivity(launch) }
            } else {
                Toast.makeText(this, "WireGuard не установлен (com.wireguard.android)", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<View>(R.id.dockComand).setOnClickListener {
            overlayHost.setDockKeyFocus(false)
            commandRouter.dispatch(CockpitCommand.OpenOemComand)
        }
        dockSystemShade.setOnClickListener {
            overlayHost.setDockKeyFocus(false)
            motion.pulseAnchorTap(dockSystemShade, cockpitStore.state.motionMode)
            expandSystemShade()
        }
    }

    private fun setupWorkspaceListeners() {
        launchNavigatorButton.setOnClickListener {
            val packageName = navigatorForStandby ?: return@setOnClickListener
            commandRouter.dispatch(CockpitCommand.OpenApp(packageName, Destination.Zone("nav")))
        }
        findViewById<Button>(R.id.btnNavigationZoneActions).setOnClickListener {
            openPanelFromDock(dockScene, CockpitCommand.OpenZoneActions("nav"))
        }

        musicArtwork.setOnClickListener {
            val profile = settings.profile(cockpitStore.state.appliedSceneId)
            val destination = if (profile.supportsMediaApp) {
                Destination.Zone("media")
            } else {
                Destination.Fullscreen
            }
            val state = cockpitStore.state
            if (!state.isSceneTransitionActive && destination == Destination.Zone("media")) {
                openingMusicFrameGeneration = state.transactionGeneration + 1
            }
            val result = commandRouter.dispatch(CockpitCommand.OpenApp("ru.yandex.music", destination, temporary = true))
            if (!state.isSceneTransitionActive && result.progress != CommandProgress.EXECUTING) {
                openingMusicFrameGeneration = null
            }
        }
        vehicleZoneCard.setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenVehicleCenter)
        }
        findViewById<ImageButton>(R.id.btnPrev).setOnClickListener { commandRouter.dispatch(CockpitCommand.MediaPrev) }
        btnPlayPause.setOnClickListener {
            updateObservedMusicVisibility(immediate = true)
            commandRouter.dispatch(CockpitCommand.MediaPlayPause)
        }
        findViewById<ImageButton>(R.id.btnNext).setOnClickListener { commandRouter.dispatch(CockpitCommand.MediaNext) }
        btnLike.setOnClickListener { mediaController.sendLike() }
        btnDislike.setOnClickListener { mediaController.sendDislike() }

        // Native widget buttons must show the exact keyboard target even when
        // the theme replaces their original selector backgrounds.
        for (control in listOf(btnLike, findViewById<View>(R.id.btnPrev), btnPlayPause, findViewById<View>(R.id.btnNext), btnDislike)) {
            control.isFocusable = true
            control.isFocusableInTouchMode = false
            control.foreground = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused, android.R.attr.state_window_focused),
                    android.graphics.drawable.GradientDrawable().apply {
                        setColor(android.graphics.Color.TRANSPARENT)
                        cornerRadius = 24f
                        setStroke(3, 0xFFD8B47A.toInt())
                    })
                addState(intArrayOf(), android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            }
        }
        seekTrack.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) mediaController.seekToPermille(p)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val swipeDistance = 48f * resources.displayMetrics.density
        var downX = 0f
        var downY = 0f
        var moved = false
        var multiplePointers = false
        var lastTapAt = -1L
        var tapX = 0f
        var tapY = 0f
        val doubleTapSlop = ViewConfiguration.get(this).scaledDoubleTapSlop
        musicArtworkGestures = View.OnTouchListener { view, event ->
            val dx = event.x - downX
            val dy = event.y - downY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    clearKnobFocusVisuals()
                    downX = event.x
                    downY = event.y
                    moved = false
                    multiplePointers = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> { multiplePointers = true; lastTapAt = -1L }
                MotionEvent.ACTION_CANCEL -> lastTapAt = -1L
                MotionEvent.ACTION_MOVE -> moved = moved || abs(dx) > touchSlop || abs(dy) > touchSlop
                MotionEvent.ACTION_UP -> if (!multiplePointers) {
                    if (abs(dx) >= swipeDistance && abs(dx) >= abs(dy) * 1.4f) {
                        lastTapAt = -1L
                        commandRouter.dispatch(if (dx < 0f) CockpitCommand.MediaNext else CockpitCommand.MediaPrev)
                    } else if (!moved && abs(dx) <= touchSlop && abs(dy) <= touchSlop) {
                        val now = event.eventTime
                        if (now - event.downTime <= ViewConfiguration.getLongPressTimeout()) {
                            if (lastTapAt >= 0 && now - lastTapAt <= ViewConfiguration.getDoubleTapTimeout() &&
                                abs(event.x - tapX) <= doubleTapSlop && abs(event.y - tapY) <= doubleTapSlop) {
                                lastTapAt = -1L
                                view.performClick()
                            } else {
                                lastTapAt = now
                                tapX = event.x
                                tapY = event.y
                            }
                        } else lastTapAt = -1L
                    }
                }
            }
            true
        }
        musicArtwork.setOnTouchListener(musicArtworkGestures)

        // Outside tap on dimmed scrim closes active panel
        overlayScrim.setOnClickListener { commandRouter.dispatch(CockpitCommand.ClosePanels) }
    }

    private fun setupStartMenuListeners() {
        val closeCatalog = View.OnClickListener {
            hideCatalogKeyboard()
            if (catalogSearchOpen) closeCatalogSearch()
            handleCockpitBack()
        }
        btnCatalogFloatingClose.setOnClickListener(closeCatalog)
        startMenuPanel.findViewById<Button>(R.id.btnAllApps).setOnClickListener {
            catalogExpanded = true
            catalogTab = settings.fullCatalogTab.name
            refreshAppCatalog()
        }
        btnCatalogSearchToggle.setOnClickListener {
            if (catalogSearchOpen) {
                closeCatalogSearch()
            } else {
                catalogSearchOpen = true
                refreshAppCatalog()
                etStartSearch.requestFocus()
                getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                    ?.showSoftInput(etStartSearch, 0)
            }
        }
        etStartSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                refreshAppCatalog()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        etStartSearch.setOnEditorActionListener { _, action, _ ->
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            hideCatalogKeyboard()
            catalogGrid.requestFocus()
            true
        }
    }

    private fun closeCatalogSearch() {
        catalogSearchOpen = false
        searchQuery = ""
        etStartSearch.setText("")
        hideCatalogKeyboard()
        refreshAppCatalog()
    }

    private fun hideCatalogKeyboard() {
        getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(etStartSearch.windowToken, 0)
        etStartSearch.clearFocus()
    }

    private fun setupVehicleCenterListeners() {
        findViewById<ImageButton>(R.id.btnCloseVehicleCenter).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        findViewById<View>(R.id.btnOpenBoardJournal)?.setOnClickListener {
            if (::boardJournalOverlay.isInitialized) {
                boardJournalOverlay.show()
                setPanelEntryFocus(cockpitStore.state, boardJournalOverlay.rootView as? ViewGroup)
            }
        }
        nightDriveOverlay.setOnClickListener {
            hideTransientFullscreenOverlays(animate = true)
        }
    }

    private val sceneZoneButtons = mapOf(
        "nav" to R.id.btnSceneNavActions,
        "media" to R.id.btnSceneMediaActions,
        "vehicle" to R.id.btnSceneVehicleActions
    )

    private fun setupScenePickerListeners() {
        findViewById<ImageButton>(R.id.btnCloseScenePicker).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        btnPanelFloatingClose.setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        for ((sceneId, button) in scenePickerButtons) {
            button.setBackgroundResource(R.drawable.bg_capsule_action)
            button.compoundDrawablePadding = 16
            button.setOnClickListener { commandRouter.dispatch(CockpitCommand.SwitchScene(sceneId)) }
        }
        findViewById<Button>(R.id.btnSceneRetry).setOnClickListener {
            cockpitStore.state.sceneRetry?.let(commandRouter::dispatch)
        }
        findViewById<Button>(R.id.btnSceneRestore).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.SwitchScene(cockpitStore.state.appliedSceneId))
        }
        for ((zoneId, buttonId) in sceneZoneButtons) {
            scenePickerPanel.findViewById<Button>(buttonId).setOnClickListener {
                openNestedPanel(it, CockpitCommand.OpenZoneActions(zoneId))
            }
        }
        zoneActionsPanel.findViewById<View>(R.id.btnCloseZoneActions).setOnClickListener { cockpitStore.onBackPressed() }
        zoneActionsPanel.findViewById<View>(R.id.btnZonePresentation).setOnClickListener {
            val state = cockpitStore.state
            val zone = state.zoneActionsTargetId ?: return@setOnClickListener
            val command = if (state.maximizedZoneId == zone) CockpitCommand.RestoreZone(zone)
                else CockpitCommand.MaximizeZone(zone)
            commandRouter.dispatch(command)
        }
        zoneActionsPanel.findViewById<View>(R.id.btnZoneChooseApp).setOnClickListener {
            val command = if (cockpitStore.state.zoneActionsTargetId == "vehicle") {
                CockpitCommand.OpenVehicleCenter
            } else {
                CockpitCommand.ChooseZoneApp
            }
            openNestedPanel(it, command)
        }
        btnRestartZoneApp.setOnClickListener {
            val zone = cockpitStore.state.zoneActionsTargetId ?: return@setOnClickListener
            val ok = if (useVirtualDisplay) vdHost.restartZoneApp(zone) else false
            Toast.makeText(this, if (ok) "Перезапуск зоны $zone..." else "Нечего перезапускать", Toast.LENGTH_SHORT).show()
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        findViewById<Button>(R.id.btnOpenSceneEditorFromPicker).setOnClickListener {
            openNestedPanel(it, CockpitCommand.OpenSceneEditor)
        }
    }

    private fun renderScenePicker(appliedSceneId: String) {
        for ((sceneId, button) in scenePickerButtons) {
            val profile = settings.profile(sceneId)
            if (sceneId == BuiltInProfiles.ID_CUSTOM) {
                val saved = sceneId in settings.sceneContents || sceneId == appliedSceneId ||
                    sceneId == settings.lastSplitSceneId
                button.visibility = if (saved) View.VISIBLE else View.GONE
                button.text = profile.title
            }
            val selected = sceneId == appliedSceneId
            button.isSelected = selected
            val color = if (selected) R.color.accent_amber else R.color.text_secondary
            val diagram = SceneLayoutDrawable(profile.zones.map { it.fractionPercent }, getColor(color))
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(diagram, null, null, null)
        }
    }

    private fun renderSceneRecoveryActions(state: ShellStateV3) {
        val retry = state.sceneRetry
        scenePickerPanel.findViewById<View>(R.id.sceneRecoveryActions).visibility =
            if (retry == null) View.GONE else View.VISIBLE
        scenePickerPanel.findViewById<View>(R.id.btnSceneRetry).visibility =
            if (retry != CockpitCommand.SwitchScene(state.appliedSceneId)) View.VISIBLE else View.GONE
    }

    private fun renderSceneZoneLinks() {
        // Zone shortcut chips were removed from the picker header: the scene
        // grid itself is the entry point, and zone actions remain reachable
        // from the zone frames. Keep every chip hidden regardless of profile.
        for ((_, buttonId) in sceneZoneButtons) {
            scenePickerPanel.findViewById<View>(buttonId).visibility = View.GONE
        }
    }

    private fun renderZoneActions(state: ShellStateV3) {
        val configured = settings.profile(state.appliedSceneId)
        val profile = presentedProfile(configured, state.maximizedZoneId)
        val zone = profile.zones.firstOrNull { it.id == state.zoneActionsTargetId } ?: return
        val rect = layoutSnapshot.zoneRects(profile).first { it.zoneId == zone.id }
        val description = when (val content = zone.content) {
            is ContentSpec.AndroidApp -> studioAppName(content.packageName)
            is ContentSpec.MiniMedia -> getString(R.string.scene_mini_media)
            else -> getString(R.string.scene_vehicle_widget)
        }
        val zoneLabel = scenePickerPanel.findViewById<Button>(sceneZoneButtons.getValue(zone.id)).text
        zoneActionsPanel.findViewById<TextView>(R.id.tvZoneActionTitle).text =
            getString(R.string.zone_action_title, zoneLabel)
        val size = getString(R.string.scene_preview_dimensions, zone.fractionPercent, rect.widthPx, rect.heightPx)
        zoneActionsPanel.findViewById<TextView>(R.id.tvZoneActionDetails).text =
            getString(R.string.zone_action_details, description, size)
        zoneActionsPanel.findViewById<Button>(R.id.btnZonePresentation).apply {
            visibility = if (configured.zones.size > 1) View.VISIBLE else View.GONE
            setText(if (state.maximizedZoneId == zone.id) R.string.zone_action_restore else R.string.zone_action_maximize)
        }
        zoneActionsPanel.findViewById<Button>(R.id.btnZoneChooseApp).apply {
            visibility = if (zone.id != "media" || configured.supportsMediaApp) View.VISIBLE else View.GONE
            setText(if (zone.id == "vehicle") R.string.scene_vehicle_widget else R.string.zone_action_choose_app)
        }
        btnRestartZoneApp.visibility = if (useVirtualDisplay && vdHost.activePackageForZone(zone.id) != null) View.VISIBLE else View.GONE
        val swapTargets = profile.zones.filter { it.id != zone.id }
        for ((index, id) in listOf(R.id.btnZoneSwapFirst, R.id.btnZoneSwapSecond).withIndex()) {
            val button = zoneActionsPanel.findViewById<Button>(id)
            val other = swapTargets.getOrNull(index)
            button.visibility = if (other == null) View.GONE else View.VISIBLE
            if (other == null) continue
            val label = scenePickerPanel.findViewById<Button>(sceneZoneButtons.getValue(other.id)).text
            button.text = getString(R.string.zone_action_swap, label)
            button.setOnClickListener {
                commandRouter.dispatch(CockpitCommand.SwapZones(zone.id, other.id))
            }
        }
    }

    /** Subtype 16 proves a recent factory 0x10 status packet. Only then may the
     * cached read-only gear getter supply an initial or unchanged position.
     * A later gear broadcast or ACC transition always wins over an in-flight read.
     */
    private fun receiveVehicleReading(reading: CanReading) {
        if (cockpitStore.state.accSleeping) return
        if (reading is CanReading.Gear ||
            (reading is CanReading.Controls && reading.gear != null) ||
            (reading is CanReading.Raw && com.c207.drive.vehicle.FactoryMcuFrame.controls(reading.bytes) != null)
        ) gearObservationGeneration++
        telemetryController.updateCanState(reading)
        if (reading !is CanReading.Controls || reading.gear != null || !iEventServiceBridge.isConnected()) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (gearSnapshotPending || now - lastGearSnapshotAt < 2000L) return
        lastGearSnapshotAt = now
        gearSnapshotPending = true
        val generation = gearObservationGeneration
        deviceWorker.execute {
            val value = iEventServiceBridge.readGearType()
            runOnUiThread {
                gearSnapshotPending = false
                if (!isDestroyed && !cockpitStore.state.accSleeping && iEventServiceBridge.isConnected() &&
                    generation == gearObservationGeneration && value != null && value in 0..3
                ) telemetryController.updateCanState(CanReading.Gear(value))
            }
        }
    }

    private fun setupQuickControlsListeners() {
        val wifiButton = findViewById<Button>(R.id.btnPreferredWifi)
        preferredWifi = com.c207.drive.system.PreferredWifiController(this) { status ->
            preferredWifiStatus = status
            wifiButton.text = "Wi-Fi · iPhone 16 pro — $status"
        }
        wifiButton.setOnClickListener {
            if (preferredWifiStatus == "Подключено" || preferredWifiStatus == "Без интернета" || preferredWifiStatus == "Открыть Wi-Fi" || preferredWifiStatus == "Wi-Fi выключен") {
                runCatching { startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) }
            } else preferredWifi.connect()
        }
        findViewById<ImageButton>(R.id.btnCloseQuickControls).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        wifiButton.setOnLongClickListener {
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)) }
            true
        }
        findViewById<Button>(R.id.btnNormalDisplay).isSelected = true
        findViewById<Button>(R.id.btnNormalDisplay).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        findViewById<Button>(R.id.btnQuickScreenOff).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ScreenOff)
        }
        findViewById<Button>(R.id.btnQuickHeadUnitSettings).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenApp("com.szchoiceway.settings", Destination.Fullscreen))
        }
        findViewById<Button>(R.id.btnNightDrive).setOnClickListener {
            showNightDrive()
        }
        var brightnessKnown = false
        var lastApplied = 0
        var brightnessTracking = false
        var activeLight: Int? = null
        fun brightnessLabel(value: Int): String = when (activeLight) {
            0 -> "Авто · день · $value%"
            1 -> "Авто · ночь · $value%"
            else -> "$value%"
        }
        tvQuickBrightnessVal.text = "—"
        seekQuickBrightness.isEnabled = false
        seekQuickBrightness.max = 100
        refreshQuickBrightness = {
        deviceWorker.execute {
            val day = SysVarProbe.readInt(this, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS")
            val night = SysVarProbe.readInt(this, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT")
            val light = SysVarProbe.readInt(this, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
            val sysRaw = runCatching {
                android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
            }.getOrNull()
            // Known light flag: show only that profile's stored value. Never present
            // the current system level as the (missing) day/night profile — the
            // slider stays unknown/disabled until the profile value itself is read.
            // Unknown flag: generic system level is display-only, label stays neutral.
            val initial = when {
                light == 1 -> night?.takeIf { it in 0..100 }
                light == 0 -> day?.takeIf { it in 0..100 }
                sysRaw != null && sysRaw in 0..255 -> ((sysRaw * 100f) / 255f).toInt().coerceIn(5, 100)
                else -> null
            }
            runOnUiThread {
                if (!isDestroyed && initial != null && !brightnessTracking) {
                    activeLight = light
                    val clamped = initial.coerceIn(5, 100)
                    lastApplied = clamped
                    brightnessKnown = true
                    seekQuickBrightness.progress = clamped
                    tvQuickBrightnessVal.text = brightnessLabel(clamped)
                    seekQuickBrightness.isEnabled = true
                }
            }
        }
        }
        refreshQuickBrightness?.invoke()
        seekQuickBrightness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            val commit = Runnable {
                val value = seekQuickBrightness.progress.coerceIn(5, 100)
                if (!brightnessKnown || value == lastApplied) return@Runnable
                deviceWorker.execute {
                    val sysValue = ((value * 255f) / 100f).toInt().coerceIn(10, 255)
                    val sysOk = runCatching {
                        android.provider.Settings.System.putInt(
                            contentResolver,
                            android.provider.Settings.System.SCREEN_BRIGHTNESS,
                            sysValue
                        )
                    }.getOrDefault(false)
                    runCatching {
                        sendBroadcast(
                            Intent("ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM")
                                .putExtra("ZXW_ACTION_CHANGE_BRIGHTNESS_EXTRA", value)
                        )
                    }
                    val light = SysVarProbe.readInt(this@MainActivity, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
                    val curDay = SysVarProbe.readInt(this@MainActivity, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS")
                    val curNight = SysVarProbe.readInt(this@MainActivity, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT")
                    val nextDay = if (light == 0) value else curDay
                    val nextNight = if (light == 1) value else curNight
                    val key = when (light) { 0 -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"; 1 -> "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT"; else -> null }
                    val sysVarOk = key?.let { iEventServiceBridge.putSettingInt(it, value) } == true
                    if (sysVarOk) iEventServiceBridge.commitSetting()
                    val mcuOk = light != null && nextDay != null && nextNight != null && iEventServiceBridge.setBacklight(nextDay, nextNight)
                    val ok = sysOk || sysVarOk || mcuOk
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        if (ok) lastApplied = value
                        else if (seekQuickBrightness.progress == value) {
                            seekQuickBrightness.progress = lastApplied
                            Toast.makeText(this@MainActivity, "ГУ не приняло яркость", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val clamped = progress.coerceIn(5, 100)
                if (fromUser && clamped != progress && sb != null) sb.progress = clamped
                tvQuickBrightnessVal.text = brightnessLabel(clamped)
                if (fromUser) {
                    snapBackHandler.removeCallbacks(commit)
                    snapBackHandler.postDelayed(commit, 120L)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { brightnessTracking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                brightnessTracking = false
                snapBackHandler.removeCallbacks(commit)
                commit.run()
            }
        })
        findViewById<Button>(R.id.btnOpenAllSettings).setOnClickListener {
            updateDiagnosticsView()
            openNestedPanel(it, CockpitCommand.OpenSettings)
        }
    }

    private fun setupSettingsV3Listeners() {
        val autoWifi = findViewById<Switch>(R.id.switchPreferredWifiAuto)
        autoWifi.isChecked = settings.preferredWifiAutoConnect
        autoWifi.setOnCheckedChangeListener { _, enabled ->
            settings = settings.copy(preferredWifiAutoConnect = enabled)
            settingsStore.save(settings)
            if (enabled) preferredWifi.start() else preferredWifi.stop()
        }
        val windowSmart = findViewById<Switch>(R.id.switchWindowSmartLogic)
        windowSmart.isChecked = settings.windowSmartLogic
        windowSmart.setOnCheckedChangeListener { _, enabled ->
            settings = settings.copy(windowSmartLogic = enabled)
            settingsStore.save(settings)
            telemetryController.updateWindowSmartLogic(enabled)
        }
        findViewById<ImageButton>(R.id.btnCloseSettingsV3).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        btnToggleStartup.setOnClickListener {
            val next = if (settings.startupMode == StartupMode.DASHBOARD) StartupMode.DRIVING_7030 else StartupMode.DASHBOARD
            settings = settings.copy(startupMode = next)
            settingsStore.save(settings)
            applyThemeAndLabels()
        }
        btnToggleSpeedSource.setOnClickListener {
            val values = SpeedSource.values()
            val next = values[(values.indexOf(settings.speedSource) + 1) % values.size]
            settings = settings.copy(speedSource = next)
            settingsStore.save(settings)
            telemetryController.updateSpeedSource(next)
            applyThemeAndLabels()
        }
        btnToggleWheelArtwork.setOnClickListener {
            settings = settings.copy(showSteeringArtwork = !settings.showSteeringArtwork)
            settingsStore.save(settings)
            applyThemeAndLabels()
        }
        btnSteeringThreshold.setOnClickListener {
            val next = SteeringThresholdSteps.next(settings.steeringThresholdDeg)
            settings = settings.copy(steeringThresholdDeg = next)
            settingsStore.save(settings)
            applyThemeAndLabels()
        }
        btnBlinkerSpeed.setOnClickListener {
            val steps = listOf(500, 333, 250, 200, 700)
            val cur = steps.indexOf(settings.blinkerHalfPeriodMs)
            val next = steps[(cur + 1) % steps.size]
            settings = settings.copy(blinkerHalfPeriodMs = next)
            settingsStore.save(settings)
            applyThemeAndLabels()
        }
        settingsV3Panel.findViewById<Button>(R.id.btnChooseHomeApp).setOnClickListener {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS))
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(this, R.string.settings_home_app_unavailable, Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<Button>(R.id.btnQuickAndroidSettings).setOnClickListener {
            oemGate.openZxwSettings()
        }
        findViewById<Button>(R.id.btnOpenSceneEditorFromSettings).setOnClickListener {
            openNestedPanel(it, CockpitCommand.OpenSceneEditor)
        }
        findViewById<Button>(R.id.btnQuickCanLab).setOnClickListener {
            openNestedPanel(it, CockpitCommand.OpenDiagnostics)
        }
        btnToggleWindowHost.setOnClickListener {
            val next = if (useVirtualDisplay) WindowHostMode.FREEFORM else WindowHostMode.VIRTUAL_DISPLAY
            if (useVirtualDisplay) vdHost.release() else freeformTasks.demoteOrphanedFreeformZones()
            settings = settings.copy(windowHostMode = next, activeZoneApps = emptySet())
            settingsStore.save(settings)
            recreate()
        }
        btnToggleVdDpi.setOnClickListener {
            val nextDpi = if (settings.vdDpi == 240) 300 else 240
            settings = settings.copy(vdDpi = nextDpi)
            settingsStore.save(settings)
            vdHost.setDensityDpi(nextDpi)
            applyThemeAndLabels()
        }
        btnToggleWifiAdbAuto.setOnClickListener {
            val next = !settings.wifiAdbAutoStart
            settings = settings.copy(wifiAdbAutoStart = next)
            settingsStore.save(settings)
            applyThemeAndLabels()
        }
        btnToggleDebugHttp.setOnClickListener {
            val next = !settings.debugHttpEnabled
            settings = settings.copy(debugHttpEnabled = next)
            settingsStore.save(settings)
            syncDebugTools()
            updateDiagnosticsView()
        }
        findViewById<Button>(R.id.btnSyncCarTime).setOnClickListener { button ->
            button.isEnabled = false
            Toast.makeText(this, "Проверка сетевого времени…", Toast.LENGTH_SHORT).show()
            deviceWorker.execute {
                val cm = getSystemService(android.net.ConnectivityManager::class.java)
                val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                val hasValidatedInternet = caps != null &&
                    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (!hasValidatedInternet) {
                    runOnUiThread {
                        if (!isDestroyed) {
                            button.isEnabled = true
                            Toast.makeText(this, "RTC не отправлено: нет подтверждённого доступа в интернет", Toast.LENGTH_LONG).show()
                        }
                    }
                    return@execute
                }
                val ntp = com.c207.drive.system.NetworkTimeProbe.queryNtp(timeoutMs = 1500)
                val timeResult = ntp.getOrElse { err ->
                    runOnUiThread {
                        if (!isDestroyed) {
                            button.isEnabled = true
                            Toast.makeText(this, "RTC не отправлено: ${err.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                    return@execute
                }
                val cal = java.util.Calendar.getInstance().apply { timeInMillis = timeResult.epochMillis }
                val year = cal.get(java.util.Calendar.YEAR)
                val ok = iEventServiceBridge.sendRtcTime(
                    year, cal.get(java.util.Calendar.MONTH) + 1, cal.get(java.util.Calendar.DAY_OF_MONTH),
                    cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE), cal.get(java.util.Calendar.SECOND)
                )
                runOnUiThread {
                    if (!isDestroyed) {
                        button.isEnabled = true
                        Toast.makeText(
                            this,
                            if (ok) "Команда отправлена в MCU (${timeResult.source})" else "IEventService недоступен (время проверено: ${timeResult.source})",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
        btnToggleAccRestore.setOnClickListener {
            settings = settings.copy(autoRestoreAfterAcc = !settings.autoRestoreAfterAcc)
            settingsStore.save(settings)
            applyThemeAndLabels()
        }
        findViewById<Button>(R.id.btnBackupSettings).setOnClickListener {
            val snapshot = settings
            deviceWorker.execute {
                val res = SettingsBackup.exportToFile(snapshot, SettingsBackup.backupFile())
                runOnUiThread {
                    if (!isDestroyed) Toast.makeText(
                        this,
                        res.fold({ "Бэкап: Download/${it.name}" }, { "Ошибка: ${it.message}" }),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        findViewById<Button>(R.id.btnRestoreSettings).setOnClickListener {
            val previous = settings
            deviceWorker.execute {
                val res = SettingsBackup.importFromFile(SettingsBackup.backupFile(), previous)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    res.onSuccess { loaded ->
                        applyImportedSettings(previous, loaded)
                    }.onFailure { err ->
                        Toast.makeText(this, "Импорт отклонён: ${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        findViewById<Button>(R.id.btnCheckLocalApk).setOnClickListener {
            updateFilePicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream"))
        }
        findViewById<ImageButton>(R.id.btnCloseDiagnostics).setOnClickListener { handleCockpitBack() }
    }

    private fun verifyAndInstallSelectedApk(uri: android.net.Uri) {
        val button = settingsV3Panel.findViewById<Button>(R.id.btnCheckLocalApk)
        button.isEnabled = false
        deviceWorker.execute {
            var source: java.io.File? = null
            val checked = runCatching {
                val file = java.io.File.createTempFile("update-", ".apk", cacheDir)
                source = file
                val input = contentResolver.openInputStream(uri) ?: error("Файл недоступен")
                input.use { stream ->
                    file.outputStream().use { out ->
                        val bytes = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val size = stream.read(bytes)
                            if (size < 0) break
                            total += size
                            require(total <= 256L * 1024 * 1024) { "APK слишком большой" }
                            out.write(bytes, 0, size)
                        }
                    }
                }
                SettingsBackup.verifyCandidateApk(this, file).getOrThrow()
            }
            source?.delete()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                button.isEnabled = true
                checked.onSuccess { info ->
                    val apkUri = androidx.core.content.FileProvider.getUriForFile(this, packageName + ".fileprovider", info.file)
                    val launch = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(apkUri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { startActivity(launch) }.onFailure {
                        Toast.makeText(this, "Системный установщик недоступен", Toast.LENGTH_LONG).show()
                    }
                }.onFailure { err ->
                    Toast.makeText(this, "APK отклонён: " + err.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun setupAppearanceControls() {
        val panel = settingsV3Panel
        val container = panel.findViewById<android.widget.FrameLayout>(R.id.appearancePreview)
        val preview = layoutInflater.inflate(R.layout.view_theme_preview, container, true)
        val previewEngine = CockpitThemeEngine(preview)
        val themeButton = panel.findViewById<Button>(R.id.btnPreviewTheme)
        val appearanceButton = panel.findViewById<Button>(R.id.btnPreviewAppearance)
        val motionButton = panel.findViewById<Button>(R.id.btnAppearanceMotion)
        val tabs = listOf(
            R.id.settingsTabAppearance to R.id.settingsPageAppearance,
            R.id.settingsTabMusic to R.id.settingsPageMusic,
            R.id.settingsTabStartup to R.id.settingsPageStartup,
            R.id.settingsTabCar to R.id.settingsPageCar,
            R.id.settingsTabSystem to R.id.settingsPageSystem,
            R.id.settingsTabService to R.id.settingsPageService
        ).map { (button, page) -> panel.findViewById<View>(button) to panel.findViewById<View>(page) }
        val background = panel.findViewById<Switch>(R.id.switchMusicArtworkBackground)
        val blur = panel.findViewById<Switch>(R.id.switchMusicArtworkBlur)
        val center = panel.findViewById<Switch>(R.id.switchMusicArtworkCenter)
        val texture = panel.findViewById<Switch>(R.id.switchMusicBackgroundTexture)
        val musicAutostartSwitch = panel.findViewById<Switch>(R.id.switchMusicAutostart)
        val previewBg = panel.findViewById<ImageView>(R.id.ivMusicPreviewBg)
        val previewTexture = panel.findViewById<View>(R.id.ivMusicPreviewTexture)
        val previewArt = panel.findViewById<ImageView>(R.id.ivMusicPreviewArt)
        val previewTrackTitle = panel.findViewById<TextView>(R.id.tvMusicPreviewTitle)
        val previewTrackSub = panel.findViewById<TextView>(R.id.tvMusicPreviewSub)
        val musicPage = panel.findViewById<View>(R.id.settingsPageMusic)
        fun updateMusicSettingsPreview() {
            val cover = renderedNativeMedia?.cover
            val showBg = settings.musicArtworkBackground && cover != null
            previewBg.visibility = if (showBg) View.VISIBLE else View.GONE
            if (showBg && cover != null) {
                val bgBitmap = if (settings.blurMusicArtwork) {
                    if (previewBlurredFor !== cover || previewBlurredBitmap == null) {
                        previewBlurredFor = cover
                        previewBlurredBitmap = blurAlbumBackdrop(cover)
                    }
                    previewBlurredBitmap
                } else {
                    cover
                }
                previewBg.setImageBitmap(bgBitmap)
                previewBg.alpha = if (settings.showCenteredMusicArtwork) 0.38f else 0.90f
            } else {
                previewBg.setImageDrawable(null)
            }
            previewTexture.visibility = if (settings.musicBackgroundTexture) View.VISIBLE else View.GONE
            previewTexture.alpha = if (showBg) 0.32f else 0.92f
            previewArt.visibility = if (settings.showCenteredMusicArtwork) View.VISIBLE else View.INVISIBLE
            if (settings.showCenteredMusicArtwork) {
                if (cover != null) {
                    previewArt.setImageBitmap(cover)
                    previewArt.scaleType = ImageView.ScaleType.CENTER_CROP
                } else {
                    previewArt.setImageResource(R.drawable.ic_music_note)
                    previewArt.scaleType = ImageView.ScaleType.CENTER_INSIDE
                }
            }
            val currentTitle = renderedNativeMedia?.title?.takeIf { it.isNotBlank() } ?: "Нет активного трека"
            val currentSub = renderedNativeMedia?.subtitle?.takeIf { it.isNotBlank() }
            previewTrackTitle.text = currentTitle
            previewTrackSub.text = currentSub ?: buildString {
                append(if (settings.musicArtworkBackground) "Фон: арт" else "Фон: тема")
                if (settings.musicArtworkBackground && settings.blurMusicArtwork) append(" · размытие")
                append(if (settings.showCenteredMusicArtwork) " · обложка" else " · без обложки")
                if (settings.musicBackgroundTexture) append(" · текстура")
            }
        }
        musicPreviewCallback = {
            if (panel.visibility == View.VISIBLE && musicPage.visibility == View.VISIBLE) {
                updateMusicSettingsPreview()
            }
        }
        fun saveMusicOptions(updated: DriveSettings) {
            settings = updated
            settingsStore.save(updated)
            updateMediaArtworkPresentation()
            updateMusicSettingsPreview()
        }
        background.isChecked = settings.musicArtworkBackground
        blur.isChecked = settings.blurMusicArtwork
        blur.isEnabled = background.isChecked
        center.isChecked = settings.showCenteredMusicArtwork
        texture.isChecked = settings.musicBackgroundTexture
        musicAutostartSwitch.isChecked = settings.musicAutostart
        background.setOnClickListener {
            blur.isEnabled = background.isChecked
            saveMusicOptions(settings.copy(musicArtworkBackground = background.isChecked))
        }
        blur.setOnClickListener { saveMusicOptions(settings.copy(musicArtworkBlur = blur.isChecked)) }
        center.setOnClickListener { saveMusicOptions(settings.copy(musicArtworkCenter = center.isChecked)) }
        texture.setOnClickListener { saveMusicOptions(settings.copy(musicBackgroundTexture = texture.isChecked)) }
        musicAutostartSwitch.setOnClickListener {
            saveMusicOptions(settings.copy(musicAutostart = musicAutostartSwitch.isChecked))
            if (::musicAutostart.isInitialized) musicAutostart.onSettingChanged()
        }
        val artworkSeek = panel.findViewById<SeekBar>(R.id.seekArtworkMotion)
        val artworkValue = panel.findViewById<TextView>(R.id.tvArtworkMotionVal)
        val artworkAccent = android.content.res.ColorStateList.valueOf(
            themeEngine.styledColor("accent", getColor(R.color.accent_amber))
        )
        artworkSeek.progressTintList = artworkAccent
        artworkSeek.thumbTintList = artworkAccent
        fun renderArtworkDuration() {
            artworkValue.text = "${settings.artworkTransitionMs} мс"
            artworkSeek.progress = (settings.artworkTransitionMs - 500).coerceIn(0, 4500)
        }
        renderArtworkDuration()
        artworkSeek.keyProgressIncrement = 100
        var trackingArtworkDuration = false
        fun saveArtworkDuration(progress: Int) {
            val ms = (progress + 500).coerceIn(500, 5000)
            if (settings.artworkTransitionMs != ms) saveMusicOptions(settings.copy(artworkTransitionMs = ms))
        }
        artworkSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                artworkValue.text = "${progress + 500} мс"
                if (!trackingArtworkDuration) saveArtworkDuration(progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { trackingArtworkDuration = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                trackingArtworkDuration = false
                sb?.let { saveArtworkDuration(it.progress) }
            }
        })
        fun selectTab(selected: View) {
            selectedSettingsTab = selected
            for ((tab, _) in tabs) tab.isSelected = tab === selected
            val page = tabs.first { it.first === selected }.second
            motion.switchPage(tabs.map { it.second }, page, cockpitStore.state.motionMode)
            if (selected.id == R.id.settingsTabMusic) {
                renderArtworkDuration()
                updateMusicSettingsPreview()
            }
        }
        for ((button, _) in tabs) button.setOnClickListener { selectTab(button) }
        selectTab(tabs.first().first)

        var chosenMotion = settings.motionMode
        var chosenAccent = settings.accentTheme
        var theme = settings.cockpitTheme
        var appearance = settings.cockpitAppearance
        fun renderPreview() {
            val modern = theme == CockpitTheme.MODERN
            val title = if (modern) "Modern Living Cockpit v4" else "Classic / Material Flat"
            themeButton.text = if (modern) "Тема · Modern" else "Тема · Classic"
            appearanceButton.text = when (appearance) {
                CockpitAppearance.AUTO -> "Режим · Авто"
                CockpitAppearance.DAY -> "Режим · День"
                CockpitAppearance.NIGHT -> "Режим · Ночь"
            }
            preview.findViewById<TextView>(R.id.tvThemePreviewTitle).text = title
            preview.findViewById<TextView>(R.id.tvThemePreviewDetail).text =
                when (chosenAccent) {
                    AccentTheme.NTG_AMBER -> "Шампань"
                    AccentTheme.AMG_ICE -> "Лёд"
                    AccentTheme.POLAR_WHITE -> "Белый"
                }
            motionButton.text = when (chosenMotion) {
                MotionMode.FULL -> "Анимации · Полные"
                MotionMode.REDUCED -> "Анимации · Сокращённые"
                MotionMode.OFF -> "Анимации · Без эффектов"
            }
            btnToggleAccent.text = when (chosenAccent) {
                AccentTheme.NTG_AMBER -> "Акцент · Шампань"
                AccentTheme.AMG_ICE -> "Акцент · Лёд"
                AccentTheme.POLAR_WHITE -> "Акцент · Белый"
            }
            previewEngine.apply(theme, appearance, chosenAccent)
        }
        renderPreview()
        themeButton.setOnClickListener {
            theme = if (theme == CockpitTheme.CLASSIC) CockpitTheme.MODERN else CockpitTheme.CLASSIC
            renderPreview()
        }
        appearanceButton.setOnClickListener {
            appearance = CockpitAppearance.entries[(appearance.ordinal + 1) % CockpitAppearance.entries.size]
            renderPreview()
        }
        btnToggleAccent.setOnClickListener {
            chosenAccent = AccentTheme.entries[(chosenAccent.ordinal + 1) % AccentTheme.entries.size]
            renderPreview()
        }
        motionButton.setOnClickListener {
            chosenMotion = MotionMode.entries[(chosenMotion.ordinal + 1) % MotionMode.entries.size]
            renderPreview()
        }
        panel.findViewById<Button>(R.id.btnApplyAppearance).setOnClickListener {
            settings = settings.copy(cockpitTheme = theme, cockpitAppearance = appearance, accentTheme = chosenAccent)
            settingsStore.save(settings)
            if (chosenMotion != cockpitStore.state.motionMode) {
                commandRouter.dispatch(CockpitCommand.SetMotionMode(chosenMotion))
            }
            applyThemeAndLabels()
        }
    }

    private fun setupAppTargetPickerListeners() {
        appTargetPickerPanel.findViewById<ImageButton>(R.id.btnCloseAppTarget).setOnClickListener { cockpitStore.onBackPressed() }
        appTargetPickerPanel.findViewById<Button>(R.id.btnTargetLeftZone).setOnClickListener {
            val pkg = cockpitStore.state.pendingTargetPackage ?: return@setOnClickListener
            commandRouter.dispatch(CockpitCommand.OpenApp(pkg, Destination.Zone("nav")))
        }
        appTargetPickerPanel.findViewById<Button>(R.id.btnTargetRightZone).setOnClickListener {
            val pkg = cockpitStore.state.pendingTargetPackage ?: return@setOnClickListener
            commandRouter.dispatch(CockpitCommand.OpenApp(pkg, Destination.Zone("media")))
        }
        appTargetPickerPanel.findViewById<Button>(R.id.btnTargetFullscreen).setOnClickListener {
            val pkg = cockpitStore.state.pendingTargetPackage ?: return@setOnClickListener
            openCatalogApp(pkg, Destination.Fullscreen)
        }
    }

    private val studioPresets = mapOf(
        BuiltInProfiles.ID_CITY_70_30 to R.id.btnPreset7030,
        BuiltInProfiles.ID_SPLIT_50_50 to R.id.btnPresetBalance,
        BuiltInProfiles.ID_INFO_50_25_25 to R.id.btnPreset502525,
        BuiltInProfiles.ID_FOCUS_100 to R.id.btnPresetFocus,
        BuiltInProfiles.ID_MEDIA_100 to R.id.btnPresetMedia,
        BuiltInProfiles.ID_CUSTOM to R.id.btnPresetCustom
    )

    private fun setupWorkspaceStudioListeners() {
        findViewById<ImageButton>(R.id.btnCloseWorkspaceStudio).setOnClickListener { cockpitStore.onBackPressed() }
        findViewById<Button>(R.id.btnStudioCancel).setOnClickListener { cockpitStore.onBackPressed() }

        for ((sceneId, buttonId) in studioPresets) {
            findViewById<Button>(buttonId).setOnClickListener {
                if (sceneId != draftProfileId) editStudioScene(sceneId)
            }
        }
        findViewById<Button>(R.id.btnRatioMinus).setOnClickListener { setStudioRatio(draftPrimaryPercent - 5, animateLayout = true) }
        findViewById<Button>(R.id.btnRatioPlus).setOnClickListener { setStudioRatio(draftPrimaryPercent + 5, animateLayout = true) }
        seekZoneRatio.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) setStudioRatio(50 + progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })
        findViewById<Button>(R.id.btnStudioNavApp).setOnClickListener { showStudioAppChoices(it, "nav") }
        findViewById<Button>(R.id.btnStudioMediaApp).setOnClickListener { showStudioAppChoices(it, "media") }
        findViewById<Button>(R.id.btnStudioReset).setOnClickListener {
            draftContent = SceneContent(settings.defaultNavPackage, null)
            draftPrimaryPercent = 70
            refreshStudioPreview(animateLayout = true)
        }
        findViewById<Button>(R.id.btnStudioApply).setOnClickListener {
            commandRouter.dispatch(
                CockpitCommand.SwitchScene(draftProfileId, SceneDraft(draftPrimaryPercent, draftContent))
            )
        }
    }

    private fun editStudioScene(sceneId: String) {
        draftProfileId = sceneId
        draftPrimaryPercent = settings.customPrimaryPercent.coerceIn(50, 80)
        draftContent = settings.sceneContent(sceneId)
        refreshStudioPreview(animateLayout = workspaceStudioPanel.isShown)
    }

    private fun setStudioRatio(percent: Int, animateLayout: Boolean = false) {
        if (draftProfileId != BuiltInProfiles.ID_CUSTOM) return
        draftPrimaryPercent = percent.coerceIn(50, 80)
        refreshStudioPreview(animateLayout)
    }

    private fun studioAppName(packageName: String): String =
        curatedApps.firstOrNull { it.packageName == packageName }?.displayLabel
            ?: appLabelCache.getOrPut(packageName) {
                val label = runCatching {
                    val launcherIntent = Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_LAUNCHER)
                        .setPackage(packageName)
                    packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                        .firstOrNull()?.loadLabel(packageManager)?.toString()
                }.getOrDefault(packageName)
                AppDrawerCatalog.displayLabel(packageName, label ?: packageName)
            }

    private fun showStudioAppChoices(anchor: View, zoneId: String) {
        studioAppsPopup?.dismiss()
        if (!catalogLoaded) loadCuratedApps()
        val nav = zoneId == "nav"
        val current = if (nav) draftContent.navPackage else draftContent.mediaPackage
        val other = if (nav) draftContent.mediaPackage else draftContent.navPackage
        val candidates = curatedApps.filter {
            it.packageName != other && !AppDrawerCatalog.isOemApp(it.packageName) &&
                (it.category == (if (nav) AppCategory.NAVI else AppCategory.MEDIA) || it.packageName == current)
        }.map { it.packageName }
        val choices = if (nav) candidates else listOf(null) + candidates
        if (choices.isEmpty()) {
            Toast.makeText(this, R.string.catalog_no_results, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = choices.map { if (it == null) getString(R.string.scene_mini_media) else studioAppName(it) }
        val adapter = object : android.widget.ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                return (super.getView(position, convertView, parent) as TextView).apply {
                    val selected = choices[position] == current
                    setTextColor(themeEngine.styledColor(if (selected) "accent" else "primary",
                        getColor(if (selected) R.color.accent_amber else R.color.text_primary)))
                    textSize = 13f
                    layoutParams = android.widget.AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 68)
                }
            }
        }
        studioAppsPopup = android.widget.ListPopupWindow(this).apply {
            anchorView = anchor
            setAdapter(adapter)
            setBackgroundDrawable(themeEngine.styledSurface("panel", getDrawable(R.drawable.bg_dock_item_v3)))
            width = minOf(anchor.width, 560)
            height = ViewGroup.LayoutParams.WRAP_CONTENT
            isModal = true
            setOnItemClickListener { _, _, index, _ ->
                val pkg = choices[index]
                draftContent = if (nav) draftContent.copy(navPackage = requireNotNull(pkg)) else draftContent.copy(mediaPackage = pkg)
                dismiss()
                refreshStudioPreview()
            }
            show()
        }
    }

    private fun refreshStudioPreview(animateLayout: Boolean = false) {
        val profile = settings.profile(draftProfileId, draftContent, draftPrimaryPercent)
        val rects = layoutSnapshot.zoneRects(profile)
        val validation = WorkspaceValidator.validate(profile.zones, rects)
        val custom = profile.id == BuiltInProfiles.ID_CUSTOM

        workspaceStudioPanel.findViewById<TextView>(R.id.tvStudioTitle).text = getString(R.string.scene_editor_title, profile.title)
        for ((sceneId, buttonId) in studioPresets) {
            workspaceStudioPanel.findViewById<Button>(buttonId).isSelected = sceneId == profile.id
        }
        val mode = if (animateLayout) cockpitStore.state.motionMode else MotionMode.OFF
        motion.toggleNative(workspaceStudioPanel.findViewById(R.id.studioRatioControls), custom, mode, 220L)
        if (custom) seekZoneRatio.progress = draftPrimaryPercent - 50

        val previews = listOf(previewZone1, previewZone2, previewZone3)
        motion.animateEditorPreview(workspaceStudioPanel.findViewById(R.id.studioPreviewBar), previews, mode)
        val titles = listOf(tvPreviewZone1Title, tvPreviewZone2Title, tvPreviewZone3Title)
        val dimensions = listOf(tvPreviewZone1Dims, tvPreviewZone2Dims, tvPreviewZone3Dims)
        for ((index, preview) in previews.withIndex()) {
            val zone = profile.zones.getOrNull(index)
            val rect = rects.getOrNull(index)
            preview.visibility = if (zone == null || rect == null) View.GONE else View.VISIBLE
            if (zone == null || rect == null) continue
            (preview.layoutParams as LinearLayout.LayoutParams).weight = zone.fractionPercent.toFloat()
            val primary = zone.id == "nav" || profile.zones.size == 1
            themeEngine.styleControl(preview, if (primary) "selectedCard" else "tile",
                if (primary) R.drawable.bg_pill_amber else R.drawable.bg_tile_oem)
            dimensions[index].setTextColor(themeEngine.styledColor(if (primary) "accent" else "secondary",
                getColor(if (primary) R.color.accent_amber else R.color.text_secondary)))
            titles[index].text = when (val content = zone.content) {
                is ContentSpec.AndroidApp -> studioAppName(content.packageName)
                is ContentSpec.MiniMedia -> getString(R.string.scene_mini_media)
                else -> getString(R.string.scene_vehicle_widget)
            }
            val current = cockpitStore.state
            val canManage = profile.id == current.appliedSceneId &&
                presentedProfile(settings.profile(current.appliedSceneId), current.maximizedZoneId).zones.any { it.id == zone.id }
            preview.setOnLongClickListener(if (canManage) View.OnLongClickListener {
                openNestedPanel(it, CockpitCommand.OpenZoneActions(zone.id))
                true
            } else null)
            preview.isLongClickable = canManage
            dimensions[index].text = "${zone.fractionPercent} %"
            preview.requestLayout()
        }

        val navPosition = profile.zones.indexOfFirst { it.id == "nav" }
        val mediaPosition = profile.zones.indexOfFirst { it.id == "media" }
        val navButton = workspaceStudioPanel.findViewById<Button>(R.id.btnStudioNavApp).apply {
            visibility = if (navPosition >= 0) View.VISIBLE else View.GONE
            text = getString(R.string.scene_nav_app, studioAppName(draftContent.navPackage))
        }
        val mediaButton = workspaceStudioPanel.findViewById<Button>(R.id.btnStudioMediaApp).apply {
            visibility = if (profile.supportsMediaApp) View.VISIBLE else View.GONE
            val label = draftContent.mediaPackage?.let(::studioAppName) ?: getString(R.string.scene_mini_media)
            text = getString(R.string.scene_media_app, label)
        }
        val controlRow = navButton.parent as LinearLayout
        val trailing = if (navPosition >= 0 && mediaPosition in 0 until navPosition) navButton else mediaButton
        if (controlRow.getChildAt(controlRow.childCount - 1) !== trailing) controlRow.bringChildToFront(trailing)
        val bothControlsVisible = navButton.visibility == View.VISIBLE && mediaButton.visibility == View.VISIBLE
        for (button in listOf(navButton, mediaButton)) {
            val params = button.layoutParams as LinearLayout.LayoutParams
            val margin = if (button === trailing && bothControlsVisible) 10 else 0
            if (params.marginStart != margin) {
                params.marginStart = margin
                button.layoutParams = params
            }
        }

        workspaceStudioPanel.findViewById<Button>(R.id.btnStudioApply).isEnabled = validation.valid
        if (validation.valid && profile.id == cockpitStore.state.appliedSceneId) {
            tvStudioValidation.text = "Удерживайте зону для действий"
        } else tvStudioValidation.setText(if (validation.valid) R.string.scene_layout_valid else R.string.scene_layout_too_small)
        tvStudioValidation.setTextColor(getColor(if (validation.valid) R.color.text_secondary else R.color.warning))
    }

    private fun createEffectHandler(): CockpitEffectHandler = object : CockpitEffectHandler {
        override fun applyScene(sceneId: String, generation: Long, draft: SceneDraft?) {
            applySceneV3(sceneId, generation, draft)
        }

        override fun restoreScene(sceneId: String, generation: Long) {
            restoreCockpitScene(sceneId, generation)
        }

        override fun launchAppInZone(zoneId: String, packageName: String, temporary: Boolean): CommandProgress {
            val state = cockpitStore.state
            if (state.isSceneTransitionActive) return CommandProgress.BLOCKED
            if (zoneId !in appPlacementTargets(packageName)) {
                Toast.makeText(this@MainActivity, R.string.catalog_placement_unavailable, Toast.LENGTH_SHORT).show()
                return CommandProgress.BLOCKED
            }
            val sceneId = state.appliedSceneId
            val profile = settings.profile(sceneId)
            val configuredPackage = (profile.zones.firstOrNull { it.id == zoneId }?.content
                as? ContentSpec.AndroidApp)?.packageName
            val targetBounds = when {
                state.maximizedZoneId == zoneId -> fullContentBounds
                zoneId == "media" -> mediaZoneBounds
                else -> navZoneBounds
            }
            cockpitStore.dispatch(ShellEvent.FocusZone(zoneId))
            if (configuredPackage == packageName && (if (useVirtualDisplay) vdHost.isZoneVisible(zoneId, packageName) else (freeformTasks.activePackageForZone(zoneId) == packageName && freeformTasks.areZonesVisible(mapOf(zoneId to (packageName to targetBounds)))))) {
                if (!useVirtualDisplay) freeformTasks.bringZonesToFront(this@MainActivity, setOf(zoneId), focusZoneId = zoneId)
                // Already running and visible: this tap only refocuses the zone, it is
                // not a new launch, so recent/frequency statistics stay untouched.
                return CommandProgress.COMMITTED
            }
            val content = settings.sceneContent(sceneId)
            val updated = if (zoneId == "nav") content.copy(navPackage = packageName)
                else content.copy(mediaPackage = packageName)
            val generation = cockpitStore.dispatch(ShellEvent.SelectScene(sceneId)).transactionGeneration
            val command = CockpitCommand.OpenApp(packageName, Destination.Zone(zoneId), temporary)
            applySceneV3(sceneId, generation, SceneDraft(settings.customPrimaryPercent, updated), command)
            return CommandProgress.EXECUTING
        }

        override fun launchAppFullscreen(packageName: String): CommandProgress {
            val isOem = AppDrawerCatalog.isOemApp(packageName)
            if (useVirtualDisplay && !isOem) {
                for (zoneId in listOf("nav", "media")) {
                    if (vdHost.activePackageForZone(zoneId) == packageName) {
                        vdHost.hideZone(zoneId)
                        settings = settings.copy(activeZoneApps = settings.activeZoneApps - zoneId)
                        settingsStore.save(settings)
                    }
                }
            }
            if (useVirtualDisplay && ::warmMusicHost.isInitialized) {
                warmMusicHost.moveTaskToDisplay(packageName, Display.DEFAULT_DISPLAY)
            }
            val started = if (isOem) oemGate.launchFullPackage(packageName).success
                else freeformTasks.openFullscreen(this@MainActivity, packageName)
            if (!started) {
                Toast.makeText(this@MainActivity, R.string.catalog_launch_failed, Toast.LENGTH_SHORT).show()
                return CommandProgress.FAILED
            }
            zoneFrameOverlay.hideAll()
            if (isOem) {
                settingsStore.recordRecentApp(packageName)
                return CommandProgress.COMMITTED
            }
            rememberFullscreenApp(packageName)
            return CommandProgress.EXECUTING
        }

        override fun maximizeZone(zoneId: String): CommandProgress = applyZonePresentation(zoneId, maximize = true)

        override fun restoreZone(zoneId: String): CommandProgress = applyZonePresentation(zoneId, maximize = false)

        override fun swapZones(command: CockpitCommand.SwapZones): CommandProgress {
            val state = cockpitStore.state
            if (!cockpitStarted || waitingForDisplayReturn || state.isSceneTransitionActive ||
                state.maximizedZoneId != null
            ) return CommandProgress.BLOCKED

            val sceneId = state.appliedSceneId
            val order = settings.profile(sceneId).zones.map { it.id }.toMutableList()
            val first = order.indexOf(command.firstZoneId)
            val second = order.indexOf(command.secondZoneId)
            if (first < 0 || second < 0 || first == second) return CommandProgress.BLOCKED
            order[first] = command.secondZoneId
            order[second] = command.firstZoneId
            val defaultOrder = BuiltInProfiles.byId(sceneId).zones.map { it.id }
            val content = settings.sceneContent(sceneId).copy(zoneOrder = order.takeUnless { it == defaultOrder }.orEmpty())
            cockpitStore.dispatch(ShellEvent.FocusZone(command.firstZoneId))
            val generation = cockpitStore.dispatch(ShellEvent.SelectScene(sceneId)).transactionGeneration
            applySceneV3(sceneId, generation, SceneDraft(settings.customPrimaryPercent, content), command)
            return CommandProgress.EXECUTING
        }

        override fun openOemCamera(): Boolean {
            zoneFrameOverlay.hideAll()
            return oemGate.openCamera360().success
        }

        override fun openOemComand(): Boolean {
            zoneFrameOverlay.hideAll()
            return oemGate.openComand().success
        }

        override fun mediaPlayPause() = mediaController.togglePlayPause()
        override fun mediaNext() = mediaController.next()
        override fun mediaPrev() = mediaController.prev()

        override fun toggleTheme() {
            val values = AccentTheme.values()
            val next = values[(values.indexOf(settings.accentTheme) + 1) % values.size]
            settings = settings.copy(accentTheme = next)
            settingsStore.save(settings)
            applyThemeAndLabels()
        }

        override fun screenOff() {
            // Verified in EventCenter.apk (EvtModel -> EventService.backLightOff() -> MODE_RESTING).
            // Raw IEventService.SendBlackState(true) only sends [0x1F, 0x00] and does not blank the display.
            val res = oemGate.triggerScreenOff()
            if (!res.success && !isDestroyed) {
                Toast.makeText(this@MainActivity, "Не удалось погасить экран", Toast.LENGTH_SHORT).show()
            }
        }

        override fun toggleStatusBar() {
            updateTopBarHeightLabel()
        }
    }

    private fun rememberFullscreenApp(packageName: String) {
        val generation = cockpitStore.state.transactionGeneration
        val watch = com.c207.drive.windowing.LaunchWatch()
        watch.start(packageName, android.os.SystemClock.uptimeMillis(), launchAccepted = true)
        val verify = object : Runnable {
            override fun run() {
                if (cockpitStore.state.windowChangesSuspended || cockpitStore.state.transactionGeneration != generation) return
                val outcome = watch.onTick(android.os.SystemClock.uptimeMillis(), freeformTasks.isFullscreenAppVisible(packageName))
                when (outcome) {
                    com.c207.drive.windowing.LaunchWatch.Outcome.CONFIRMED -> settingsStore.recordRecentApp(packageName)
                    com.c207.drive.windowing.LaunchWatch.Outcome.WAITING -> snapBackHandler.postDelayed(this, 100L)
                    com.c207.drive.windowing.LaunchWatch.Outcome.FAILED ->
                        Toast.makeText(this@MainActivity, R.string.catalog_launch_failed, Toast.LENGTH_SHORT).show()
                    else -> Unit
                }
            }
        }
        snapBackHandler.post(verify)
    }

    private fun liveMusicVisibility(): Pair<ObservedVisibility, Boolean> {
        val state = cockpitStore.state
        if (!cockpitStarted) return ObservedVisibility.HIDDEN to false
        val profile = presentedProfile(liveProfile(state.appliedSceneId), state.maximizedZoneId)
        val visibleZones = profile.zones
        val media = visibleZones.firstOrNull { it.id == "media" }?.content
        val mediaPackage = (media as? ContentSpec.AndroidApp)?.packageName
        val mediaBounds = if (state.maximizedZoneId == "media") fullContentBounds else mediaZoneBounds
        val mediaVisibility = mediaPackage?.let { observeZonePackageVisibility("media", it, mediaBounds) }
        val widgetExposed = media != null && musicCompanionPanel.isShown &&
            (mediaPackage == null || mediaVisibility == ObservedVisibility.HIDDEN)
        if (widgetExposed) return ObservedVisibility.VISIBLE to true
        val musicApp = visibleZones.firstOrNull { (it.content as? ContentSpec.AndroidApp)?.packageName == "ru.yandex.music" }
        val observed = when (musicApp?.id) {
            "media" -> mediaVisibility ?: ObservedVisibility.UNKNOWN
            "nav" -> observeZonePackageVisibility(
                "nav", "ru.yandex.music", if (state.maximizedZoneId == "nav") fullContentBounds else navZoneBounds
            )
            else -> ObservedVisibility.HIDDEN
        }
        return observed to false
    }

    private fun updateObservedMusicVisibility(immediate: Boolean = false) {
        if (cockpitStore.state.windowChangesSuspended || waitingForDisplayReturn) return
        val (observed, widgetExposed) = liveMusicVisibility()
        if (musicWidgetExposed != widgetExposed) {
            musicWidgetExposed = widgetExposed
            if (widgetExposed) latestMedia?.let(::renderNativeMedia)
            syncZoneFrames()
        }
        val now = android.os.SystemClock.uptimeMillis()
        val stable = if (immediate || widgetExposed) musicVisibilityHysteresis.forceImmediate(observed, now)
            else musicVisibilityHysteresis.update(observed, now)
        cockpitStore.dispatch(ShellEvent.MusicVisibilityObserved(stable))
    }

    private fun scenePresentation(profile: WorkspaceProfile, maximizedZoneId: String? = null): ScenePresentation {
        val zones = profile.zones
        val visible = zones.any {
            it.content is ContentSpec.MiniMedia || (it.content as? ContentSpec.AndroidApp)?.packageName == "ru.yandex.music"
        }
        val confirmed = if (visible) ObservedVisibility.VISIBLE else ObservedVisibility.HIDDEN
        musicVisibilityHysteresis.forceImmediate(confirmed, android.os.SystemClock.uptimeMillis())
        val content = settings.sceneContent(profile.id)
        val activeZone = cockpitStore.state.activeZoneId.takeIf { id -> zones.any { it.id == id } }
            ?: zones.first().id
        val media = (zones.firstOrNull { it.id == "media" }?.content as? ContentSpec.AndroidApp)?.packageName
        return ScenePresentation(confirmed, content.navPackage, media ?: "ru.yandex.music", activeZone, maximizedZoneId)
    }

    private fun cancelSceneStatus() {
        pendingSceneStatus?.let(snapBackHandler::removeCallbacks)
        pendingSceneStatus = null
    }

    private fun updateDockContextSlot(slot: ContextSlotState) {
        if (slot.kind != ContextSlotKind.SCENE_TRANSITION) {
            cancelSceneStatus()
            renderDockContextSlot(slot)
            return
        }
        if (renderedContextSurface === dockMediaPill) {
            renderDockContextSlot(ContextSlotState(ContextSlotKind.EMPTY))
        }
        if (renderedContextSurface === dockStatusCapsule) {
            renderDockContextSlot(slot)
            return
        }
        if (pendingSceneStatus != null) return
        val generation = cockpitStore.state.transactionGeneration
        val showStatus = Runnable {
            pendingSceneStatus = null
            val state = cockpitStore.state
            if (cockpitStarted && state.transactionGeneration == generation &&
                cockpitStore.currentContextSlot().kind == ContextSlotKind.SCENE_TRANSITION
            ) {
                renderDockContextSlot(cockpitStore.currentContextSlot())
            }
        }
        pendingSceneStatus = showStatus
        snapBackHandler.postDelayed(showStatus, 180L)
    }

    private fun renderDockContextSlot(slot: ContextSlotState, instant: Boolean = false) {
        val showMedia = slot.kind == ContextSlotKind.MEDIA || slot.kind == ContextSlotKind.MEDIA_RETURN
        val showStatus = slot.kind == ContextSlotKind.VERIFIED_VEHICLE_ALERT ||
            slot.kind == ContextSlotKind.SCENE_TRANSITION ||
            slot.kind == ContextSlotKind.SCENE_RECOVERY ||
            slot.kind == ContextSlotKind.VOLUME

        if (showMedia) {
            val previousText = dockMediaTextKey
            val textMode = if (renderedContextSurface === dockMediaPill && !instant)
                cockpitStore.state.motionMode else MotionMode.OFF
            if (previousText?.first != slot.title || textMode == MotionMode.OFF)
                motion.transitionMediaText(tvDockTrack, slot.title, textMode, totalMs = 1000L)
            if (previousText?.second != slot.subtitle || textMode == MotionMode.OFF)
                motion.transitionMediaText(tvDockArtist, slot.subtitle, textMode, totalMs = 1000L)
            dockMediaTextKey = slot.title to slot.subtitle
            val controls = if (slot.kind == ContextSlotKind.MEDIA) View.VISIBLE else View.GONE
            dockMediaPill.findViewById<View>(R.id.btnDockPrev).visibility = controls
            btnDockPlayPause.visibility = controls
            dockMediaPill.findViewById<View>(R.id.dockMediaDivider).visibility =
                if (controls == View.VISIBLE && settings.cockpitTheme == CockpitTheme.MODERN) View.VISIBLE else View.GONE
            dockMediaPill.findViewById<View>(R.id.btnDockNext).visibility = controls
        }

        if (showStatus) {
            tvContextTitle.text = slot.title
            tvContextSubtitle.text = slot.subtitle
        }
        val statusAction = slot.kind == ContextSlotKind.SCENE_RECOVERY || slot.kind == ContextSlotKind.VERIFIED_VEHICLE_ALERT
        dockStatusCapsule.isClickable = statusAction
        dockStatusCapsule.isFocusable = statusAction
        dockStatusCapsule.findViewById<View>(R.id.dockStatusChevron).visibility =
            if (statusAction && settings.cockpitTheme == CockpitTheme.MODERN) View.VISIBLE else View.GONE

        val surface = when {
            showMedia -> dockMediaPill
            showStatus -> dockStatusCapsule
            else -> dockIdleClockBar
        }
        if (surface === renderedContextSurface && !instant) return
        val state = cockpitStore.state
        val mode = if (instant || renderedContextSurface == null) MotionMode.OFF else state.motionMode
        if (!showMedia) {
            motion.hideMediaCapsule(
                dockMediaPill, dockMediaBackdrop, ivDockCover, dockMediaActions, mode,
                musicWindowConfirmed = renderedContextSurface === dockMediaPill &&
                    state.musicZoneVisibility == ObservedVisibility.VISIBLE
            )
        }
        if (surface !== dockStatusCapsule) motion.hideCapsule(dockStatusCapsule, mode)
        if (surface !== dockIdleClockBar) motion.hideCapsule(dockIdleClockBar, mode)
        if (showMedia) {
            motion.showMediaCapsule(dockMediaPill, dockMediaBackdrop, ivDockCover, dockMediaActions, mode)
        } else {
            motion.showCapsule(surface, mode)
        }
        renderedContextSurface = surface
    }

    private fun overlayStateChanged(previous: ShellStateV3, current: ShellStateV3): Boolean =
        previous.activePanel != current.activePanel ||
            previous.zoneActionsTargetId != current.zoneActionsTargetId ||
            previous.sceneRetry != current.sceneRetry ||
            previous.pendingTargetPackage != current.pendingTargetPackage ||
            previous.windowChangesSuspended != current.windowChangesSuspended ||
            previous.isSceneTransitionActive != current.isSceneTransitionActive ||
            previous.maximizedZoneId != current.maximizedZoneId ||
            previous.appliedSceneId != current.appliedSceneId ||
            previous.activeNavPackage != current.activeNavPackage ||
            previous.activeMediaPackage != current.activeMediaPackage

    private fun panelView(panel: ShellPanel): ViewGroup? = when (panel) {
        ShellPanel.APPLICATIONS -> startMenuPanel
        ShellPanel.SCENE_PICKER -> scenePickerPanel
        ShellPanel.ZONE_ACTIONS -> zoneActionsPanel
        ShellPanel.VEHICLE_CENTER -> if (::boardJournalOverlay.isInitialized && boardJournalOverlay.isVisible()) boardJournalOverlay.rootView else vehicleCenterPanel
        ShellPanel.QUICK_CONTROLS -> quickControlsPanel
        ShellPanel.SETTINGS -> settingsV3Panel
        ShellPanel.DIAGNOSTICS -> diagnosticsPanel
        ShellPanel.SCENE_EDITOR -> workspaceStudioPanel
        ShellPanel.APP_TARGET_PICKER -> appTargetPickerPanel
        else -> null
    } as? ViewGroup

    private fun setPanelEntryFocus(state: ShellStateV3, panel: ViewGroup?) {
        panelDefaultFocus?.setFocusedByDefault(false)
        val saved = panelFocusHistory[state.activePanel]?.takeIf { it.isShown && it.isEnabled && it.isFocusable }
        val entry = when (state.activePanel) {
            ShellPanel.APPLICATIONS -> panel?.findViewById<View>(R.id.catalogGrid)?.takeIf { it.isShown }
                ?: panel?.findViewById<View>(R.id.btnAllApps)
            ShellPanel.SCENE_PICKER -> scenePickerButtons[state.appliedSceneId]
            ShellPanel.ZONE_ACTIONS -> panel?.findViewById<View>(R.id.btnZonePresentation)
            ShellPanel.VEHICLE_CENTER -> panel?.findViewById<View>(R.id.btnCloseVehicleCenter)
            ShellPanel.QUICK_CONTROLS -> panel?.findViewById<View>(R.id.btnOpenAllSettings)
            ShellPanel.SETTINGS -> selectedSettingsTab
            ShellPanel.DIAGNOSTICS -> panel?.findViewById<View>(R.id.btnCloseDiagnostics)
            ShellPanel.SCENE_EDITOR -> panel?.findViewById<View>(R.id.btnCloseWorkspaceStudio)
            ShellPanel.APP_TARGET_PICKER -> panel?.findViewById<View>(R.id.btnCloseAppTarget)
            else -> null
        }
        panelDefaultFocus = saved ?: entry?.takeIf { it.isShown && it.isEnabled }
            ?: panel?.getFocusables(View.FOCUS_FORWARD)?.firstOrNull()
        panelDefaultFocus?.let {
            if (!it.isInTouchMode) it.requestFocus()
        }
    }

    private fun syncOverlayViews(state: ShellStateV3 = cockpitStore.state) {
        val p = state.activePanel
        if (::boardJournalOverlay.isInitialized && boardJournalOverlay.isVisible() &&
            (p != ShellPanel.VEHICLE_CENTER || state.windowChangesSuspended || state.accSleeping || waitingForDisplayReturn)) {
            boardJournalOverlay.hide()
        }
        val justClosedPanel = p == ShellPanel.NONE && renderedPanel != ShellPanel.NONE
        val justFinishedTransition = p == ShellPanel.NONE && renderedTransitionActive &&
            !state.isSceneTransitionActive
        renderedTransitionActive = state.isSceneTransitionActive
        val panelChanged = p != renderedPanel
        val previousPanel = renderedPanel
        renderedPanel = p
        if (panelChanged && previousPanel == ShellPanel.DIAGNOSTICS) iEventServiceBridge.setMonitoringEnabled(false)
        if (panelChanged && previousPanel == ShellPanel.SCENE_EDITOR) studioAppsPopup?.dismiss()
        val allPanels = listOf(
            startMenuPanel,
            scenePickerPanel,
            zoneActionsPanel,
            vehicleCenterPanel,
            quickControlsPanel,
            settingsV3Panel,
            diagnosticsPanel,
            workspaceStudioPanel,
            appTargetPickerPanel
        )
        val targetView = panelView(p)
        if (p == ShellPanel.SCENE_PICKER) {
            renderSceneRecoveryActions(state)
            renderSceneZoneLinks()
        }
        if (p == ShellPanel.ZONE_ACTIONS) renderZoneActions(state)
        if (panelChanged) {
            if (previousPanel == ShellPanel.NONE) panelFocusHistory.clear()
            else panelView(previousPanel)?.findFocus()?.let { panelFocusHistory[previousPanel] = it }
            for (panel in allPanels.filterIsInstance<ViewGroup>()) {
                panel.descendantFocusability = if (panel === targetView) {
                    ViewGroup.FOCUS_AFTER_DESCENDANTS
                } else {
                    ViewGroup.FOCUS_BLOCK_DESCENDANTS
                }
            }
        }
        val panelAnchor = when (p) {
            ShellPanel.APPLICATIONS, ShellPanel.APP_TARGET_PICKER -> dockApps
            ShellPanel.SCENE_PICKER, ShellPanel.SCENE_EDITOR, ShellPanel.ZONE_ACTIONS -> dockScene
            ShellPanel.VEHICLE_CENTER -> dockVehicle
            ShellPanel.QUICK_CONTROLS, ShellPanel.SETTINGS, ShellPanel.DIAGNOSTICS -> dockQuickControls
            ShellPanel.NONE -> dockVehicle
        }

        if (!cockpitStarted || state.windowChangesSuspended || waitingForDisplayReturn) {
            overlayHost.setPanelsVisible(false)
            allPanels.forEach { it.visibility = View.GONE }
            motion.toggleNative(catalogFloatingControls, false, MotionMode.OFF)
            motion.toggleNative(btnPanelFloatingClose, false, MotionMode.OFF)
            overlayScrim.visibility = View.GONE
        } else if (panelChanged && targetView == null) {
            motion.toggleNative(catalogFloatingControls, false, state.motionMode)
            motion.toggleNative(btnPanelFloatingClose, false, state.motionMode)
            val keyboardOpener = panelOpener?.takeIf {
                (handlingPanelBackKey || panelView(previousPanel)?.isInTouchMode == false) &&
                    !state.isSceneTransitionActive
            }
            motion.hideAllPanels(allPanels, overlayScrim, state.motionMode) {
                val current = cockpitStore.state
                if (!nightDriveVisible && current.activePanel == ShellPanel.NONE) {
                    overlayHost.setPanelsVisible(false)
                    syncZoneFrames()
                    pendingSceneAfterPanel?.let { apply ->
                        snapBackHandler.removeCallbacks(apply)
                        window.decorView.postOnAnimation { snapBackHandler.post(apply) }
                    }
                    if (keyboardOpener != null && current.transactionGeneration == state.transactionGeneration) {
                        claimDockKeyboard(keyboardOpener, fromTouch = true)
                    } else {
                        window.decorView.findFocus()?.clearFocus()
                        dockFocusRoot.clearFocus()
                        panelOpener = null
                    }
                }
            }
        } else if (panelChanged && targetView != null) {
            veilOverlay.hideAllImmediate()
            val mode = state.motionMode
            if (p == ShellPanel.SCENE_PICKER) renderScenePicker(state.appliedSceneId)
            if (p == ShellPanel.SCENE_EDITOR) editStudioScene(state.appliedSceneId)
            if (p == ShellPanel.VEHICLE_CENTER) renderVehicleState(telemetryController.currentVehicleState())
            if (p == ShellPanel.QUICK_CONTROLS && panelChanged) refreshQuickBrightness?.invoke()
            if (p == ShellPanel.DIAGNOSTICS) {
                diagnosticsPanel.findViewById<Button>(R.id.btnToggleEvtCallbacks).text = if (iEventServiceBridge.monitoringEnabled) "SysVar: наблюдение" else "Наблюдать SysVar"
                updateDiagnosticsView()
                renderDiagnosticEvents()
            }
            motion.toggleNative(catalogFloatingControls, p == ShellPanel.APPLICATIONS, mode, 200L)
            val floatingPanel = when (p) {
                ShellPanel.SCENE_PICKER -> scenePickerPanel
                ShellPanel.SETTINGS -> settingsV3Panel
                ShellPanel.QUICK_CONTROLS -> quickControlsPanel
                else -> null
            }
            motion.toggleNative(btnPanelFloatingClose, floatingPanel != null, mode, 200L)
            floatingPanel?.let { panel ->
                panel.post { positionPanelFloatingClose(panel, fromLeft = p == ShellPanel.QUICK_CONTROLS) }
            }
            if (p == ShellPanel.APPLICATIONS) {
                if (previousPanel != ShellPanel.APP_TARGET_PICKER) {
                    catalogExpanded = state.zoneActionsTargetId != null
                    catalogSearchOpen = false
                    catalogTab = settings.fullCatalogTab.name
                    etStartSearch.setText("")
                    loadCuratedApps()
                }
                refreshAppCatalog()
                startMenuPanel.post { positionCatalogFloatingControls() }
            }
            overlayHost.setPanelsVisible(true)
            for (panel in allPanels) {
                if (panel !== targetView && panel.visibility == View.VISIBLE) {
                    motion.transitionOutPanel(panel, mode)
                }
            }
            motion.showPanel(targetView, overlayScrim, panelAnchor, mode)
        }

        if (p == ShellPanel.APP_TARGET_PICKER) renderAppTargetPicker(state)
        if (panelChanged && previousPanel == ShellPanel.APPLICATIONS) hideCatalogKeyboard()
        if (panelChanged && cockpitStarted && !state.windowChangesSuspended && !waitingForDisplayReturn) {
            setPanelEntryFocus(state, targetView)
        }

        dockApps.isSelected = p == ShellPanel.APPLICATIONS || (p == ShellPanel.APP_TARGET_PICKER && state.appTargetFromCatalog)
        dockScene.isSelected = p == ShellPanel.SCENE_PICKER || p == ShellPanel.SCENE_EDITOR || p == ShellPanel.ZONE_ACTIONS
        dockVehicle.isSelected = p == ShellPanel.VEHICLE_CENTER
        dockQuickControls.isSelected = p == ShellPanel.QUICK_CONTROLS || p == ShellPanel.SETTINGS || p == ShellPanel.DIAGNOSTICS
        dockSelectionIndicator.select(
            listOf(dockApps, dockScene, dockVehicle, dockQuickControls).firstOrNull { it.isSelected },
            state.motionMode
        )
        // Scene selection already owns focus, including after its window transaction commits.
        if ((justClosedPanel || justFinishedTransition) && cockpitStarted && !state.isSceneTransitionActive &&
            !state.windowChangesSuspended && !waitingForDisplayReturn
        ) {
            snapBackHandler.postDelayed({
                if (cockpitStarted && cockpitStore.state.activePanel == ShellPanel.NONE &&
                    !cockpitStore.state.windowChangesSuspended && !waitingForDisplayReturn &&
                    cockpitStore.state.transactionGeneration == state.transactionGeneration &&
                    !cockpitStore.state.isSceneTransitionActive && !overlayHost.dockKeysActive
                ) {
                    if (!useVirtualDisplay) {
                        freeformTasks.bringZonesToFront(this, zonesToRefocus(state), state.activeZoneId)
                    } else {
                        // Main screen settled: the knob belongs to the shell
                        // (rotation = tracks), so claim dock key focus here
                        // instead of leaving it to the zone apps.
                        focusMainDisplayForShell()
                        claimDockKeyboard(panelOpener ?: dockVehicle, fromTouch = true)
                    }
                }
            }, 220L)
        }
        syncZoneFrames()
    }


    private fun restoreCockpitScene(sceneId: String, generation: Long) {
        if (useVirtualDisplay) {
            applySceneV3(sceneId, generation, null)
            return
        }
        if (temporaryMusicSceneId == sceneId) {
            applySceneV3(sceneId, generation, null)
            return
        }
        val profile = settings.profile(sceneId)
        val expected = expectedSceneWindows(profile)
        freeformTasks.cancelPendingPlacements()
        veilOverlay.hideAllImmediate()
        cockpitStore.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.APPLYING))
        if (!freeformTasks.areZonesVisible(expected)) {
            freeformTasks.restoreRunningZones(this, expected, cockpitStore.state.activeZoneId)
        }
        cockpitStore.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.VERIFYING))
        awaitSceneWindows(generation, timeoutMs = 1800L, check = { freeformTasks.areZonesVisible(expected) }) { visible ->
            if (visible) updateSceneLayout(profile)
            cockpitStore.dispatch(
                ShellEvent.TransactionUpdated(
                    generation,
                    if (visible) TransactionPhase.COMMITTED else TransactionPhase.DEGRADED,
                    detail = if (visible) null else "scene_restore_visibility_unconfirmed",
                    presentation = if (visible) scenePresentation(profile) else null
                )
            )
            if (!visible) {
                Toast.makeText(this, R.string.scene_recovery_hint, Toast.LENGTH_SHORT).show()
            }
            updateObservedMusicVisibility(immediate = true)
            updateDiagnosticsView()
        }
    }

    private val forwardWidgetTouch = View.OnTouchListener { view, event -> view.dispatchTouchEvent(event) }

    private fun syncZoneFrames() {
        if (useVirtualDisplay) {
            zoneFrameOverlay.hideAll()
            return
        }
        val st = cockpitStore.state
        val panelsOwnInput = st.activePanel != ShellPanel.NONE || overlayHost.panelsVisible
        val keepMusicFrame = st.isSceneTransitionActive && !panelsOwnInput &&
            st.transactionGeneration == openingMusicFrameGeneration
        if (!cockpitStarted || st.windowChangesSuspended || waitingForDisplayReturn ||
            (st.isSceneTransitionActive && !keepMusicFrame &&
                !(st.transactionPhase == TransactionPhase.PREPARING && panelsOwnInput))
        ) {
            zoneFrameOverlay.hideAll()
            return
        }
        zoneFrameOverlay.setFrameDrawingEnabled(!panelsOwnInput)
        zoneFrameOverlay.setGuardsTouchable(!panelsOwnInput && !st.isSceneTransitionActive)
        if (panelsOwnInput) {
            zoneFrameOverlay.syncWidgetTouchTargets()
            return
        }
        val profile = presentedProfile(liveProfile(st.appliedSceneId), st.maximizedZoneId)
        val hasNavZone = profile.zones.any { it.id == "nav" }
        val navPkg = taskController.activePackageForZone("nav")
        zoneFrameOverlay.syncWidgetTouchTargets(
            if (!st.isSceneTransitionActive && musicWidgetExposed && hasNavZone && navPkg != null) {
                mapOf(
                    musicArtwork to ZoneFrameOverlay.WidgetTouchArea(
                        mediaControlDeck.top - musicArtwork.top, musicArtworkGestures
                    ),
                    seekTrack to ZoneFrameOverlay.WidgetTouchArea(seekTrack.height, forwardWidgetTouch),
                    mediaPresentation.console to ZoneFrameOverlay.WidgetTouchArea(
                        mediaPresentation.console.height, forwardWidgetTouch
                    )
                )
            } else emptyMap()
        )
        if (hasNavZone && navPkg != null) {
            val navTarget = if (st.maximizedZoneId == "nav" || st.appliedSceneId == BuiltInProfiles.ID_FOCUS_100) {
                fullContentBounds
            } else {
                navZoneBounds
            }
            zoneFrameOverlay.showForZone("nav", navTarget, cornerRadiusPx = 26f)
        } else {
            zoneFrameOverlay.hideZone("nav")
        }
        val mediaPkg = taskController.activePackageForZone("media")
        val hasMediaZone = profile.zones.any { it.id == "media" && it.content is ContentSpec.AndroidApp }
        if ((keepMusicFrame || hasMediaZone && mediaPkg != null) && mediaZoneBounds.width() >= 540) {
            zoneFrameOverlay.showForZone("media", mediaZoneBounds, cornerRadiusPx = 26f)
        } else {
            zoneFrameOverlay.hideZone("media")
        }
    }

    private val freeformTasks: FreeformTaskController
        get() = taskController as FreeformTaskController

    private inline fun <T> traceScene(section: String, action: () -> T): T {
        Trace.beginSection(section)
        try {
            return action()
        } finally {
            Trace.endSection()
        }
    }

    private fun applyZonePresentation(zoneId: String, maximize: Boolean): CommandProgress {
        val state = cockpitStore.state
        val profile = settings.profile(state.appliedSceneId)
        if (state.isSceneTransitionActive || !cockpitStarted || waitingForDisplayReturn ||
            if (maximize) (profile.zones.size < 2 || profile.zones.none { it.id == zoneId }) &&
                !(zoneId == "nav" && navigationGestureReturn?.sceneId == profile.id)
            else state.maximizedZoneId != zoneId
        ) return CommandProgress.BLOCKED

        val restoredFocus = if (navigationGestureRestoring) {
            navigationGestureReturn?.focusZoneId?.takeIf { id -> profile.zones.any { it.id == id } }
        } else null
        cockpitStore.dispatch(ShellEvent.FocusZone(restoredFocus ?: zoneId))
        val generation = cockpitStore.dispatch(ShellEvent.SelectScene(profile.id)).transactionGeneration
        val command = if (maximize) CockpitCommand.MaximizeZone(zoneId) else CockpitCommand.RestoreZone(zoneId)
        applySceneV3(profile.id, generation, null, command)
        return CommandProgress.EXECUTING
    }

    private fun applySceneV3(
        sceneId: String,
        generation: Long,
        draft: SceneDraft?,
        origin: CockpitCommand? = null
    ) {
        cancelSceneAfterPanel()
        if (!overlayHost.panelsVisible) {
            submitSceneV3(sceneId, generation, draft, origin)
            return
        }
        val apply = object : Runnable {
            override fun run() {
                if (pendingSceneAfterPanel !== this) return
                pendingSceneAfterPanel = null
                if (isCurrentSceneOperation(generation)) submitSceneV3(sceneId, generation, draft, origin)
            }
        }
        pendingSceneAfterPanel = apply
        // Keep the scene executable if another panel interrupts the outgoing animation.
        snapBackHandler.postDelayed(apply, 300L)
    }

    private fun cancelSceneAfterPanel() {
        pendingSceneAfterPanel?.let(snapBackHandler::removeCallbacks)
        pendingSceneAfterPanel = null
    }

    private fun submitSceneV3(
        sceneId: String,
        generation: Long,
        draft: SceneDraft?,
        origin: CockpitCommand?
    ): Unit = traceScene("C207.scene.apply") {
        initialSceneDispatched = true
        val state = cockpitStore.state
        // Gesture history lives only for the gesture-driven Maximize/Restore pair.
        // A manual scene switch (including re-selecting the same scene), ReturnToMusic,
        // or an explicit zone-action maximize/collapse invalidates the snapshot — but
        // only after the new transaction commits, so a failure keeps rollback possible.
        val explicitGestureInvalidation = when (origin) {
            is CockpitCommand.SwitchScene, is CockpitCommand.ReturnToMusic -> true
            is CockpitCommand.MaximizeZone -> !navigationGestureEntering
            is CockpitCommand.RestoreZone -> !navigationGestureRestoring
            else -> false
        }
        if (origin !is CockpitCommand.MaximizeZone && origin !is CockpitCommand.RestoreZone && state.appliedSceneId != sceneId) {
            navigationGestureReturn = null
            navigationGestureRestoring = false
            pendingGestureClearGeneration = null
        } else if (explicitGestureInvalidation) {
            pendingGestureClearGeneration = generation
        }
        val maximizeZone = when (origin) {
            is CockpitCommand.MaximizeZone -> origin.zoneId
            is CockpitCommand.OpenApp -> state.maximizedZoneId
            else -> null
        }
        val retry = origin ?: if (state.returningToMusic) {
            CockpitCommand.ReturnToMusic
        } else {
            CockpitCommand.SwitchScene(sceneId, draft)
        }
        val keepTemporaryMusic = keepsTemporaryMusic(origin, sceneId)
        val configuredProfile = when {
            draft != null -> {
                val content = if (keepTemporaryMusic) draft.content.copy(mediaPackage = "ru.yandex.music")
                    else draft.content
                settings.profile(sceneId, content, draft.primaryPercent)
            }
            origin is CockpitCommand.MaximizeZone || origin is CockpitCommand.RestoreZone -> liveProfile(sceneId)
            else -> settings.profile(sceneId)
        }
        val profile = presentedProfile(configuredProfile, maximizeZone)
        val requestedLayout = layoutSnapshot
        val validation = WorkspaceValidator.validate(profile.zones, requestedLayout.zoneRects(profile))
        if (!validation.valid) {
            cockpitStore.dispatch(ShellEvent.TransactionUpdated(
                generation, TransactionPhase.FAILED, detail = validation.reason, retry = retry
            ))
            Toast.makeText(this, "Недостаточно места для выбранной сцены", Toast.LENGTH_SHORT).show()
            return
        }
        val previousProfile = presentedProfile(liveProfile(settings.activeProfileId), state.maximizedZoneId)
        val coversNativeMedia = previousProfile.zones.any { it.id == "media" && it.content is ContentSpec.MiniMedia } &&
            profile.zones.any { it.id == "media" && it.content is ContentSpec.AndroidApp }
        val openingZoneInPlace = (origin as? CockpitCommand.OpenApp)?.destination
            ?.let { it as? Destination.Zone }?.zoneId?.takeIf { zone ->
                expectedSceneWindows(previousProfile) - zone == expectedSceneWindows(profile) - zone
            }
        freeformTasks.cancelPendingPlacements()
        veilOverlay.hideAllImmediate()
        val applyWindows: (Boolean) -> Unit = { widgetHandoff ->
            if (isCurrentSceneOperation(generation)) {
                if (requestedLayout != layoutSnapshot) {
                    submitSceneV3(sceneId, generation, draft, origin)
                } else {
                    applySceneWindows(
                        generation, draft, origin, profile, previousProfile, maximizeZone, retry,
                        widgetHandoff, openingZoneInPlace
                    )
                }
            }
        }
        if (coversNativeMedia && openingZoneInPlace == null && state.activePanel == ShellPanel.NONE && veilOverlay.showWidgetHandoff(
                "media", musicCompanionPanel, state.motionMode, applyWindows
            )
        ) return
        applyWindows(false)
    }

    private fun applySceneWindows(
        generation: Long,
        draft: SceneDraft?,
        origin: CockpitCommand?,
        profile: WorkspaceProfile,
        previousProfile: WorkspaceProfile,
        maximizeZone: String?,
        retry: CockpitCommand,
        widgetHandoff: Boolean,
        openingZoneInPlace: String?
    ) {
        val requestedLayout = layoutSnapshot
        val temporaryLayout = origin is CockpitCommand.MaximizeZone || origin is CockpitCommand.RestoreZone
        val temporaryApp = (origin as? CockpitCommand.OpenApp)?.temporary == true
        val previousWindows = expectedSceneWindows(previousProfile)
        val configuredWindows = expectedSceneWindows(profile)
        val directZone = openingZoneInPlace?.takeIf { it in configuredWindows }
        val explicitTargetZone = when (origin) {
            is CockpitCommand.OpenApp -> (origin.destination as? Destination.Zone)?.zoneId
            is CockpitCommand.ReturnToMusic -> "media"
            is CockpitCommand.MaximizeZone -> origin.zoneId
            else -> null
        }
        val previousVisible = if (useVirtualDisplay) previousWindows.filterKeys { it in vdHost.visibleZones(previousWindows) } else freeformTasks.visibleSceneWindows(previousWindows)
        val previous = if (directZone != null) previousVisible else previousWindows
        // Temporary cover Music is deliberately excluded from settings.activeZoneApps;
        // treat it as configured-active so explicit launches/restores do not drop it.
        val configuredActiveZones = settings.activeZoneApps +
            if (temporaryMusicSceneId == profile.id) setOf("media") else emptySet()
        val expected = when {
            navigationGestureRestoring && temporaryLayout -> {
                val snapshotted = configuredWindows.filterKeys {
                    it in navigationGestureReturn?.visibleZones.orEmpty()
                }
                // Empty snapshot (nothing verified visible at gesture time): fall back
                // to the full configured layout instead of committing an empty scene.
                snapshotted.ifEmpty { configuredWindows }
            }
            directZone != null -> configuredWindows.filterKeys { it == directZone || it in previous }
            explicitTargetZone != null -> configuredWindows.filterKeys {
                it == explicitTargetZone || it in previousVisible || it in configuredActiveZones
            }
            else -> configuredWindows.filterKeys {
                (it == "nav" && !temporaryLayout) || it in previousVisible || it in configuredActiveZones
            }
        }
        val focusZone = directZone ?: cockpitStore.state.activeZoneId.takeIf { it in expected }
            ?: expected.keys.firstOrNull().orEmpty()
        cockpitStore.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.APPLYING))

        if (useVirtualDisplay) {
            // A configured media app may still remain a native widget. Remove
            // the old snapshot before relayout if no media task is being opened.
            if (widgetHandoff && "media" !in expected) veilOverlay.hideVeilImmediate("media")
            val activities = profile.zones.associate { zone ->
                zone.id to (zone.content as? ContentSpec.AndroidApp)?.activityName
            }
            updateSceneLayout(profile, animateLayout = true)
            workspaceLayerBoundsPost {
                if (!isCurrentSceneOperation(generation)) return@workspaceLayerBoundsPost
                val results = vdHost.applyZones(expected, activities)
                vdHost.awaitPlacement(results, { isCurrentSceneOperation(generation) }) { verified ->
                    // Mirror the freeform finish path: drop the widget-handoff
                    // snapshot once placement is verified instead of leaving
                    // it floating over the new screen until its safety timeout.
                    if (widgetHandoff && verified) {
                        veilOverlay.dismissVeil("media", cockpitStore.state.motionMode)
                    } else if (widgetHandoff) {
                        veilOverlay.hideVeilImmediate("media")
                    }
                    if (verified) {
                        if (!temporaryLayout) {
                            if (draft != null && !temporaryApp) settings = settings.withSceneContent(profile.id, draft.content)
                            val opensTemporaryMusic = temporaryApp &&
                                (origin as? CockpitCommand.OpenApp)?.destination == Destination.Zone("media") &&
                                settings.sceneContent(profile.id).mediaPackage == null
                            if (!keepsTemporaryMusic(origin, profile.id)) {
                                temporaryMusicSceneId = profile.id.takeIf { opensTemporaryMusic }
                            }
                            if (opensTemporaryMusic) {
                                cockpitStore.dispatch(ShellEvent.FocusZone("media"))
                                vdHost.setFocusedZone("media")
                            } else {
                                vdHost.setFocusedZone(cockpitStore.state.activeZoneId)
                            }
                            settings = settings.copy(
                                activeProfileId = profile.id,
                                lastSplitSceneId = profile.id.takeIf(BuiltInProfiles::isSplitScene) ?: settings.lastSplitSceneId,
                                customPrimaryPercent = draft?.primaryPercent?.takeIf { profile.id == BuiltInProfiles.ID_CUSTOM }
                                    ?: settings.customPrimaryPercent,
                                activeZoneApps = if (temporaryMusicSceneId == profile.id) expected.keys - "media" else expected.keys.toSet()
                            )
                            settingsStore.save(settings)
                        }
                        (origin as? CockpitCommand.OpenApp)?.packageName?.let(settingsStore::recordRecentApp)

                        cockpitStore.dispatch(ShellEvent.TransactionUpdated(
                            generation, TransactionPhase.COMMITTED, profile.id,
                            presentation = scenePresentation(profile, maximizeZone)
                        ))
                    } else {
                        updateSceneLayout(previousProfile)
                        val rollbackActivities = previousProfile.zones.associate { zone ->
                            zone.id to (zone.content as? ContentSpec.AndroidApp)?.activityName
                        }
                        val rollback = vdHost.applyZones(previousVisible, rollbackActivities)
                        vdHost.awaitPlacement(rollback, { isCurrentSceneOperation(generation) }) { recovered ->
                            cockpitStore.dispatch(ShellEvent.TransactionUpdated(
                                generation, TransactionPhase.DEGRADED,
                                detail = if (recovered) "vd_launch_failed" else "vd_rollback_failed",
                                retry = retry
                            ))
                            updateObservedMusicVisibility(immediate = true)
                            updateDiagnosticsView()
                            Toast.makeText(this, R.string.scene_recovery_hint, Toast.LENGTH_SHORT).show()
                        }
                        return@awaitPlacement
                    }
                    updateObservedMusicVisibility(immediate = true)
                    updateDiagnosticsView()
                }
            }
            return
        }

        val hostTaskId = taskId
        val batched = traceScene(if (directZone != null) "C207.scene.submitZoneInPlace" else "C207.scene.submitBatch") {
            freeformTasks.submitRunningScene(hostTaskId, expected, focusZone, openFocusOnly = directZone != null)
        }
        var excluded = batched.orEmpty()
        var missing = emptySet<String>()
        fun applySequentially() {
            excluded += traceScene("C207.scene.excluded") { freeformTasks.visibleTasksOutsideScene(expected) }
            if (excluded.isNotEmpty()) traceScene("C207.scene.raiseHost") { bringCockpitTaskToFront() }
            val windowsToOpen = if (directZone != null && excluded.isEmpty() &&
                freeformTasks.canOpenFocusedZone(hostTaskId, expected, focusZone)
            ) expected.filterKeys { it == focusZone } else expected
            val reused = traceScene("C207.scene.restoreWindows") {
                freeformTasks.restoreRunningZones(this, windowsToOpen, focusZone)
            }
            missing = windowsToOpen.keys - reused
            for (zoneId in missing) {
                val (packageName, bounds) = expected.getValue(zoneId)
                val content = profile.zones.first { it.id == zoneId }.content as? ContentSpec.AndroidApp
                val label = curatedApps.firstOrNull { it.packageName == packageName }?.displayLabel
                    ?: if (zoneId == "nav") "Навигатор" else "Музыка"
                if (cockpitStore.state.activePanel == ShellPanel.NONE && (zoneId != "media" || !widgetHandoff)) {
                    veilOverlay.showVeil(zoneId, bounds, label = label, mode = cockpitStore.state.motionMode)
                }
                val musicFromArtwork = zoneId == "media" && openingMusicFrameGeneration == generation
                freeformTasks.placeAppInZone(
                    this, zoneId, packageName, content?.activityName, bounds, animateLaunch = !musicFromArtwork
                ) {
                    if (isCurrentSceneOperation(generation)) {
                        if (!musicFromArtwork || !freeformTasks.areZonesVisible(windowsToOpen)) {
                            freeformTasks.bringZonesToFront(this, windowsToOpen.keys, focusZone)
                        }
                    }
                }
            }
        }

        if (batched == null) applySequentially()
        cockpitStore.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.VERIFYING))
        val check = {
            requestedLayout == layoutSnapshot && freeformTasks.isSceneVisible(hostTaskId, expected, excluded)
        }
        val finish: (Boolean) -> Unit = finish@{ verified ->
            freeformTasks.cancelPendingPlacements()
            val mode = cockpitStore.state.motionMode
            for (zoneId in missing) {
                if (zoneId != "media" || !widgetHandoff) veilOverlay.dismissVeil(zoneId, mode)
            }
            if (widgetHandoff) {
                if (verified) veilOverlay.dismissVeil("media", mode, holdMs = 300L)
                else veilOverlay.hideVeilImmediate("media")
            }
            if (verified) {
                if (!temporaryLayout) {
                    if (draft != null && !temporaryApp) settings = settings.withSceneContent(profile.id, draft.content)
                    val opensTemporaryMusic = temporaryApp &&
                        (origin as? CockpitCommand.OpenApp)?.destination == Destination.Zone("media") &&
                        settings.sceneContent(profile.id).mediaPackage == null
                    if (!keepsTemporaryMusic(origin, profile.id)) {
                        temporaryMusicSceneId = profile.id.takeIf { opensTemporaryMusic }
                    }
                    settings = settings.copy(
                        activeProfileId = profile.id,
                        lastSplitSceneId = profile.id.takeIf(BuiltInProfiles::isSplitScene) ?: settings.lastSplitSceneId,
                        customPrimaryPercent = draft?.primaryPercent?.takeIf { profile.id == BuiltInProfiles.ID_CUSTOM }
                            ?: settings.customPrimaryPercent,
                        // Mirror the VirtualDisplay path: temporary cover Music stays out.
                        activeZoneApps = if (temporaryMusicSceneId == profile.id) expected.keys - "media" else expected.keys.toSet()
                    )
                    settingsStore.save(settings)
                }
                (origin as? CockpitCommand.OpenApp)?.packageName?.let(settingsStore::recordRecentApp)
                updateSceneLayout(profile, animateLayout = true)

                cockpitStore.dispatch(ShellEvent.TransactionUpdated(
                    generation, TransactionPhase.COMMITTED, profile.id,
                    presentation = scenePresentation(profile, maximizeZone)
                ))

            } else {
                val fallback = if (requestedLayout == layoutSnapshot) previous else expectedSceneWindows(previousProfile)
                val rollbackFocus = cockpitStore.state.activeZoneId
                val rollbackExcluded = freeformTasks.submitRunningScene(hostTaskId, fallback, rollbackFocus)
                    ?: freeformTasks.visibleTasksOutsideScene(fallback).also {
                        if (it.isNotEmpty()) bringCockpitTaskToFront()
                        freeformTasks.restoreRunningZones(this, fallback, rollbackFocus)
                    }
                updateSceneLayout(previousProfile)
                awaitSceneWindows(generation, timeoutMs = 460L, check = {
                    freeformTasks.isSceneVisible(hostTaskId, fallback, rollbackExcluded)
                }) { rolledBack ->
                    cockpitStore.dispatch(ShellEvent.TransactionUpdated(
                        generation, TransactionPhase.DEGRADED,
                        detail = if (rolledBack) "scene_window_verification_failed" else "scene_rollback_unconfirmed",
                        retry = retry
                    ))
                    Toast.makeText(this, R.string.scene_recovery_hint, Toast.LENGTH_SHORT).show()
                    updateObservedMusicVisibility(immediate = true)
                    updateDiagnosticsView()
                }
                return@finish
            }
            updateObservedMusicVisibility(immediate = true)
            updateDiagnosticsView()
        }
        if (batched == null) {
            awaitSceneWindows(generation, timeoutMs = 3200L, check, finish)
        } else {
            awaitSceneWindows(generation, timeoutMs = 1200L, check) { verified ->
                if (verified || requestedLayout != layoutSnapshot) {
                    finish(verified)
                } else {
                    freeformTasks.disableSceneBatching()
                    traceScene("C207.scene.batchFallback") { applySequentially() }
                    awaitSceneWindows(generation, timeoutMs = 3200L, check, finish)
                }
            }
        }
    }

    private fun keepsTemporaryMusic(origin: CockpitCommand?, sceneId: String): Boolean =
        temporaryMusicSceneId == sceneId &&
            (origin as? CockpitCommand.OpenApp)?.destination == Destination.Zone("nav") &&
            !musicWidgetExposed

    private fun liveProfile(sceneId: String): WorkspaceProfile {
        if (temporaryMusicSceneId != sceneId) return settings.profile(sceneId)
        return settings.profile(sceneId, settings.sceneContent(sceneId).copy(mediaPackage = "ru.yandex.music"))
    }

    private fun zonesToRefocus(state: ShellStateV3): Set<String> {
        val profile = presentedProfile(liveProfile(state.appliedSceneId), state.maximizedZoneId)
        val windows = expectedSceneWindows(profile)
        val music = windows["media"]
        return if (temporaryMusicSceneId == profile.id && music != null &&
            observeZonePackageVisibility("media", music.first, music.second) == ObservedVisibility.HIDDEN
        ) windows.keys - "media" else windows.keys
    }

    private fun presentedProfile(profile: WorkspaceProfile, maximizedZoneId: String?): WorkspaceProfile {
        val zone = (profile.zones.firstOrNull { it.id == maximizedZoneId }
            ?: if (maximizedZoneId == "nav" && navigationGestureReturn?.sceneId == profile.id) {
                // Scenes without a nav zone (e.g. media_100) reuse this scene's own
                // configured navigator at 100%, not the Focus scene's navigator.
                val navPackage = settings.sceneContent(profile.id).navPackage
                com.c207.drive.core.model.ZoneSpec(
                    id = "nav",
                    fractionPercent = 100,
                    content = ContentSpec.AndroidApp(navPackage)
                )
            } else null)
            ?: return profile
        return profile.copy(zones = listOf(zone.copy(fractionPercent = 100)))
    }

    private fun expectedSceneWindows(profile: WorkspaceProfile): Map<String, Pair<String, Rect>> {
        val packages = profile.zones.associate { zone ->
            zone.id to (zone.content as? ContentSpec.AndroidApp)?.packageName
        }
        return layoutSnapshot.zoneRects(profile).mapNotNull { zone ->
            val packageName = packages[zone.zoneId] ?: return@mapNotNull null
            zone.zoneId to (packageName to Rect(zone.left, zone.top, zone.right, zone.bottom))
        }.toMap()
    }

    private fun activeSceneZonesMayBeAwake(): Boolean =
        cockpitStarted && !cockpitStore.state.windowChangesSuspended && !waitingForDisplayReturn &&
            !cockpitStore.state.accSleeping && !cockpitStore.state.isSceneTransitionActive

    private fun reconcileSceneGeometry(state: ShellStateV3) {
        if (useVirtualDisplay) {
            if (cockpitStarted && !state.windowChangesSuspended && !waitingForDisplayReturn && !state.isSceneTransitionActive) {
                vdHost.hideEmptyZones()
                if (activeSceneZonesMayBeAwake()) {
                    vdHost.reconcileExpectedZonesAwake("reconcile_geometry", true)
                }
            }
            return
        }
        if (!cockpitStarted || state.windowChangesSuspended || waitingForDisplayReturn ||
            state.isSceneTransitionActive || taskController.isOemPriorityActive()
        ) return
        val maximizedZone = state.maximizedZoneId
        val expected = expectedSceneWindows(liveProfile(state.appliedSceneId))
            .filter { (zone, placement) ->
                (maximizedZone == null || maximizedZone == zone) &&
                    taskController.activePackageForZone(zone) == placement.first
            }
            .mapValues { (_, placement) -> if (maximizedZone == null) placement.second else fullContentBounds }
        if (expected.isNotEmpty()) freeformTasks.reconcileDriftedZones(expected)
    }

    private fun updateSceneLayout(profile: WorkspaceProfile, animateLayout: Boolean = false) {
        val contentArea = layoutSnapshot.contentArea()
        fullContentBounds = Rect(contentArea.left, contentArea.top, contentArea.right, contentArea.bottom)
        val zones = layoutSnapshot.zoneRects(profile).associateBy { it.zoneId }
        val nativeViews = mapOf("nav" to leftZonePlaceholder, "media" to musicCompanionPanel, "vehicle" to vehicleZoneCard)
        val mode = if (animateLayout) cockpitStore.state.motionMode else MotionMode.OFF
        for ((id, view) in nativeViews) {
            val zone = zones[id]
            // Only native artwork is transformed. The VD/Freeform belongs to its
            // existing placement transaction and receives its final size once.
            val occupied = if (useVirtualDisplay) vdHost.activePackageForZone(id) != null
                else taskController.activePackageForZone(id) != null
            val wasNativeVisible = !occupied && view.visibility == View.VISIBLE
            val contentViews = when (id) {
                "media" -> listOf(mediaControlDeck, ivModernAlbum)
                else -> (view as ViewGroup).let { group -> (0 until group.childCount).map(group::getChildAt).filter { it.javaClass != View::class.java } }
            }
            val before = if (wasNativeVisible && mode != MotionMode.OFF)
                contentViews.associateWith(motion.layoutMotion::bounds) else emptyMap()
            if (zone == null) {
                if (wasNativeVisible) motion.layoutMotion.fadeRemoved(view, mode, 250L)
                motion.layoutMotion.cancel(view)
                view.visibility = View.GONE
                continue
            }
            val wasVisible = view.visibility == View.VISIBLE
            if (!wasVisible) motion.layoutMotion.discardRemovedCopy(view)
            view.visibility = View.VISIBLE
            val left = zone.left - layoutSnapshot.insetLeft
            val top = zone.top - layoutSnapshot.effectiveInsetTop
            val params = view.layoutParams as FrameLayout.LayoutParams
            val geometryChanged = params.width != zone.widthPx || params.height != zone.heightPx ||
                params.leftMargin != left || params.topMargin != top
            if (geometryChanged) {
                params.width = zone.widthPx
                params.height = zone.heightPx
                params.gravity = Gravity.TOP or Gravity.LEFT
                params.leftMargin = left
                params.topMargin = top
                view.layoutParams = params
            }
            val content = profile.zones.firstOrNull { it.id == id }?.content
            val showNative = content is ContentSpec.MiniMedia || id == "vehicle" || (id == "nav" && !occupied)
            if (geometryChanged || !wasVisible) {
                // Keep the frame and full-bleed background at the final bounds,
                // so a shrinking Navigation VD never exposes an empty strip.
                for (child in contentViews) {
                    if (showNative && child.visibility == View.VISIBLE)
                        motion.layoutMotion.move(
                            child, before[child], mode, 320L,
                            resize = id != "media" || child !== mediaControlDeck,
                            maxTranslationPx = if (child === mediaControlDeck) 20f else Float.POSITIVE_INFINITY
                        )
                    else motion.layoutMotion.cancel(child)
                }
                if (showNative && id == "media" && !wasVisible) motion.revealContent(musicArtwork, mode, 180L)
            }
            when (id) {
                "nav" -> navZoneBounds = Rect(zone.left, zone.top, zone.right, zone.bottom)
                "media" -> mediaZoneBounds = Rect(zone.left, zone.top, zone.right, zone.bottom)
            }
        }
        if (profile.zones.any { it.content is ContentSpec.MiniMedia }) latestMedia?.let(::renderNativeMedia)
        val navPackage = (profile.zones.firstOrNull { it.id == "nav" }?.content as? ContentSpec.AndroidApp)?.packageName
        if (navigatorForStandby != navPackage) {
            navigatorForStandby = navPackage
            val label = navPackage?.let(::studioAppName)?.takeUnless { it == navPackage }
            launchNavigatorButton.text = if (label != null) getString(R.string.navigation_standby_open_app, label)
                else getString(R.string.navigation_standby_open)
        }
        renderDockScene(profile)
    }

    private fun renderDockScene(profile: WorkspaceProfile) {
        val key = profile.zones.map { it.id to it.fractionPercent }
        if (renderedDockSceneKey != key) {
            val mode = if (renderedDockSceneKey == null) MotionMode.OFF else cockpitStore.state.motionMode
            renderedDockSceneKey = key
            val icon = when (profile.zones.singleOrNull()?.id) {
                "nav" -> getDrawable(R.drawable.ic_map)
                "media" -> getDrawable(R.drawable.ic_music_note)
                "vehicle" -> getDrawable(R.drawable.ic_c207_coupe)
                else -> SceneLayoutDrawable(profile.zones.map { it.fractionPercent }, getColor(R.color.text_primary))
            }
            motion.transitionIcon(dockSceneIcon, icon, mode)
        }
        dockScene.stateDescription = profile.title
    }
    private fun bringCockpitTaskToFront() {
        val activityManager = getSystemService(ActivityManager::class.java) ?: return
        runCatching { activityManager.moveTaskToFront(taskId, 0) }
    }

    private fun isCurrentSceneOperation(generation: Long): Boolean {
        val state = cockpitStore.state
        return cockpitStarted && !state.windowChangesSuspended && !waitingForDisplayReturn && state.isSceneTransitionActive &&
            state.transactionGeneration == generation
    }

    private fun awaitSceneWindows(
        generation: Long,
        timeoutMs: Long,
        check: () -> Boolean,
        onResult: (Boolean) -> Unit
    ) {
        val deadline = android.os.SystemClock.uptimeMillis() + timeoutMs
        val verify = object : Runnable {
            override fun run() {
                if (!isCurrentSceneOperation(generation)) return
                val verified = traceScene("C207.scene.verify", check)
                if (verified || android.os.SystemClock.uptimeMillis() >= deadline) {
                    traceScene("C207.scene.publish") { onResult(verified) }
                } else {
                    snapBackHandler.postDelayed(this, 120L)
                }
            }
        }
        snapBackHandler.post(verify)
    }

    private fun applyThemeAndLabels() {
        btnToggleStartup.text = if (settings.startupMode == StartupMode.DASHBOARD) "Старт: последняя сцена" else "Старт: 70/30"
        btnToggleAccent.text = when (settings.accentTheme) {
            AccentTheme.NTG_AMBER -> if (settings.cockpitTheme == CockpitTheme.MODERN) "Акцент · Шампань" else "Акцент: Янтарь NTG"
            AccentTheme.AMG_ICE -> "Акцент: Лёд AMG"
            AccentTheme.POLAR_WHITE -> "Акцент: Белый"
        }
        btnToggleWindowHost.text = if (useVirtualDisplay) "Окна: VirtualDisplay" else "Окна: Freeform"
        btnToggleVdDpi.text = "VD DPI: ${settings.vdDpi}"
        btnToggleWifiAdbAuto.text = if (settings.wifiAdbAutoStart) "Авто Wi-Fi ADB: вкл" else "Авто Wi-Fi ADB: выкл"
        btnToggleAccRestore.text = if (settings.autoRestoreAfterAcc) "После ACC: восстановить" else "После ACC: не трогать"
        updateDebugButtons()
        updateWifiAdbLabel()
        btnToggleSpeedSource.text = when (settings.speedSource) {
            SpeedSource.AUTO_CAN_GPS -> "Скорость: CAN + GPS"
            SpeedSource.GPS_ONLY -> "Скорость: GPS"
            SpeedSource.HIDDEN -> "Скорость: Скрыта"
        }
        btnToggleWheelArtwork.text = if (settings.showSteeringArtwork) "Поворот колёс: вкл (${settings.steeringThresholdDeg}°)" else "Поворот колёс: выкл"
        if (::btnBlinkerSpeed.isInitialized) {
            val hz = 500f / settings.blinkerHalfPeriodMs.coerceAtLeast(1)
            btnBlinkerSpeed.text = "Поворотники: %.1f Гц (%d мс)".format(hz, settings.blinkerHalfPeriodMs)
        }
        if (::btnSteeringThreshold.isInitialized) btnSteeringThreshold.text = "Порог поворота руля: ${settings.steeringThresholdDeg}°"
        renderBlinker()
        updateTopBarHeightLabel()
        val color = themeEngine.apply(settings.cockpitTheme, settings.cockpitAppearance, settings.accentTheme)
        updateMediaArtworkPresentation()
        motion.modernTheme = settings.cockpitTheme == CockpitTheme.MODERN
        dockSelectionIndicator.configure(motion.modernTheme, color, settings.motionMode)
        vdHost.borderAnimations = cockpitStore.state.motionMode != MotionMode.OFF
        overlayHost.setWorkspaceDockAlignment(motion.modernTheme, layoutSnapshot)
        tvDockEmblem.setTextColor(color)
        vTopAccentBar.setBackgroundColor(color)
        if (settings.cockpitTheme == CockpitTheme.CLASSIC) vTopBarAmberLine.setBackgroundColor(color)
        zoneFrameOverlay.useModernTrim(
            (settings.cockpitTheme == CockpitTheme.MODERN).takeIf { it }?.let { color }
        )
        val vdBorder = if (settings.cockpitTheme == CockpitTheme.MODERN) {
            (color and 0x00FFFFFF) or 0x66000000
        } else {
            (color and 0x00FFFFFF) or 0x44000000
        }
        vdHost.setBorderStyle(vdBorder, radiusPx = 26f, strokePx = 2)
        val accentTint = android.content.res.ColorStateList.valueOf(color)
        seekQuickBrightness.progressTintList = accentTint
        seekQuickBrightness.thumbTintList = accentTint
        seekZoneRatio.progressTintList = accentTint
        seekZoneRatio.thumbTintList = accentTint
        sportCockpitGauge.motionMode = settings.motionMode
        carTelemetryOverlay.motionMode = settings.motionMode
        pbClimateFan.progressTintList = accentTint
        pbZone3ClimFan.progressTintList = accentTint
        val isLight = settings.cockpitAppearance == CockpitAppearance.DAY
        sportCockpitGauge.setPalette(
            track = if (isLight) 0x26000000 else 0x3CFFFFFF,
            accent = color,
            primary = if (isLight) 0xFF14181F.toInt() else 0xFFFFFFFF.toInt(),
            secondary = if (isLight) 0x9914181F.toInt() else 0xAAFFFFFF.toInt()
        )
        carTelemetryOverlay.setPalette(
            accent = color,
            primary = if (isLight) 0xFF14181F.toInt() else 0xFFF1EEE8.toInt(),
            secondary = if (isLight) 0x9914181F.toInt() else 0xFFB5B0A6.toInt()
        )
        mediaPresentation.applyTheme(settings.cockpitTheme == CockpitTheme.MODERN, color)
        mediaPresentation.updateDuration(renderedNativeMedia?.durationMs ?: 0L)
    }

    private fun updateTopBarHeightLabel() {
        tvSettingsTopBarHeight.text = getString(
            R.string.top_command_bar_height_label, layoutSnapshot.topCommandBarBounds().height
        )
    }

    private fun applyStatusBarMode() {
        val controller = window.insetsController ?: return
        // Always keep system status bar visible on ZXW Android 14 so freeform child tasks
        // do not toggle visibility on focus changes.
        controller.show(WindowInsets.Type.statusBars())
    }

    private fun renderMedia(state: MediaUiState) {
        val previous = latestMedia
        latestMedia = state
        if (previous == state) return
        if (demoActive && (previous == null || previous.cover !== state.cover || previous.title != state.title ||
                previous.subtitle != state.subtitle || previous.activePackage != state.activePackage)
        ) stopArtworkDemo()
        if (musicWidgetExposed && !demoActive) renderNativeMedia(state)
        // Same artwork-pending rule as the main widget: keep the old dock cover
        // until the new track publishes its artwork instead of flashing the note.
        val artworkPending = previous?.cover != null && state.cover == null &&
            state.activePackage != null && state.activePackage == previous.activePackage
        if (!artworkPending && (previous == null || previous.cover !== state.cover)) {
            val oldDockCover = motion.artworkTarget(ivDockCover)
            val artwork = state.cover
            if (artwork != null) {
                ivDockCover.setImageBitmap(artwork)
            } else {
                ivDockCover.setImageResource(R.drawable.ic_music_note)
            }
            val dockMode = if (renderedContextSurface === dockMediaPill && previous?.cover != null && artwork != null) {
                cockpitStore.state.motionMode
            } else MotionMode.OFF
            motion.transitionArtwork(ivDockCover, oldDockCover, dockMode, move = false)
        }
        if (previous?.isPlaying != state.isPlaying) {
            motion.flipIcon(btnDockPlayPause, getDrawable(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                if (previous == null) MotionMode.OFF else cockpitStore.state.motionMode)
            btnDockPlayPause.contentDescription = if (state.isPlaying) "Пауза" else "Воспроизвести"
        }
        val thirdPartyActive = state.isPlaying && !state.activePackage.isNullOrBlank() && state.activePackage != packageName
        // Track transitions regardless of the broadcast flag so enabling it later
        // (e.g. via import) resyncs from the real state instead of a stale value.
        val thirdPartyChanged = thirdPartyActive != lastThirdPartyMediaActive
        lastThirdPartyMediaActive = thirdPartyActive
        if (thirdPartyChanged && settings.thirdPartyMediaBroadcast) {
            eventBridge.notifyThirdPartyMediaActive(thirdPartyActive)
        }
        cockpitStore.dispatch(ShellEvent.MediaPlaybackChanged(state.isPlaying, state.title, state.subtitle))
    }

    private fun updateMediaArtworkPresentation() {
        val modern = settings.cockpitTheme == CockpitTheme.MODERN
        val cover = renderedNativeMedia?.cover
        val background = cover.takeIf { settings.musicArtworkBackground }
        val blurred = background != null && settings.blurMusicArtwork
        ivMediaBackgroundTexture.visibility = if (settings.musicBackgroundTexture) View.VISIBLE else View.GONE
        if (settings.musicBackgroundTexture) ivMediaBackgroundTexture.alpha = if (background != null) 0.32f else 1f
        if (backdropSource !== background || backdropBlurred != blurred) {
            backdropSource = background
            backdropBlurred = blurred
            motion.forgetArtworkTransition(ivCover)
            ivCover.setImageBitmap(if (blurred && background != null) blurAlbumBackdrop(background) else background)
        }
        val showCenter = cover != null && settings.showCenteredMusicArtwork
        ivModernAlbum.visibility = if (showCenter) View.VISIBLE else View.GONE
        ivCover.visibility = if (background != null) View.VISIBLE else View.INVISIBLE
        ivMediaPlaceholder.visibility = if (background != null || showCenter) View.INVISIBLE else View.VISIBLE
        mediaPresentation.centerArtwork(showCenter || ivMediaPlaceholder.visibility == View.VISIBLE)
        val backdropAlpha = if (modern && showCenter) 0.38f else 1f
        if (kotlin.math.abs(ivCover.alpha - backdropAlpha) > 0.01f) {
            ivCover.animate().cancel()
            ivCover.alpha = backdropAlpha
        }
    }

    private var deferredMedia: MediaUiState? = null

    /**
     * Track changes often arrive as metadata WITHOUT artwork first; drawing that
     * state flashes the placeholder mid-animation. Hold the previous cover (and
     * its texts) until the artwork arrives, falling back after a short timeout.
     */
    private val mediaCoverTimeout = Runnable {
        val pending = deferredMedia ?: return@Runnable
        deferredMedia = null
        if (!isDestroyed) renderNativeMedia(pending, instant = true)
    }

    private fun renderNativeMedia(state: MediaUiState, instant: Boolean = false) {
        val previous = renderedNativeMedia
        if (previous == state) return
        if (!instant && state.cover == null && previous?.cover != null &&
            state.activePackage != null && state.activePackage == previous.activePackage
        ) {
            val firstPending = deferredMedia == null
            deferredMedia = state
            if (firstPending) snapBackHandler.postDelayed(mediaCoverTimeout, 1600L)
            return
        }
        deferredMedia = null
        snapBackHandler.removeCallbacks(mediaCoverTimeout)
        renderedNativeMedia = state
        musicPreviewCallback?.invoke()
        val mode = cockpitStore.state.motionMode
        // The manual motion setting applies to every animation.
        val artworkMode = if (instant) MotionMode.OFF else cockpitStore.state.motionMode
        val textMode = if (previous == null) MotionMode.OFF else artworkMode
        val textDuration = settings.artworkTransitionMs.toLong().coerceIn(500L, 5000L)
        if (previous?.title != state.title) motion.transitionMediaText(tvTitle, state.title, textMode, textDuration)
        if (previous?.subtitle != state.subtitle) motion.transitionMediaText(tvArtist, state.subtitle, textMode, textDuration)
        if (previous == null || previous.cover !== state.cover) {
            motion.layoutMotion.cancel(ivModernAlbum)
            val oldAlbum = motion.artworkTarget(ivModernAlbum)
            val oldBackground = motion.artworkTarget(ivCover)
            val interruptedBackdrop = if (artworkMode == MotionMode.FULL && !settings.blurMusicArtwork &&
                !settings.showCenteredMusicArtwork && ivCover.isShown) motion.backdropSnapshot(ivCover) else null
            val oldBackgroundBitmap = interruptedBackdrop ?: (oldBackground as? android.graphics.drawable.BitmapDrawable)?.bitmap
            ivModernAlbum.setImageBitmap(state.cover)
            updateMediaArtworkPresentation()
            val centered = ivModernAlbum.isShown
            val newCover = state.cover
            if (newCover == null) softArtworkCache = null
            if (!centered && artworkMode == MotionMode.FULL && !settings.blurMusicArtwork &&
                ivCover.isShown && oldBackgroundBitmap != null && newCover != null
            ) {
                // Owner configuration (full-bleed cover, no permanent blur): the
                // dedicated choreography on the backdrop layer.
                val oldSoft = softArtworkCache?.takeIf { it.first === oldBackgroundBitmap }?.second
                    ?: blurAlbumBackdrop(oldBackgroundBitmap)
                val newSoft = blurAlbumBackdrop(newCover)
                softArtworkCache = newCover to newSoft
                motion.transitionBackdropArtwork(
                    ivCover, oldBackgroundBitmap, oldSoft, newCover, newSoft, artworkMode,
                    durationMs = textDuration
                )
            } else {
                val softFocus = if (artworkMode == MotionMode.FULL &&
                    ((centered && oldAlbum != null) ||
                        (!centered && ivCover.isShown && oldBackground != null && !settings.blurMusicArtwork))
                ) newCover?.let(::blurAlbumBackdrop) else null
                motion.transitionArtwork(ivModernAlbum, oldAlbum, artworkMode, move = true, softFocus = softFocus.takeIf { centered }, totalMs = textDuration)
                motion.transitionArtwork(ivCover, oldBackground, artworkMode, move = false, softFocus = softFocus.takeUnless { centered }, totalMs = textDuration)
            }
        }
        if (previous == null || previous.activePackage != state.activePackage) {
            val enabled = state.activePackage != null
            btnPlayPause.isEnabled = true
            for (id in listOf(R.id.btnPrev, R.id.btnNext)) {
                findViewById<View>(id).apply {
                    isEnabled = enabled
                    alpha = if (enabled) 1f else 0.38f
                }
            }
        }
        if (previous == null || previous.durationMs != state.durationMs) {
            mediaPresentation.updateDuration(state.durationMs)
        }
        if (previous?.progressPermille != state.progressPermille) seekTrack.progress = state.progressPermille
        if (previous?.elapsedLabel != state.elapsedLabel) tvElapsed.text = state.elapsedLabel
        if (previous?.durationLabel != state.durationLabel) tvDuration.text = state.durationLabel
        if (previous?.isPlaying != state.isPlaying) {
            motion.flipIcon(btnPlayPause, getDrawable(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                if (previous == null || instant) MotionMode.OFF else mode)
            btnPlayPause.contentDescription = if (state.isPlaying) "Пауза" else "Воспроизвести"
        }
        if (previous?.hasLike != state.hasLike) motion.animateVisibility(btnLike, state.hasLike, mode)
        if (previous?.hasDislike != state.hasDislike) motion.animateVisibility(btnDislike, state.hasDislike, mode)
        // Filled accent = the track is already liked/disliked on the service side.
        if (previous?.likeSelected != state.likeSelected || previous.hasLike != state.hasLike) {
            updateReactionButton(btnLike, state.likeSelected, "Нравится", "Уже нравится")
        }
        if (previous?.dislikeSelected != state.dislikeSelected || previous.hasDislike != state.hasDislike) {
            updateReactionButton(btnDislike, state.dislikeSelected, "Не нравится", "Уже не нравится")
        }
    }

    private fun updateReactionButton(view: ImageButton, selected: Boolean, idleLabel: String, selectedLabel: String) {
        view.alpha = if (selected) 1f else 0.62f
        view.imageTintList = if (selected) {
            android.content.res.ColorStateList.valueOf(themeEngine.styledColor("accent", getColor(R.color.accent_amber)))
        } else null
        view.contentDescription = if (selected) selectedLabel else idleLabel
    }

    private var demoGeneration = 0L
    private var demoActive = false

    /** Visual QA uses the normal widget renderer and restores live media state. */
    private fun runArtworkMotionDemo() {
        stopArtworkDemo()
        val generation = ++demoGeneration
        commandRouter.dispatch(CockpitCommand.ClosePanels)
        snapBackHandler.postDelayed({
            if (generation == demoGeneration && !isDestroyed && cockpitStarted) startArtworkMotionDemo(generation)
        }, 380L)
    }

    private fun startArtworkMotionDemo(generation: Long) {
        if (!musicWidgetExposed) {
            Toast.makeText(this, "Откройте сцену с музыкальным виджетом", Toast.LENGTH_SHORT).show()
            return
        }
        fun cover(hue: Float): Bitmap {
            val size = 800
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            paint.shader = android.graphics.LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.65f, 0.85f)),
                android.graphics.Color.HSVToColor(floatArrayOf((hue + 70f) % 360f, 0.75f, 0.30f)),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawColor(android.graphics.Color.BLACK)
            canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
            paint.shader = null
            paint.color = 0xFFE9D9B6.toInt()
            paint.style = android.graphics.Paint.Style.STROKE
            paint.strokeWidth = 3f
            for (radius in 60..360 step 30) canvas.drawCircle(400f, 400f, radius.toFloat(), paint)
            paint.style = android.graphics.Paint.Style.FILL
            paint.textSize = 82f
            canvas.drawText("E COUPÉ", 190f, 420f, paint)
            return bitmap
        }
        demoActive = true
        val live = latestMedia ?: MediaUiState()
        val first = live.copy(cover = cover(25f), title = "Демо · Amber", subtitle = "E Coupé")
        val second = live.copy(cover = cover(205f), title = "Демо · Blue", subtitle = "E Coupé")
        renderNativeMedia(first, instant = true)
        snapBackHandler.postDelayed({
            if (generation == demoGeneration && demoActive && !isDestroyed && musicWidgetExposed) {
                renderNativeMedia(second)
            } else if (generation == demoGeneration) stopArtworkDemo()
        }, 350L)
        snapBackHandler.postDelayed({
            if (generation == demoGeneration) stopArtworkDemo()
        }, 350L + settings.artworkTransitionMs + 900L)
    }

    private fun stopArtworkDemo() {
        demoGeneration++
        if (!demoActive) return
        demoActive = false
        renderNativeMedia(latestMedia ?: MediaUiState(), instant = true)
    }
    private fun updateClimateText(view: TextView, text: String) {
        if (view.text == text) return
        view.text = text
        motion.revealContent(view, cockpitStore.state.motionMode, 130L)
    }

    private fun renderBlinker(nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        if (isDestroyed || !::vehicleArtworkRenderer.isInitialized) return
        val st = lastRenderedStatus
        val eligible = cockpitResumed && !cockpitStore.state.windowChangesSuspended && !cockpitStore.state.accSleeping
        val fresh = ::telemetryController.isInitialized && ::cockpitStore.isInitialized &&
            telemetryController.isTurnSignalSourceFresh(nowMs)
        val frame = blinkerAnimator.update(st.leftTurn == true, st.rightTurn == true, fresh, eligible, nowMs, settings.blinkerHalfPeriodMs.toLong())
        snapBackHandler.removeCallbacks(blinkerTickRunnable)
        frame.nextToggleInMs?.let { snapBackHandler.postDelayed(blinkerTickRunnable, it) }
        vehicleArtworkRenderer.update(st.copy(leftTurn = frame.visualLeft, rightTurn = frame.visualRight),
            settings.showSteeringArtwork, settings.steeringThresholdDeg)
    }

    private fun stopBlinker() {
        snapBackHandler.removeCallbacks(blinkerTickRunnable)
        val frame = blinkerAnimator.stop()
        if (!isDestroyed && ::vehicleArtworkRenderer.isInitialized) {
            val st = lastRenderedStatus
            vehicleArtworkRenderer.update(st.copy(leftTurn = frame.visualLeft, rightTurn = frame.visualRight),
                settings.showSteeringArtwork, settings.steeringThresholdDeg)
        }
    }

    private fun renderVehicleState(state: VehicleState) {
        if (::boardJournalOverlay.isInitialized) boardJournalOverlay.updateLiveState(state, rawFrameCache)
        latestVehicleState = state
        publishDebugSnapshot(state)
        val status = VehicleStatus.from(state, android.os.SystemClock.elapsedRealtime())
        val shownSpeed = status.displaySpeed
        val outsideStr = status.outsideTempC?.let { "%.1f °C".format(it) }
        // The selector rests in P when no gear frame has arrived yet.
        val gearTxtShort = status.gearLabel ?: "P"
        val factoryClimate = status.climate?.takeIf { it.hasVerifiedReading() }
        val climate = ClimateComposer.compose(
            ClimateCanInput(
                status.climateDirCode, status.climatePassengerDirCode, status.climateAutoCan1,
                status.frontDefrost, status.climateZoneSplit, status.climateTempDriverC,
                status.climateTempPassengerC, status.climateFanAutoCan1, status.climateFanLevelCan1
            ),
            factoryClimate
        )
        // Event-driven CAN goes quiet while parked, so last known values stay
        // visible with a stale marker instead of blinking out after 2.5s.
        val shownRpm = status.displayRpm
        val hasTelemetry = shownSpeed != null || shownRpm != null || status.coolantTempC != null || status.oilTempC != null || status.gearboxTempC != null ||
            status.outsideTempC != null || status.batteryVoltage != null || status.fuelPercent != null || status.rangeKm != null
        val hasAnyCarData = status.hasCarReadings || hasTelemetry

        // Zone 3 (50/25/25): show clean empty state when no real telemetry exists; zero fake "--" clutter.
        zone3GearContainer.visibility = View.GONE
        tvZone3Gear.text = gearTxtShort
        zone3TelemetryContainer.visibility = View.GONE
        motion.toggleNative(tvZone3EmptyStatus, !hasAnyCarData, cockpitStore.state.motionMode, 150L)
        // Grey only after the 2-minute hold expires: a stable idle reading stays
        // white, a value unconfirmed for minutes dims without disappearing.
        tvZone3Speed.text = shownSpeed?.toString() ?: "—"
        tvZone3Speed.alpha = if (status.speedMuted) 0.55f else 1f
        tvZone3Rpm.text = shownRpm?.toString() ?: "—"
        tvZone3Rpm.alpha = if (status.rpmMuted) 0.55f else 1f
        fun configurePair(left: TextView, right: TextView, leftPresent: Boolean, rightPresent: Boolean, animateCells: Boolean = false) {
            val leftCell = left.parent as View
            val rightCell = right.parent as View
            val row = leftCell.parent as LinearLayout
            val mode = if (animateCells && zone3TelemetryContainer.isShown) cockpitStore.state.motionMode else MotionMode.OFF
            val changed = (leftCell.visibility == View.VISIBLE) != leftPresent || (rightCell.visibility == View.VISIBLE) != rightPresent
            val before = if (changed) listOf(leftCell, rightCell).associateWith(motion.layoutMotion::bounds) else emptyMap()
            leftCell.visibility = if (leftPresent) View.VISIBLE else View.GONE
            rightCell.visibility = if (rightPresent) View.VISIBLE else View.GONE
            row.getChildAt(1).visibility = if (leftPresent && rightPresent) View.VISIBLE else View.GONE
            row.visibility = if (leftPresent || rightPresent) View.VISIBLE else View.GONE
            if (changed) for (cell in listOf(leftCell, rightCell)) {
                if (cell.visibility == View.VISIBLE) motion.layoutMotion.move(cell, before[cell], mode, 160L, resize = false)
                else motion.layoutMotion.cancel(cell)
            }
        }
        val temps = com.c207.drive.ui.TemperatureStripFormatter.values(
            status.coolantTempC, status.oilTempC, status.gearboxTempC, status.outsideTempC
        )
        val power = listOfNotNull(status.batteryVoltage?.let { "%.1fВ".format(it) }, status.fuelPercent?.let { "$it%" }, status.rangeKm?.let { RangeFormatter.label(it, status.rangeKmIsEstimate) })
        tvZone3Temps.text = temps.joinToString("  /  ")
        tvZone3Temps.alpha = if (status.outsideMuted && status.coolantTempC == null && status.oilTempC == null) 0.55f else 1f
        tvZone3Power.text = power.joinToString("  /  ")
        ((tvZone3Temps.parent as LinearLayout).getChildAt(0) as TextView).text =
            com.c207.drive.ui.TemperatureStripFormatter.header(
                status.coolantTempC, status.oilTempC, status.gearboxTempC, status.outsideTempC
            )
        ((tvZone3Power.parent as LinearLayout).getChildAt(0) as TextView).text = listOfNotNull(
            "АКБ".takeIf { status.batteryVoltage != null },
            "БАК".takeIf { status.fuelPercent != null },
            "ЗАПАС".takeIf { status.rangeKm != null }
        ).joinToString(" / ")
        configurePair(tvZone3Speed, tvZone3Rpm, shownSpeed != null, shownRpm != null)
        configurePair(tvZone3Temps, tvZone3Power, temps.isNotEmpty(), power.isNotEmpty(), animateCells = true)
        val telemetryLayout = zone3TelemetryContainer as LinearLayout
        if (telemetryLayout.childCount == 3) {
            telemetryLayout.getChildAt(1).visibility = if (
                telemetryLayout.getChildAt(0).visibility == View.VISIBLE && telemetryLayout.getChildAt(2).visibility == View.VISIBLE
            ) View.VISIBLE else View.GONE
        }
        // Climate strip slides in/out instead of popping in a single frame.
        motion.animateVisibility(
            zone3ClimateContainer,
            climate.available,
            cockpitStore.state.motionMode
        )
        if (climate.available) {
            updateClimateText(tvZone3ClimL, ClimateComposer.tempLabel(climate.driverTemp))
            updateClimateText(tvZone3ClimR, ClimateComposer.tempLabel(climate.passengerTemp))
            tvZone3ClimStatus.text = listOfNotNull(
                ClimateComposer.airflowLabel(climate),
                ClimateComposer.modeFlags(climate).joinToString(" · ").takeIf { it.isNotEmpty() }
            ).joinToString(" · ").ifEmpty { climate.fanLevel?.let { "ВЕНТ. $it" } ?: "" }
            pbZone3ClimFan.progress = (climate.fanLevel ?: 0).coerceIn(0, ClimateComposer.FAN_LEVEL_MAX)
        }
        // Compact sculpted semantic status pills (active bronze / warning amber / danger red).
        val statusSlots = VehicleStatusChips.build(status).map { it.label to it.level }
        val badges = statusSlots.joinToString("  ·  ") { it.first }
        tvZone3CanStatus.text = badges
        tvVehicleBadges.text = badges

        // Feed the new Mini Performance Cockpit + Context-Adaptive Home Widget
        if (::miniCockpitWidget.isInitialized) {
            miniCockpitWidget.motionMode = cockpitStore.state.motionMode
            val topAlert = when {
                status.driverDoorOpen == true -> "ВОД. ДВЕРЬ" to 3
                status.passengerDoorOpen == true -> "ПАСС. ДВЕРЬ" to 3
                status.trunkOpen == true -> "БАГАЖНИК" to 3
                status.hoodOpen == true -> "КАПОТ" to 3
                status.seatbeltAlert == true -> "РЕМЕНЬ" to 2
                status.passengerSeatbeltAlert == true -> "РЕМЕНЬ ПАСС." to 2
                status.holdActive == true -> "HOLD" to 2
                status.outsideTempC != null && status.outsideTempC <= 3f -> "РИСК ЛЬДА" to 2
                status.parkGear == true -> "РУЧНИК" to 1
                else -> null
            }
            miniCockpitWidget.updateState(
                com.c207.drive.ui.MiniCockpitWidgetView.State(
                    speedKmh = shownSpeed,
                    rpm = shownRpm,
                    gear = status.gearLabel ?: "—",
                    coolantC = status.coolantTempC,
                    outsideTempC = status.outsideTempC,
                    batteryV = status.batteryVoltage,
                    fuelPct = status.fuelPercent,
                    rangeKm = status.rangeKm,
                    isParked = status.gearLabel == "P",
                    isFrost = status.outsideTempC != null && status.outsideTempC <= 3f,
                    alertText = topAlert?.first,
                    alertLevel = topAlert?.second ?: 0,
                    rangeEstimated = status.rangeKmIsEstimate
                )
            )
        }
        if (::tvZone3TripFooter.isInitialized) {
            val odoStr = status.odometerKm?.let { "%,.0f км".format(java.util.Locale.US, it).replace(',', ' ') }
            val current = if (::boardJournalService.isInitialized) boardJournalService.currentSnapshot().currentTrip else null
            val tripStr = current?.distanceKm?.let { "%.1f км".format(java.util.Locale.US, it) }
            val l100Str = current?.avgL100?.let { "~%.1f л/100".format(java.util.Locale.US, it) }
            val parts = listOfNotNull(odoStr, tripStr?.let { "Поездка $it" }, l100Str)
            tvZone3TripFooter.text = if (parts.isNotEmpty()) "${parts.joinToString("  ·  ")}   ▸" else "БОРТЖУРНАЛ   ▸"
        }
        val heroStatusSlots = statusSlots.filterNot { it.first.startsWith("Руль ") || it.first.startsWith("Газ ") }
        val pillKey = heroStatusSlots.joinToString("|") { "${it.first}:${it.second}" }
        if (pillKey != lastVehiclePillKey) {
            lastVehiclePillKey = pillKey
            vehiclePillRow.removeAllViews()
            for ((idx, slot) in heroStatusSlots.withIndex()) {
                val (label, level) = slot
                val (bgRes, textColor) = when (level) {
                    3 -> R.drawable.bg_ecoupe_status_danger to getColor(R.color.ecoupe_status_danger)
                    2 -> R.drawable.bg_ecoupe_status_warning to getColor(R.color.ecoupe_status_warning)
                    else -> R.drawable.bg_ecoupe_status_active to getColor(R.color.ecoupe_accent_primary)
                }
                val chip = TextView(this).apply {
                    text = label
                    gravity = android.view.Gravity.CENTER
                    maxLines = 1
                    setTextColor(textColor)
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 20f)
                    fontFeatureSettings = "tnum"
                    includeFontPadding = false
                    letterSpacing = 0.02f
                    setPadding(22, 10, 22, 10)
                    setBackgroundResource(bgRes)
                }
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (idx > 0) marginStart = 12 }
                vehiclePillRow.addView(chip, lp)
            }
        }
        lastRenderedStatus = status
        renderBlinker(android.os.SystemClock.elapsedRealtime())
        carTelemetryOverlay.update(status)

        val metricMode = if (vehicleCenterPanel.isShown) cockpitStore.state.motionMode else MotionMode.OFF
        motion.toggleNative(carTelemetryOverlay, status.steeringAngleDeg != null, metricMode, 180L)
        tvOutsideUnderTitle.text = "За бортом ${outsideStr ?: "—"}"
        tvOutsideUnderTitle.alpha = if (status.outsideMuted) 0.55f else 1f

        val odoText = status.odometerKm?.let { km ->
            val whole = kotlin.math.round(km).toLong()
            "%,d км".format(java.util.Locale.US, whole).replace(',', ' ')
        }
        val tripParts = listOfNotNull(
            odoText,
            status.tripDistanceKm?.takeIf { it >= 0.1f }?.let { "поездка %.1f км".format(java.util.Locale.US, it) },
            status.avgConsumptionL100?.let { "%.1f л/100".format(java.util.Locale.US, it) }
        )
        when {
            !hasAnyCarData -> {
                tvVehicleStatus.text = "Нет данных автомобиля"
                motion.toggleNative(tvVehicleStatus, true, metricMode, 150L)
            }
            tripParts.isNotEmpty() -> {
                tvVehicleStatus.text = tripParts.joinToString("  ·  ")
                motion.toggleNative(tvVehicleStatus, true, metricMode, 150L)
            }
            else -> {
                motion.toggleNative(tvVehicleStatus, false, metricMode, 150L)
            }
        }
        motion.toggleNative(vehicleCenterPanel.findViewById(R.id.vehicleClimate), climate.available, metricMode, 180L)
        if (climate.available) {
            updateClimateText(tvClimateTempLeft, ClimateComposer.tempLabel(climate.driverTemp))
            updateClimateText(tvClimateTempRight, ClimateComposer.tempLabel(climate.passengerTemp))
            tvClimateModes.text = if (climate.powerOn == false) "Климат выключен" else listOfNotNull(
                "AUTO".takeIf { climate.autoOn == true },
                "A/C".takeIf { climate.acOn == true },
                "ECO".takeIf { climate.ecoOn == true },
                when (climate.zoneMode) {
                    ZoneMode.ZONE -> "ZONE"
                    ZoneMode.DUAL -> "DUAL"
                    ZoneMode.SYNC -> "SYNC"
                    else -> null
                },
                "Рециркуляция".takeIf { climate.recircOn == true }
            ).joinToString("  ·  ")
            val airflow = ClimateComposer.airflowLabel(climate)
            tvClimateStatus.text = listOfNotNull(
                airflow,
                "MAX".takeIf { climate.maxDefrost },
                "Обогрев".takeIf { climate.rearDefrost == true },
                ("Вент. ${factoryClimate?.fanLevel} / ${factoryClimate?.rightFanLevel}").takeIf { climate.fanSidesDiffer }
            ).joinToString(" · ")
            pbClimateFan.visibility = if (climate.fanLevel != null && climate.powerOn != false) View.VISIBLE else View.GONE
            pbClimateFan.progress = (climate.fanLevel ?: 0).coerceIn(0, ClimateComposer.FAN_LEVEL_MAX)
        }

        sportCockpitGauge.updateMetrics(
            speed = status.speed ?: shownSpeed?.takeIf { it == 0 && !status.speedFromGps },
            rpm = shownRpm, gear = status.gearLabel,
            speedStale = status.speedMuted, rpmStale = status.rpmMuted,
            gas = status.gasPedalPercent, coolant = status.coolantTempC,
            voltage = status.batteryVoltage, fuel = status.fuelPercent,
            range = status.rangeKm, rangeEstimated = status.rangeKmIsEstimate
        )
        tvNightDriveSpeed.text = if (status.speedStale) "— км/ч" else status.speed?.let { "$it км/ч" } ?: "— км/ч"
        if (settings.clockShowsSpeed) updateTopClockAndConn()
    }

    private fun renderDiagnosticEvents() {
        val events = eventBridge.getRecentLogs()
        tvDiagnosticEvents.text = if (events.isEmpty()) getString(R.string.diagnostics_no_events)
            else events.asReversed().joinToString("\n")
    }

    private fun loadCuratedApps() {
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = packageManager.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val raw = resolved.map { ri ->
            if (!appIconCache.containsKey(ri.activityInfo.packageName)) {
                appIconCache[ri.activityInfo.packageName] = runCatching {
                    ri.loadIcon(packageManager)
                }.getOrNull()
            }
            RawAppInfo(
                packageName = ri.activityInfo.packageName,
                activityName = ri.activityInfo.name,
                rawLabel = ri.loadLabel(packageManager).toString()
            )
        }
        curatedApps = AppDrawerCatalog.curate(raw, settings.showSystemApps)
        catalogLoaded = true
    }

    private fun appPlacementTargets(packageName: String, state: ShellStateV3 = cockpitStore.state): List<String> {
        if (AppDrawerCatalog.isOemApp(packageName)) return emptyList()
        val profile = settings.profile(state.appliedSceneId)
        val existingZone = expectedSceneWindows(profile).entries.firstOrNull { it.value.first == packageName }?.key
        return AppDrawerCatalog.zoneTargets(profile, state.maximizedZoneId, existingZone)
    }

    private fun catalogDestination(app: CuratedAppEntry): Destination {
        val state = cockpitStore.state
        val targets = appPlacementTargets(app.packageName, state)
        val content = settings.sceneContent(state.appliedSceneId)
        val preferred = when (app.packageName) {
            content.navPackage -> "nav"
            content.mediaPackage ?: "ru.yandex.music" -> "media"
            else -> null
        }
        return AppDrawerCatalog.primaryDestination(app.category, targets, state.activeZoneId, preferred)
    }

    private fun catalogZoneLabel(zoneId: String): Int {
        val state = cockpitStore.state
        val zones = presentedProfile(liveProfile(state.appliedSceneId), state.maximizedZoneId).zones
        val position = zones.indexOfFirst { it.id == zoneId }
        return when {
            zones.size == 1 || position < 0 -> R.string.catalog_zone_scene
            position == 0 -> R.string.catalog_zone_left
            position == zones.lastIndex -> R.string.catalog_zone_right
            else -> R.string.catalog_zone_center
        }
    }

    private fun renderAppTargetPicker(state: ShellStateV3) {
        val pkg = state.pendingTargetPackage ?: return
        val targets = appPlacementTargets(pkg, state)
        tvTargetPickerPackage.text = curatedApps.firstOrNull { it.packageName == pkg }?.displayLabel ?: pkg
        val left = appTargetPickerPanel.findViewById<Button>(R.id.btnTargetLeftZone)
        val right = appTargetPickerPanel.findViewById<Button>(R.id.btnTargetRightZone)
        left.visibility = if ("nav" in targets) View.VISIBLE else View.GONE
        left.setText(catalogZoneLabel("nav"))
        right.visibility = if ("media" in targets) View.VISIBLE else View.GONE
        right.setText(catalogZoneLabel("media"))
    }

    private fun openCatalogApp(packageName: String, destination: Destination) {
        hideCatalogKeyboard()
        val command = when (packageName) {
            "com.ivicar.avm" -> CockpitCommand.OpenOemCamera
            "com.szchoiceway.customerui" -> CockpitCommand.OpenOemComand
            else -> CockpitCommand.OpenApp(packageName, destination, temporary =
                packageName == "ru.yandex.music" && destination == Destination.Zone("media") &&
                    settings.sceneContent(cockpitStore.state.appliedSceneId).mediaPackage == null)
        }
        val result = commandRouter.dispatch(command)
        if (command !is CockpitCommand.OpenApp && result.progress == CommandProgress.COMMITTED) {
            settingsStore.recordRecentApp(packageName)
        }
    }

    private fun defaultPinnedApps(): List<String> = listOf(
        settings.defaultNavPackage, "ru.yandex.music", "ru.dublgis.dgismobile", "com.zjinnova.zlink"
    ).distinct()

    private fun refreshAppCatalog() {
        val state = cockpitStore.state
        val zone = state.zoneActionsTargetId.takeIf { state.activePanel == ShellPanel.APPLICATIONS }
        val browsing = zone != null || catalogExpanded || searchQuery.isNotEmpty()
        val uiMode = cockpitStore.state.motionMode
        val query = searchQuery
        val pinned = settings.favoritePackages ?: defaultPinnedApps()
        val eligible = when {
            browsing -> curatedApps.filter { item ->
                (zone == null || zone in appPlacementTargets(item.packageName, state)) &&
                    (zone != null || matchesCatalogTab(item, pinned)) &&
                    (item.displayLabel.contains(query, ignoreCase = true) || item.packageName.contains(query, ignoreCase = true))
            }
            else -> curatedApps
        }
        // Full catalog ordering follows its single tab row; the quick six-tile
        // menu keeps its own two-tab sort (А–Я is meaningless for six tiles).
        val effectiveSort = if (browsing) when (catalogTab) {
            "RECENT" -> AppSort.RECENT
            "ALPHA" -> AppSort.ALPHABET
            else -> AppSort.FREQUENT
        } else settings.catalogSort.takeIf { it != AppSort.ALPHABET } ?: AppSort.FREQUENT
        val renderKey = when {
            !browsing -> "quick:$effectiveSort"
            zone != null -> "zone:$zone"
            else -> "tab:$catalogTab:$catalogSearchOpen"
        }
        val previousKey = catalogRenderKey
        val animateContent = previousKey != null && previousKey != renderKey
        val reorderQuick = animateContent && !browsing && previousKey?.startsWith("quick:") == true
        catalogRenderKey = renderKey
        val sorted = AppDrawerCatalog.sortApps(eligible, effectiveSort, settingsStore.recentApps(),
            eligible.associate { it.packageName to settingsStore.appUseCount(it.packageName) }, pinned)
        val items = when {
            !browsing -> sorted.take(9)
            zone == null && catalogTab == "FAV" -> sorted.sortedBy {
                val index = pinned.indexOf(it.packageName)
                if (index < 0) Int.MAX_VALUE else index
            }
            else -> sorted
        }
        // The quick 6-tile menu keeps its two-tab sort row; the full catalog is
        // one-level (tabs only) and hides sorting to avoid visual overload.
        motion.toggleNative(startMenuPanel.findViewById(R.id.catalogSort), !browsing, uiMode, 150L)
        if (!browsing) renderCatalogSort(effectiveSort)
        // No title and no header inside the panel: everything real sits at the
        // top, while close/search/page float in a column right of the panel.
        motion.toggleNative(startMenuPanel.findViewById(R.id.catalogFooter), !browsing, uiMode, 150L)
        btnCatalogFloatingClose.contentDescription = getString(
            if (browsing) R.string.catalog_back else R.string.catalog_close
        )
        startMenuPanel.findViewById<Button>(R.id.btnAllApps).apply {
            setText(R.string.catalog_show_all)
            visibility = if (browsing || catalogSearchOpen) View.GONE else View.VISIBLE
        }
        btnCatalogSearchToggle.visibility =
            if (browsing && zone == null) View.VISIBLE else View.GONE
        val searchVisible = browsing && catalogSearchOpen
        motion.toggleNative(etStartSearch, searchVisible, uiMode, 150L)
        // The whole tabs row collapses when there is nothing to show; an empty
        // 48px container used to leave a dead band above the quick grid.
        motion.toggleNative(startMenuPanel.findViewById(R.id.catalogTabsRow), browsing && zone == null, uiMode, 150L)
        motion.toggleNative(startMenuPanel.findViewById(R.id.catalogFilterBar), browsing && zone == null, uiMode, 150L)
        if (browsing && zone == null) refreshCatalogTabs()
        startMenuPanel.findViewById<TextView>(R.id.tvAppsEmpty).apply {
            text = when {
                items.isNotEmpty() -> ""
                browsing && zone == null && catalogTab == "FAV" ->
                    "Нет избранных — отметьте приложение звездой"
                else -> getString(R.string.catalog_no_results)
            }
            visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        }
        val quickGrid = startMenuPanel.findViewById<LinearLayout>(R.id.catalogQuickGrid)
        val quickWasVisible = quickGrid.isShown
        val catalogWasVisible = catalogGrid.isShown
        if (animateContent && browsing && catalogWasVisible && previousKey?.startsWith("tab:") == true) {
            motion.layoutMotion.fadeRemoved(catalogGrid, uiMode, 160L)
        }
        motion.toggleNative(quickGrid, !browsing && items.isNotEmpty(), uiMode, 160L)
        motion.toggleNative(catalogGrid, browsing && items.isNotEmpty(), uiMode, 160L)
        if (!browsing) {
            renderQuickCatalog(quickGrid, items, if (reorderQuick) uiMode else MotionMode.OFF)
            if (animateContent && !reorderQuick && quickWasVisible) motion.revealContent(quickGrid, uiMode)
            return
        }
        catalogGrid.adapter = object : BaseAdapter() {
            override fun getCount(): Int = items.size
            override fun getItem(p: Int): CuratedAppEntry = items[p]
            override fun getItemId(p: Int): Long = p.toLong()
            override fun getView(p: Int, convertView: View?, parent: ViewGroup): View {
                val app = getItem(p)
                val card = convertView ?: layoutInflater.inflate(R.layout.item_catalog_card, parent, false)
                val destination = zone?.let { Destination.Zone(it) } ?: Destination.Fullscreen
                val destinationText = getString(when (destination) {
                    is Destination.Zone -> catalogZoneLabel(destination.zoneId)
                    Destination.AskUser -> R.string.catalog_choose_zone
                    Destination.Fullscreen -> R.string.catalog_fullscreen
                })
                card.tag = app.packageName
                card.findViewById<ImageView>(R.id.cardIcon).setImageDrawable(appIconCache[app.packageName])
                card.findViewById<TextView>(R.id.cardName).apply {
                    text = AppDrawerCatalog.shortLabel(app.packageName, app.displayLabel)
                    setTextColor(themeEngine.styledColor("primary", getColor(R.color.text_primary)))
                }
                card.findViewById<TextView>(R.id.cardPin).apply {
                    val isPinned = app.packageName in pinned
                    text = if (isPinned) "★" else "☆"
                    setTextColor(getColor(if (isPinned) R.color.accent_amber else R.color.text_secondary))
                    contentDescription = if (isPinned) "Убрать из избранного" else "В избранное"
                    setOnClickListener {
                        val next = if (isPinned) pinned - app.packageName else pinned + app.packageName
                        val updated = settings.copy(favoritePackages = next)
                        if (settingsStore.saveConfirmed(updated)) settings = updated
                        refreshAppCatalog()
                    }
                }
                card.background = themeEngine.styledSurface("catalogCard", null)
                card.contentDescription = getString(R.string.catalog_launch_app, app.displayLabel, destinationText)
                card.setOnClickListener { openCatalogApp(app.packageName, destination) }
                card.setOnLongClickListener(
                    if (zone == null) View.OnLongClickListener {
                        openCatalogApp(app.packageName, Destination.AskUser)
                        true
                    } else null
                )
                return card
            }
        }
        if (animateContent && catalogWasVisible && catalogGrid.isShown) motion.revealContent(catalogGrid, uiMode)
    }

    private fun matchesCatalogTab(item: CuratedAppEntry, pinned: List<String>): Boolean =
        catalogTab != "FAV" || item.packageName in pinned

    /**
     * Anchors the shared floating close button at the given panel's top.
     * Quick Controls hugs the right screen edge, so its close floats on the left;
     * Scene/Settings keep the catalog-style right-side placement.
     */
    private fun positionPanelFloatingClose(panel: View, fromLeft: Boolean = false) {
        if (!::btnPanelFloatingClose.isInitialized || panel.width == 0 ||
            panel !== panelView(cockpitStore.state.activePanel)) return
        val lp = btnPanelFloatingClose.layoutParams as? FrameLayout.LayoutParams ?: return
        val left = if (fromLeft) {
            (panel.left - 16 - btnPanelFloatingClose.width).coerceAtLeast(8)
        } else {
            panel.left + panel.width + 16
        }
        val top = panel.top
        if (lp.leftMargin != left || lp.topMargin != top) {
            val before = motion.layoutMotion.bounds(btnPanelFloatingClose)
            val nearby = kotlin.math.abs(lp.leftMargin - left) < 280
            lp.leftMargin = left
            lp.topMargin = top
            btnPanelFloatingClose.layoutParams = lp
            if (btnPanelFloatingClose.isShown) motion.layoutMotion.move(
                btnPanelFloatingClose, before.takeIf { nearby }, cockpitStore.state.motionMode, 200L, resize = false
            )
        }
    }

    /** Keeps the floating close/search/page column anchored at the panel's top-right. */
    private fun positionCatalogFloatingControls() {
        if (!::catalogFloatingControls.isInitialized || cockpitStore.state.activePanel != ShellPanel.APPLICATIONS) return
        val lp = catalogFloatingControls.layoutParams as? FrameLayout.LayoutParams ?: return
        val left = startMenuPanel.left + startMenuPanel.width + 16
        val top = startMenuPanel.top
        if (lp.leftMargin != left || lp.topMargin != top) {
            val before = motion.layoutMotion.bounds(catalogFloatingControls)
            lp.leftMargin = left
            lp.topMargin = top
            catalogFloatingControls.layoutParams = lp
            if (catalogFloatingControls.isShown) motion.layoutMotion.move(
                catalogFloatingControls, before, cockpitStore.state.motionMode, 200L, resize = false
            )
        }
    }

    private fun renderCatalogSort(selected: AppSort) {
        val row = startMenuPanel.findViewById<LinearLayout>(R.id.catalogSort)
        row.removeAllViews()
        val labels = linkedMapOf(AppSort.FREQUENT to "Часто", AppSort.RECENT to "Недавние")
        for ((sort, label) in labels) {
            val button = Button(this).apply {
                text = label
                isAllCaps = false
                isSelected = selected == sort
                textSize = 16f
                // Stock Button minHeight (48dp) exceeds the 72px tab row and clips
                // the text vertically; the row owns the height, so opt out.
                minimumHeight = 0
                includeFontPadding = false
                gravity = android.view.Gravity.CENTER
                setPadding(0, 0, 0, 0)
                setTextColor(getColor(if (isSelected) R.color.text_primary else R.color.text_secondary))
                themeEngine.styleControl(this, "catalogTab", R.drawable.bg_tile_oem)
                setOnClickListener {
                    settings = settings.copy(catalogSort = sort)
                    settingsStore.save(settings)
                    refreshAppCatalog()
                }
            }
            row.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(5, 4, 5, 4)
            })
        }
    }

    private fun renderQuickCatalog(grid: LinearLayout, items: List<CuratedAppEntry>, mode: MotionMode) {
        val before = HashMap<String, android.graphics.RectF>()
        if (mode != MotionMode.OFF) {
            for (rowIndex in 0 until grid.childCount) {
                val row = grid.getChildAt(rowIndex) as? ViewGroup ?: continue
                for (column in 0 until row.childCount) {
                    val tile = row.getChildAt(column)
                    val pkg = tile.tag as? String ?: continue
                    motion.layoutMotion.bounds(tile)?.let { before[pkg] = it }
                }
            }
        }
        grid.removeAllViews()
        grid.clipChildren = false
        val columns = 3
        val rowCount = ((items.size + columns - 1) / columns).coerceIn(1, 3)
        repeat(rowCount) { rowIndex ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
            }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            repeat(columns) { column ->
                val app = items.getOrNull(rowIndex * columns + column)
                val params = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(5, 6, 5, 6)
                }
                if (app == null) {
                    row.addView(View(this), params)
                } else {
                    val tile = Button(this).apply {
                        isAllCaps = false
                        text = AppDrawerCatalog.shortLabel(app.packageName, app.displayLabel)
                        tag = app.packageName
                        contentDescription = app.displayLabel + " · открыть; удержание — выбрать зону"
                        textSize = 17f
                        gravity = Gravity.CENTER
                        // Stock minHeight + font padding clipped the caption at the
                        // bottom of a 3-row tile; the tile itself owns its size.
                        minimumHeight = 0
                        includeFontPadding = false
                        setPadding(10, 8, 10, 6)
                        compoundDrawablePadding = 8
                        val icon = runCatching { packageManager.getApplicationIcon(app.packageName).mutate() }.getOrNull()
                        icon?.setBounds(0, 0, 104, 104)
                        setCompoundDrawables(null, icon, null, null)
                        setTextColor(themeEngine.styledColor("primary", getColor(R.color.text_primary)))
                        themeEngine.styleControl(this, "quickAction", R.drawable.bg_tile_oem)
                        setOnClickListener { openCatalogApp(app.packageName, Destination.Fullscreen) }
                        setOnLongClickListener {
                            openCatalogApp(app.packageName, Destination.AskUser)
                            true
                        }
                    }
                    row.addView(tile, params)
                    if (mode != MotionMode.OFF) motion.layoutMotion.move(tile, before[app.packageName], mode, 240L, resize = false)
                }
            }
        }
    }

    private fun refreshCatalogTabs() {
        val filters = startMenuPanel.findViewById<LinearLayout>(R.id.catalogFilters)
        val hadFocus = filters.hasFocus()
        filters.removeAllViews()
        val tabs = listOf(
            "FAV" to "Избранные",
            "FREQ" to "Частые",
            "RECENT" to "Последние",
            "ALPHA" to "А–Я"
        )
        for ((key, label) in tabs) {
            val selected = catalogTab == key
            val button = Button(this).apply {
                text = label
                setTextColor(themeEngine.styledColor(if (selected) "accent" else "secondary",
                    getColor(if (selected) R.color.accent_amber else R.color.text_secondary)))
                textSize = if (settings.cockpitTheme == CockpitTheme.MODERN) 14f else 12f
                isAllCaps = false
                isSelected = selected
                // Stock Button minHeight (48dp) exceeds the 48px tab row and clips text.
                minimumHeight = 0
                includeFontPadding = false
                gravity = android.view.Gravity.CENTER
                setPadding(28, 0, 28, 0)
                themeEngine.styleControl(this, "catalogTab", R.drawable.bg_dock_item_v3)
                setOnClickListener {
                    catalogTab = key
                    settings = settings.copy(fullCatalogTab = FullCatalogTab.valueOf(key))
                    settingsStore.saveConfirmed(settings)
                    catalogGrid.scrollTo(0, 0)
                    refreshAppCatalog()
                }
            }
            // Equal segments with the same 14px gutter as the app grid, so every
            // tab is centered above its column.
            filters.addView(button, LinearLayout.LayoutParams(0, 48, 1f).apply {
                if (key != tabs.last().first) marginEnd = 14
            })
            if (hadFocus && selected) button.requestFocus()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) clearKnobFocusVisuals()
        if (gestureConsumed) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                gestureConsumed = false
                twoFingerSwipe.onGestureEnd()
                threeFingerSwipeDown.reset()
            }
            return true
        }
        val st = cockpitStore.state
        val overlayOpen = st.activePanel != ShellPanel.NONE || nightDriveVisible ||
            st.windowChangesSuspended || st.isSceneTransitionActive || waitingForDisplayReturn
        if (!overlayOpen) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> when (ev.pointerCount) {
                    2 -> {
                        val inWorkspace = (0 until ev.pointerCount).all { ev.getY(it) >= layoutSnapshot.effectiveInsetTop }
                        if (inWorkspace) {
                            twoFingerSwipe.onPointerDown2(
                                ev.getPointerId(0), ev.getX(0), ev.getY(0),
                                ev.getPointerId(1), ev.getX(1), ev.getY(1)
                            )
                        } else {
                            twoFingerSwipe.onPointerUpOrExtraFinger()
                        }
                    }
                    3 -> {
                        twoFingerSwipe.onPointerUpOrExtraFinger()
                        val touchedZones = (0 until ev.pointerCount).map { vdHost.visibleZoneAt(ev.getX(it), ev.getY(it)) }
                        if (touchedZones.firstOrNull() == null || touchedZones.distinct().size != 1) {
                            threeFingerSwipeDown.lockUntilAllUp()
                        } else threeFingerSwipeDown.onPointerDown3(
                            ev.getPointerId(0), ev.getX(0), ev.getY(0),
                            ev.getPointerId(1), ev.getX(1), ev.getY(1),
                            ev.getPointerId(2), ev.getX(2), ev.getY(2)
                        )
                    }
                    else -> {
                        twoFingerSwipe.onPointerUpOrExtraFinger()
                        threeFingerSwipeDown.lockUntilAllUp()
                    }
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    twoFingerSwipe.onPointerUpOrExtraFinger()
                    threeFingerSwipeDown.lockUntilAllUp()
                }
                MotionEvent.ACTION_MOVE -> {
                    if (ev.pointerCount == 3 && threeFingerSwipeDown.onMove(3) { id ->
                            val idx = ev.findPointerIndex(id)
                            if (idx >= 0) ev.getX(idx) to ev.getY(idx) else null
                        }
                    ) {
                        val targetZone = if (useVirtualDisplay) {
                            vdHost.visibleZoneAt(threeFingerSwipeDown.anchorX, threeFingerSwipeDown.anchorY)
                        } else null
                        if (targetZone != null) {
                            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                            super.dispatchTouchEvent(cancel)
                            cancel.recycle()
                            val closeMs = when (cockpitStore.state.motionMode) {
                                MotionMode.FULL -> 130L
                                MotionMode.REDUCED -> 60L
                                MotionMode.OFF -> 0L
                            }
                            vdHost.closeZoneAnimated(targetZone, closeMs)
                            gestureConsumed = true
                            return true
                        }
                    }
                    val dir = twoFingerSwipe.onMove(ev.pointerCount) { id ->
                        val idx = ev.findPointerIndex(id)
                        if (idx >= 0) ev.getX(idx) to ev.getY(idx) else null
                    }
                    if (dir != null) {
                        val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                        handleNavigationGesture(dir == com.c207.drive.ui.TwoFingerSwipeDetector.SwipeDirection.RIGHT)
                        gestureConsumed = true
                        return true
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    twoFingerSwipe.onGestureEnd()
                    threeFingerSwipeDown.reset()
                }
            }
        } else {
            twoFingerSwipe.onGestureEnd()
            threeFingerSwipeDown.reset()
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun debugStatusLine(): String {
        val server = debugHttpServer
        val recorder = debugRecorder
        val serverState = if (server?.isRunning() == true) "ON :${server.listeningPort()}" else "OFF"
        val recState = if (recorder?.isRunning() == true) "ON (${recorder.currentFile()?.name ?: "-"})" else "OFF"
        val hint = if (settings.debugHttpEnabled) "adb forward tcp:8765 tcp:8765" else "adb forward tcp:8765 tcp:8765 (disabled)"
        return "Debug HTTP: $serverState | REC: $recState | $hint"
    }

    private fun startDebugRecorder() {
        if (debugRecorder?.isRunning() == true) return
        val dir = java.io.File(getExternalFilesDir(null) ?: filesDir, "debug")
        val recorder = DebugRecorder(dir = dir)
        recorder.start()
        debugRecorder = recorder
        lastDebugRecordAtMs = 0L
        lastDebugRecordSignature = ""
        publishDebugSnapshot()
    }

    private fun stopDebugRecorder() {
        val recorder = debugRecorder
        debugRecorder = null
        recorder?.stop()
        publishDebugSnapshot()
    }

    private fun buildDebugSnapshotJson(): String {
        val snap = debugSnapshotRef.get()
        val payload = DebugSnapshotFormatter.format(snap.state, snap.candidates, snap.nowMs)
        // Include small runtime status without breaking the formatter's state payload.
        return try {
            val root = org.json.JSONObject(payload)
            val dbg = org.json.JSONObject()
            dbg.put("httpEnabled", snap.httpEnabled)
            dbg.put("httpRunning", snap.httpRunning)
            dbg.put("recording", snap.recording)
            dbg.put("recordFile", snap.recordFile ?: org.json.JSONObject.NULL)
            root.put("debug", dbg)
            root.toString()
        } catch (_: Exception) {
            payload
        }
    }

    private fun publishDebugSnapshot(state: VehicleState = latestVehicleState, nowMs: Long = android.os.SystemClock.elapsedRealtime()) {
        val recorderRunning = debugRecorder?.isRunning() == true
        val serverRunning = debugHttpServer?.isRunning() == true
        val needsCandidates = recorderRunning || serverRunning
        val candidates = if (needsCandidates) {
            runCatching { com.c207.drive.vehicle.CandidateSignals.build(rawFrameCache, nowMs) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val snap = DebugSnapshotPayload(
            state = state,
            candidates = candidates,
            nowMs = nowMs,
            httpEnabled = settings.debugHttpEnabled,
            httpRunning = serverRunning,
            recording = recorderRunning,
            recordFile = debugRecorder?.currentFile()?.name
        )
        debugSnapshotRef.set(snap)
        maybeRecordDebugSnapshot(snap)
    }

    private fun maybeRecordDebugSnapshot(snap: DebugSnapshotPayload) {
        val recorder = debugRecorder ?: return
        if (!recorder.isRunning()) return
        val signature = buildString {
            append(snap.state.speedKmh.value); append('|')
            append(snap.state.rpm.value); append('|')
            append(snap.state.gearLabel.value); append('|')
            append(snap.state.centralLock.value); append('|')
            append(snap.state.doorAnyOpen.value); append('|')
            append(snap.state.interiorLightOn.value); append('|')
            append(snap.state.leftTurn.value); append('|')
            append(snap.state.rightTurn.value); append('|')
            append(snap.state.lowBeam.value); append('|')
            append(snap.state.highBeam.value); append('|')
            append(snap.state.parkGear.value); append('|')
            append(snap.candidates.size)
        }
        val now = snap.nowMs
        val age = now - lastDebugRecordAtMs
        if (age < 1000L && signature == lastDebugRecordSignature) return
        if (age < 250L) return
        lastDebugRecordAtMs = now
        lastDebugRecordSignature = signature
        val recorderRef = recorder
        debugRecordExecutor.execute {
            try {
                val payload = DebugSnapshotFormatter.format(snap.state, snap.candidates, snap.nowMs)
                val line = DebugSnapshotFormatter.formatNdjsonLine("state", payload, snap.nowMs)
                recorderRef.append(line)
            } catch (_: Exception) {
            }
        }
    }

    private fun startDebugHttpIfEnabled() {
        if (!settings.debugHttpEnabled) {
            stopDebugHttp()
            return
        }
        if (debugHttpServer?.isRunning() == true || debugHttpStarting) return
        debugHttpStarting = true
        val snapshotProvider: () -> String = { buildDebugSnapshotJson() }
        Thread({
            val server = DebugHttpServer(
                port = 8765,
                bindHost = "127.0.0.1",
                snapshot = snapshotProvider
            )
            val started = runCatching { server.start() }.isSuccess
            runOnUiThread {
                debugHttpStarting = false
                if (!started) {
                    runCatching { server.stop() }
                    if (!isDestroyed && !isFinishing) {
                        updateDebugButtons()
                        updateDiagnosticsView()
                    }
                    return@runOnUiThread
                }
                if (!settings.debugHttpEnabled || isDestroyed || isFinishing) {
                    runCatching { server.stop() }
                    return@runOnUiThread
                }
                debugHttpServer?.stop()
                debugHttpServer = server
                publishDebugSnapshot()
                updateDebugButtons()
                updateDiagnosticsView()
            }
        }, "debug-http-start").apply { isDaemon = true }.start()
    }

    private fun stopDebugHttp() {
        val server = debugHttpServer
        debugHttpServer = null
        debugHttpStarting = false
        if (server != null) {
            Thread({
                runCatching { server.stop() }
            }, "debug-http-stop").apply { isDaemon = true }.start()
        }
        publishDebugSnapshot()
    }

    private fun syncDebugTools() {
        startDebugHttpIfEnabled()
        updateDebugButtons()
    }

    private fun updateDebugButtons() {
        if (::btnToggleDebugHttp.isInitialized) {
            btnToggleDebugHttp.text = if (settings.debugHttpEnabled) "Debug HTTP: ON" else "Debug HTTP: OFF"
        }
        if (::btnToggleDebugRecord.isInitialized) {
            val recOn = debugRecorder?.isRunning() == true
            btnToggleDebugRecord.text = if (recOn) "REC: ON" else "REC: OFF"
        }
    }

    private fun updateDiagnosticsView() {
        if (cockpitStore.state.activePanel != ShellPanel.DIAGNOSTICS) return
        val nowMs = android.os.SystemClock.elapsedRealtime()
        if (nowMs - lastAdbProbeMs > 4000L) {
            lastAdbProbeMs = nowMs
            deviceWorker.execute {
                val probe = WifiAdbController.probeStatus(checkSocket = true)
                val changed = probe != lastAdbProbe
                lastAdbProbe = probe
                if (changed) runOnUiThread {
                    if (!isDestroyed && cockpitStore.state.activePanel == ShellPanel.DIAGNOSTICS) {
                        updateDiagnosticsView()
                    }
                }
            }
        }
        val lastRes = if (useVirtualDisplay) vdHost.lastPlacementResult() else taskController.lastPlacementResult()
        val st = cockpitStore.state
        val rawClimate = latestVehicleState.climate.value
        val rangeStatus = VehicleStatus.from(latestVehicleState, android.os.SystemClock.elapsedRealtime())
        val diagText = buildString {
            appendLine("UID: ${Process.myUid()} | Host: ${settings.windowHostMode} (DPI ${settings.vdDpi}) | ${WifiAdbController.statusLine(lastAdbProbe)} | NL: ${mediaController.isListenerGranted()}")
            appendLine(debugStatusLine())
            appendLine(iEventServiceBridge.summaryStatus())
            appendLine("Gear: " + latestVehicleState.gearLabel.value + " [" + latestVehicleState.gearLabel.quality + "] | belt: " + latestVehicleState.seatbeltAlert.value + " [" + latestVehicleState.seatbeltAlert.quality + "] | light: " + latestVehicleState.lights.value)
            appendLine("Range km: " + latestVehicleState.rangeKm.value + " | est=" + rangeStatus.rangeKmIsEstimate +
                " | basis=" + (RangeFormatter.basisNote(rangeStatus.rangeBasisL100) ?: "—") +
                " | fuel raw: " + latestVehicleState.rawFuel.value + " | consumption raw: " + latestVehicleState.rawConsumption.value)
            appendLine("VIN: " + (latestVehicleState.vinMasked.value ?: "—") + " [" + latestVehicleState.vinMasked.quality + "]" +
                when (latestVehicleState.vinMatchesHistory.value) {
                    true -> " · совпадает с историей"
                    false -> " · не совпадает с историей"
                    null -> ""
                })
            if (rawClimate != null && rawClimate.rawHex.isNotEmpty()) {
                appendLine("Climate[" + (if (rawClimate.verified) "VALID" else "UNVERIFIED") + "]: L=${rawClimate.leftTempC ?: rawClimate.leftLimit} R=${rawClimate.rightTempC ?: rawClimate.rightLimit} fan=${rawClimate.fanLevel} hex=${rawClimate.rawHex.take(40)}")
            }
            appendLine(SensorProbe.memorySummary(this@MainActivity))
            if (useVirtualDisplay) appendLine(vdHost.diagnosticsSummary())
            appendLine("Scene: ${st.appliedSceneId} (${st.transactionPhase}) | NavZone: $navZoneBounds | Dock: ${layoutSnapshot.topCommandBarBounds()}")
            appendLine("Snapshot: ${layoutSnapshot.widthPx}x${layoutSnapshot.heightPx} insetTop=${layoutSnapshot.effectiveInsetTop} | MusicVis: ${st.musicZoneVisibility}")
            appendLine("Active Media: ${mediaController.activePackage() ?: "none"}")
            if (::musicAutostart.isInitialized) appendLine("Автозапуск музыки: " + musicAutostart.diagnosticsSummary())
            appendLine("Motion: ${st.motionMode} (manual)")
            appendLine("ACC sleep: ${st.accSleeping} | OEM 360: ${st.oemCameraActive} | Camera request: ${st.cameraLaunchPending} | Call audio: ${st.systemCallActive}")
            appendLine("COMAND display: ${st.comandDisplayActive} | COMAND request: ${st.comandLaunchPending}")
            if (lastRes != null) {
                append("LastTask[${lastRes.packageName}]: phase=${lastRes.phase}, ok=${lastRes.success}, req=${lastRes.requested}, obs=${lastRes.observed}, mode=${lastRes.observedWindowingMode}, err=${lastRes.error}")
            } else {
                append("LastTask: none")
            }
        }
        tvDiagnosticsInfo.text = diagText
    }

    private fun updateTopClockAndConn() {
        val timeText = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        tvNightDriveClock.text = timeText
        val status = VehicleStatus.from(latestVehicleState)
        val clockText = if (settings.clockShowsSpeed) {
            status.speed?.let { "$it км/ч" } ?: "— км/ч"
        } else timeText
        if (tvDockClock.text != clockText) tvDockClock.text = clockText
        tvDockClock.alpha = if (settings.clockShowsSpeed && status.speedStale) 0.55f else 1f
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val (icon, label) = when {
            caps == null -> R.drawable.ic_dock_network to R.string.network_offline
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ->
                R.drawable.ic_dock_wifi to R.string.network_wifi
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ->
                R.drawable.ic_dock_cellular to R.string.network_cellular
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) ->
                R.drawable.ic_dock_network to R.string.network_ethernet
            else -> R.drawable.ic_dock_network to R.string.network_generic
        }
        if (renderedNetworkLabel == label) return
        renderedNetworkLabel = label
        dockSystemShadeIcon.setImageResource(icon)
        dockSystemShadeIcon.imageAlpha = if (caps == null) 128 else 255
        dockSystemShadeLabel.setText(label)
        dockSystemShade.contentDescription = getString(R.string.open_system_shade_with_network, getString(label))
    }

    private fun observeZonePackageVisibility(zoneId: String, packageName: String, bounds: Rect?): ObservedVisibility =
        if (useVirtualDisplay) {
            if (vdHost.isZoneVisible(zoneId, packageName)) ObservedVisibility.VISIBLE else ObservedVisibility.HIDDEN
        } else {
            taskController.observePackageVisibility(packageName, bounds)
        }

    private fun workspaceLayerBoundsPost(block: () -> Unit) {
        val layer = findViewById<View>(R.id.workspaceLayer)
        if (layer.isLaidOut && layer.height > 0) block() else layer.post(block)
    }

    private fun applyImportedSettings(previous: DriveSettings, loaded: DriveSettings) {
        val hostChanged = loaded.windowHostMode != previous.windowHostMode
        val sceneChanged = loaded.activeProfileId != previous.activeProfileId ||
            loaded.customPrimaryPercent != previous.customPrimaryPercent ||
            loaded.sceneContent(loaded.activeProfileId) != previous.sceneContent(previous.activeProfileId) ||
            loaded.activeZoneApps != previous.activeZoneApps
        val saved = runCatching {
            if (hostChanged) settingsStore.saveHostImport(previous, loaded) else settingsStore.saveConfirmed(loaded)
        }.getOrDefault(false)
        if (!saved) {
            Toast.makeText(this, "Не удалось сохранить импортированные настройки — прежние сохранены", Toast.LENGTH_LONG).show()
            return
        }
        if (hostChanged) {
            if (useVirtualDisplay) vdHost.release() else freeformTasks.demoteOrphanedFreeformZones()
            settings = loaded
            Toast.makeText(this, "Режим окон изменён — перезапуск интерфейса", Toast.LENGTH_SHORT).show()
            recreate()
            return
        }
        settings = loaded
        if (::telemetryController.isInitialized) telemetryController.updateWindowSmartLogic(settings.windowSmartLogic)
        if (::musicAutostart.isInitialized) musicAutostart.onSettingChanged()
        vdHost.setDensityDpi(settings.vdDpi)
        cockpitStore.dispatch(ShellEvent.MotionModeChanged(settings.motionMode))
        applyThemeAndLabels()
        if (sceneChanged) {
            pendingImportRollback = previous
            val result = commandRouter.dispatch(CockpitCommand.SwitchScene(settings.activeProfileId))
            if (result.progress == CommandProgress.BLOCKED || result.progress == CommandProgress.FAILED) {
                pendingImportRollback = null
                pendingImportRollbackGeneration = null
                settings = previous
                settingsStore.saveConfirmed(previous)
                recreate()
            } else {
                // Success is confirmed only when this exact transaction commits;
                // the store listener rolls back to `previous` on DEGRADED/FAILED.
                pendingImportRollbackGeneration = cockpitStore.state.transactionGeneration
            }
        } else {
            recreate()
        }
    }

    private fun sendBackToActiveZone() {
        val activeZone = cockpitStore.state.activeZoneId
        if (useVirtualDisplay) {
            val targetZone = when {
                vdHost.activePackageForZone(activeZone) != null -> activeZone
                vdHost.activePackageForZone("nav") != null -> "nav"
                vdHost.activePackageForZone("media") != null -> "media"
                else -> return
            }
            // Temporary cover-tap Music closes explicitly back to the native widget
            // without sending a blind double-Back (avoids Yandex Music EntryScreen black frame).
            // Explicitly assigned media apps keep normal internal Back navigation.
            if (targetZone == "media" && temporaryMusicSceneId == cockpitStore.state.appliedSceneId) {
                vdHost.closeZoneExplicit("media")
                return
            }
            vdHost.sendKey(targetZone, KeyEvent.KEYCODE_BACK)
            return
        }
        val targetZone = when {
            taskController.activePackageForZone(activeZone) != null -> activeZone
            taskController.activePackageForZone("nav") != null -> "nav"
            taskController.activePackageForZone("media") != null -> "media"
            else -> return
        }
        freeformTasks.bringZonesToFront(this, setOf(targetZone), targetZone)
        runCatching {
            val im = getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager
            val inject = im.javaClass.getMethod(
                "injectInputEvent",
                android.view.InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            val now = android.os.SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0)
            inject.invoke(im, down, 0)
            inject.invoke(im, up, 0)
        }
    }

    private fun exportDiagnostics(shareAfter: Boolean) {
        val existing = lastDiagReport?.takeIf { shareAfter && it.exists() }
        if (existing != null) {
            shareDiagFile(existing)
            return
        }
        updateDiagnosticsView()
        val summary = tvDiagnosticsInfo.text?.toString().orEmpty()
        val events = eventBridge.getRecentLogs().joinToString("\n")
        val vdSummary = if (useVirtualDisplay) vdHost.diagnosticsSummary() else "FREEFORM"
        Toast.makeText(this, "Сбор диагностики...", Toast.LENGTH_SHORT).show()
        Thread {
            val result = runCatching {
                DiagnosticsExporter.collectAndSave(
                    context = this,
                    summaryText = summary,
                    eventsText = events,
                    vdSummary = vdSummary,
                    eventServiceStatus = iEventServiceBridge.summaryStatus(),
                    eventServiceEvents = iEventServiceBridge.recentEventsDump(120),
                    sysVarSnapshot = SysVarProbe.dumpSnapshot(this),
                    sensorSnapshot = SensorProbe.sensorSummary(this),
                    memorySnapshot = SensorProbe.memorySummary(this),
                    adbStatus = WifiAdbController.probeStatus(checkSocket = true).formatLine()
                )
            }
            runOnUiThread {
                result.onSuccess { rep ->
                    lastDiagReport = rep.shareFile
                    val kb = (rep.sizeBytes / 1024L).coerceAtLeast(1L)
                    val where = if (rep.downloadsPath != null) "Download/${rep.shareFile.name}" else rep.shareFile.name
                    val ksuShort = if (rep.ksuUidOutput.contains("uid=0")) "ksu: root OK" else "ksu: ${rep.ksuUidOutput.take(28)}"
                    Toast.makeText(this, "Лог ${kb} КБ → $where ($ksuShort)", Toast.LENGTH_LONG).show()
                    if (shareAfter) shareDiagFile(rep.shareFile)
                }.onFailure { err ->
                    Toast.makeText(this, "Ошибка сбора лога: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun shareDiagFile(file: java.io.File) {
        runCatching {
            val intent = DiagnosticsExporter.buildShareIntent(this, file)
            cockpitStore.dispatch(ShellEvent.ClosePanels)
            startActivity(Intent.createChooser(intent, "Отправить лог диагностики"))
        }.onFailure { err ->
            Toast.makeText(this, "Не удалось открыть отправку: ${err.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateWifiAdbLabel() {
        btnToggleWifiAdb.text = if (WifiAdbController.isTcpEnabled()) "Wi-Fi ADB: ВКЛ" else "Wi-Fi ADB: 5555"
    }

    private var nightDriveSavedDay: Int? = null
    private var nightDriveSavedNight: Int? = null
    private var nightDriveSavedSystem: Int? = null

    /**
     * Night Drive dims the panel for dark roads. Uses the same verified backlight
     * path as the brightness slider and stores the exact previous values so
     * finishNightDrive (also on onStop) restores them.
     */
    private fun applyNightDriveDim() {
        if (nightDriveSavedDay != null) return
        deviceWorker.execute {
            val day = SysVarProbe.readInt(this, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS")
            val night = SysVarProbe.readInt(this, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT")
            val system = runCatching {
                android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
            }.getOrNull()
            nightDriveSavedDay = day
            nightDriveSavedNight = night
            nightDriveSavedSystem = system
            val dimDay = ((day ?: 68) / 4).coerceIn(5, 30)
            val dimNight = ((night ?: 60) / 4).coerceIn(5, 30)
            applyBacklightValues(dimDay, dimNight)
        }
    }

    private fun restoreNightDriveBrightness() {
        val day = nightDriveSavedDay ?: return
        val night = nightDriveSavedNight ?: day
        val system = nightDriveSavedSystem
        nightDriveSavedDay = null
        nightDriveSavedNight = null
        nightDriveSavedSystem = null
        deviceWorker.execute {
            if (system != null) {
                runCatching {
                    android.provider.Settings.System.putInt(
                        contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, system
                    )
                }
            }
            applyBacklightValues(day, night)
        }
    }

    private fun applyBacklightValues(day: Int, night: Int) {
        val light = SysVarProbe.readInt(this, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
        val active = if (light == 0) day else night
        runCatching {
            android.provider.Settings.System.putInt(
                contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS,
                (active * 255f / 100f).toInt().coerceIn(10, 255)
            )
        }
        runCatching {
            sendBroadcast(
                Intent("ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM")
                    .putExtra("ZXW_ACTION_CHANGE_BRIGHTNESS_EXTRA", active)
            )
        }
        val key = when (light) {
            0 -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"
            1 -> "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT"
            else -> null
        }
        if (key != null && iEventServiceBridge.putSettingInt(key, active)) iEventServiceBridge.commitSetting()
        iEventServiceBridge.setBacklight(day, night)
    }

    private fun showNightDrive() {
        if (nightDriveVisible) return
        cockpitStore.dispatch(ShellEvent.ClosePanels)
        nightDriveVisible = true
        nightDriveClosing = false
        val mode = cockpitStore.state.motionMode
        val duration = when (mode) {
            MotionMode.FULL -> 450L
            MotionMode.REDUCED -> 180L
            MotionMode.OFF -> 0L
        }
        // Keep the separate dock window black throughout the transition.
        overlayHost.setDockNightMask(true, fadeMs = duration)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
            .hide(androidx.core.view.WindowInsetsCompat.Type.statusBars())
        val hint = nightDriveOverlay.findViewById<TextView>(R.id.nightHint)
        val clocks = (nightDriveOverlay as ViewGroup).getChildAt(0)
        nightDriveOverlay.animate().cancel()
        clocks.animate().cancel()
        hint.animate().cancel()
        hint.alpha = 1f
        nightDriveOverlay.alpha = if (duration > 0) 0f else 1f
        clocks.alpha = if (duration > 0) 0f else 1f
        nightDriveOverlay.visibility = View.VISIBLE
        overlayHost.setPanelsVisible(true)
        updateTopClockAndConn()
        if (duration > 0L) {
            val curve = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            nightDriveOverlay.animate().alpha(1f).setStartDelay(0L).setDuration(duration).setInterpolator(curve).start()
            clocks.animate().alpha(1f).setStartDelay(duration / 3).setDuration(duration * 2 / 3)
                .setInterpolator(curve).start()
        }
        val hintFadeMs = when (mode) {
            MotionMode.FULL -> 350L
            MotionMode.REDUCED -> 150L
            MotionMode.OFF -> 0L
        }
        hint.animate().alpha(0f).setStartDelay(2800L).setDuration(hintFadeMs).start()
        applyNightDriveDim()
    }

    private fun hideTransientFullscreenOverlays(animate: Boolean = false) {
        if (!nightDriveVisible) return
        val mode = cockpitStore.state.motionMode
        val duration = when {
            !animate || mode == MotionMode.OFF || !cockpitStarted ||
                cockpitStore.state.windowChangesSuspended || waitingForDisplayReturn -> 0L
            mode == MotionMode.FULL -> 400L
            else -> 160L
        }
        if (nightDriveClosing && duration > 0L) return
        val clocks = (nightDriveOverlay as ViewGroup).getChildAt(0)
        nightDriveOverlay.animate().cancel()
        clocks.animate().cancel()
        nightDriveOverlay.findViewById<View>(R.id.nightHint).animate().cancel()
        if (duration > 0L) {
            nightDriveClosing = true
            overlayHost.revealDockFromNight(duration)
            val curve = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            clocks.animate().alpha(0f).setStartDelay(0L).setDuration(duration / 2).setInterpolator(curve).start()
            nightDriveOverlay.animate().alpha(0f).setStartDelay(0L).setDuration(duration).setInterpolator(curve)
                .withEndAction { if (nightDriveClosing) finishNightDrive() }.start()
        } else finishNightDrive()
    }

    private fun finishNightDrive() {
        nightDriveClosing = false
        nightDriveVisible = false
        restoreNightDriveBrightness()
        nightDriveOverlay.visibility = View.GONE
        nightDriveOverlay.alpha = 1f
        (nightDriveOverlay as ViewGroup).getChildAt(0).alpha = 1f
        if (cockpitStarted && !cockpitStore.state.windowChangesSuspended && !waitingForDisplayReturn) {
            overlayHost.setDockNightMask(false)
            overlayHost.setDockVisible(true)
            if (!settings.hideStatusBar) {
                androidx.core.view.WindowInsetsControllerCompat(window, window.decorView)
                    .show(androidx.core.view.WindowInsetsCompat.Type.statusBars())
            }
        }
        if (cockpitStore.state.activePanel == ShellPanel.NONE) overlayHost.setPanelsVisible(false)
    }
    private fun handleNavigationGesture(towardsMap: Boolean) {
        val state = cockpitStore.state
        if (state.windowChangesSuspended || waitingForDisplayReturn || state.isSceneTransitionActive) return
        if (towardsMap) {
            // Repeated right-swipe while already on the gesture-maximized map must not
            // overwrite the original snapshot; manual 100% map (ID_FOCUS_100) creates none.
            if (state.appliedSceneId == BuiltInProfiles.ID_FOCUS_100 || state.maximizedZoneId == "nav") return
            val windows = expectedSceneWindows(presentedProfile(liveProfile(state.appliedSceneId), state.maximizedZoneId))
            val visible = if (useVirtualDisplay) vdHost.visibleZones(windows) else freeformTasks.visibleSceneWindows(windows).keys
            navigationGestureReturn = NavigationGestureReturn(
                state.appliedSceneId, state.maximizedZoneId, visible.toSet(), state.activeZoneId
            )
            navigationGestureRestoring = false
            navigationGestureEntering = true
            if (commandRouter.dispatch(CockpitCommand.MaximizeZone("nav")).progress == CommandProgress.BLOCKED) {
                navigationGestureReturn = null
                navigationGestureEntering = false
            }
        } else {
            val previous = navigationGestureReturn ?: return
            if (state.appliedSceneId != previous.sceneId || state.maximizedZoneId != "nav") {
                navigationGestureReturn = null
                return
            }
            navigationGestureRestoring = true
            val command = previous.previousMaximized?.let { CockpitCommand.MaximizeZone(it) }
                ?: CockpitCommand.RestoreZone("nav")
            if (commandRouter.dispatch(command).progress == CommandProgress.BLOCKED) navigationGestureRestoring = false
        }
    }

    private fun expandSystemShade() {
        runCatching {
            val sbm = getSystemService("statusbar") ?: return
            val cls = Class.forName("android.app.StatusBarManager")
            cls.getMethod("expandNotificationsPanel").invoke(sbm)
        }
    }

    private fun expandSystemRecents() {
        // Preferred: SystemUI recents panel. Fallback (Android 14 has no such
        // public method): inject APP_SWITCH, the classic recents key gesture.
        val viaStatusBar = runCatching {
            val sbm = getSystemService("statusbar") ?: return@runCatching false
            val cls = Class.forName("android.app.StatusBarManager")
            cls.getMethod("expandRecentsPanel").invoke(sbm)
            true
        }.getOrDefault(false)
        if (viaStatusBar) return
        runCatching {
            val im = getSystemService(INPUT_SERVICE) as android.hardware.input.InputManager
            val inject = im.javaClass.getMethod(
                "injectInputEvent",
                android.view.InputEvent::class.java,
                Int::class.javaPrimitiveType
            )
            val now = android.os.SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_APP_SWITCH, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_APP_SWITCH, 0)
            inject.invoke(im, down, 0)
            inject.invoke(im, up, 0)
        }.onFailure {
            android.util.Log.w("C207Back", "recents unavailable", it)
        }
    }
}

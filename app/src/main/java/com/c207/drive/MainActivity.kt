package com.c207.drive

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Process
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.geometry.WorkspaceGeometryEngine
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleState
import com.c207.drive.core.model.WorkspaceValidator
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
import com.c207.drive.shell.v3.ShellEvent
import com.c207.drive.shell.v3.ShellOverlayWindowHost
import com.c207.drive.shell.v3.ShellPanel
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.shell.v3.TransactionPhase
import com.c207.drive.shell.v3.VisibilityHysteresis
import com.c207.drive.vehicle.OemActionGate
import com.c207.drive.windowing.AppTaskController
import com.c207.drive.windowing.FreeformTaskController
import com.c207.drive.windowing.ZoneFrameOverlay
import com.c207.drive.windowing.ZoneTransitionVeilOverlay
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var settingsStore: DriveSettingsStore
    private lateinit var settings: DriveSettings
    private lateinit var cockpitStore: CockpitStore
    private lateinit var commandRouter: CommandRouter
    private lateinit var taskController: AppTaskController
    private lateinit var zoneFrameOverlay: ZoneFrameOverlay
    private lateinit var veilOverlay: ZoneTransitionVeilOverlay
    private lateinit var overlayHost: ShellOverlayWindowHost
    private lateinit var oemGate: OemActionGate
    private lateinit var mediaController: MediaSessionController
    private lateinit var eventBridge: EventCenterBridge
    private lateinit var telemetryController: TelemetryController

    private var layoutSnapshot = DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE
    private val musicVisibilityHysteresis = VisibilityHysteresis(holdMs = 220L, initial = ObservedVisibility.VISIBLE)
    private val motion = MotionChoreographer()

    private var navZoneBounds = Rect(14, 126, 1665, 882)
    private var mediaZoneBounds = Rect(1679, 126, 2386, 882)
    private var fullContentBounds = Rect(14, 126, 2386, 882)
    private var dockBounds = Rect(0, 0, 2400, 112)

    private var draftProfileId = BuiltInProfiles.ID_CITY_70_30
    private var draftPrimaryPercent = 70
    private var draftFullMusic = false

    private var activeCategory = AppCategory.ALL
    private var searchQuery = ""
    private var curatedApps = emptyList<CuratedAppEntry>()
    private val appIconCache = HashMap<String, Drawable?>()
    private var lastFocusedBeforeOverlay: View? = null
    private val snapBackHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val snapBackRunnable = object : Runnable {
        override fun run() {
            val st = cockpitStore.state
            if (!taskController.isOemPriorityActive() && st.activePanel == ShellPanel.NONE && st.maximizedZoneId == null) {
                val expected = mutableMapOf<String, Rect>()
                if (taskController.activePackageForZone("nav") != null && st.appliedSceneId != BuiltInProfiles.ID_MEDIA_100) {
                    expected["nav"] = navZoneBounds
                }
                if (taskController.activePackageForZone("media") != null && settings.fullMusicInZone && st.appliedSceneId != BuiltInProfiles.ID_FOCUS_100) {
                    expected["media"] = if (st.appliedSceneId == BuiltInProfiles.ID_MEDIA_100) fullContentBounds else mediaZoneBounds
                }
                if (expected.isNotEmpty()) {
                    (taskController as? FreeformTaskController)?.reconcileDriftedZones(expected)
                }
            }
            updateObservedMusicVisibility()
            updateTopClockAndConn()
            snapBackHandler.postDelayed(this, 1200L)
        }
    }

    // Shell & Overlay Views
    private lateinit var overlayScrim: View
    private lateinit var startMenuPanel: View
    private lateinit var scenePickerPanel: View
    private lateinit var vehicleCenterPanel: View
    private lateinit var quickControlsPanel: View
    private lateinit var settingsV3Panel: View
    private lateinit var workspaceStudioPanel: View
    private lateinit var appTargetPickerPanel: View

    // Dock Views
    private lateinit var dockBrand: View
    private lateinit var dockApps: View
    private lateinit var dockScene: View
    private lateinit var tvDockSceneLabel: TextView
    private lateinit var dockVehicle: View
    private lateinit var dockMediaPill: View
    private lateinit var dockIdleClockBar: View
    private lateinit var tvDockClock: TextView
    private lateinit var tvDockConn: TextView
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
    private lateinit var btnToggleMotionMode: Button
    private lateinit var tvSettingsDiagnostics: TextView
    private lateinit var tvTargetPickerPackage: TextView
    private lateinit var zoneGapNavMedia: View

    // Companion & Cockpit Views
    private lateinit var leftZonePlaceholder: View
    private lateinit var musicCompanionPanel: View
    private lateinit var vehicleZoneGap: View
    private lateinit var vehicleZoneCard: View
    private lateinit var tvCockpitSpeedPill: TextView
    private lateinit var tvActiveZoneLabel: TextView
    private lateinit var tvCanSummary: TextView
    private lateinit var tvSpeed: TextView
    private lateinit var tvWeather: TextView
    private lateinit var ivCover: ImageView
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
    private lateinit var gridStartApps: GridView

    // Vehicle Center & CAN Lab Views
    private lateinit var vehicleSignalsGroup: View
    private lateinit var canLabScroll: View
    private lateinit var btnToggleCanLab: Button
    private lateinit var tvVehDoorsValue: TextView
    private lateinit var tvVehDoorsQuality: TextView
    private lateinit var tvVehSpeedValue: TextView
    private lateinit var tvVehSpeedQuality: TextView
    private lateinit var tvVehRpmValue: TextView
    private lateinit var tvVehRpmQuality: TextView
    private lateinit var tvVehCamValue: TextView
    private lateinit var tvDiagnosticsInfo: TextView
    private lateinit var tvCanLiveLog: TextView

    // Quick Controls Views
    private lateinit var btnToggleStartup: Button
    private lateinit var btnToggleAccent: Button
    private lateinit var btnToggleSpeedSource: Button
    private lateinit var btnToggleStatusBar: Button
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
    private lateinit var tvPreviewZone3Dims: TextView
    private lateinit var seekZoneRatio: SeekBar
    private lateinit var btnToggleZone2MusicMode: Button
    private lateinit var tvStudioValidation: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settingsStore = DriveSettingsStore(this)
        settings = settingsStore.load().let { loaded ->
            if (loaded.hideStatusBar) loaded.copy(hideStatusBar = false).also { settingsStore.save(it) } else loaded
        }
        cockpitStore = CockpitStore(
            ShellStateV3(
                selectedSceneId = settings.activeProfileId,
                appliedSceneId = settings.activeProfileId,
                activeNavPackage = settings.defaultNavPackage
            )
        )
        taskController = FreeformTaskController()
        zoneFrameOverlay = ZoneFrameOverlay(this)
        veilOverlay = ZoneTransitionVeilOverlay(this)
        overlayHost = ShellOverlayWindowHost(this) { cockpitStore.onBackPressed() }
        oemGate = OemActionGate(this)
        commandRouter = CommandRouter(cockpitStore, createEffectHandler())

        bindViews()
        setupInsets()
        setupCoreControllers()
        setupDockListeners()
        setupWorkspaceListeners()
        setupStartMenuListeners()
        setupScenePickerListeners()
        setupVehicleCenterListeners()
        setupQuickControlsListeners()
        setupSettingsV3Listeners()
        setupWorkspaceStudioListeners()
        setupAppTargetPickerListeners()
        val shellDockView = findViewById<View>(R.id.shellDock)
        motion.animateCockpitEntrance(
            listOf(leftZonePlaceholder, musicCompanionPanel),
            shellDockView,
            cockpitStore.state.motionMode
        )
        motion.attachTactilePress(
            listOf<View>(
                findViewById(R.id.cardNaviYandex),
                findViewById(R.id.cardNavi2Gis),
                findViewById(R.id.cardNaviGoogle),
                findViewById(R.id.btnOpenMusicApp),
                findViewById(R.id.btnPlayPause),
                findViewById(R.id.btnSceneCity),
                findViewById(R.id.btnScene5050),
                findViewById(R.id.btnSceneInfo),
                findViewById(R.id.btnSceneFocus),
                findViewById(R.id.btnSceneMedia),
                findViewById(R.id.btnOpenSceneEditorFromPicker),
                btnToggleAccent,
                findViewById(R.id.btnQuickScreenOff),
                btnToggleMotionMode,
                findViewById(R.id.btnOpenAllSettings)
            )
        ) { cockpitStore.state.motionMode }
        overlayHost.attach(
            dock = shellDockView,
            scrim = overlayScrim,
            dockHeight = 0,
            topInset = 112
        )
        setupBackHandler()
        cockpitStore.addListener { state, slot ->
            syncOverlayViews(state)
            renderDockContextSlot(slot)
            applyThemeAndLabels()
        }
        applyStatusBarMode()
        applyThemeAndLabels()
        loadCuratedApps()

        // Start persistent car & media listeners across foreground/background transitions
        mediaController.start()
        eventBridge.start()
        telemetryController.start()
        snapBackHandler.postDelayed(snapBackRunnable, 1200L)

        if (settings.startupMode == StartupMode.DRIVING_7030) {
            window.decorView.postDelayed({
                commandRouter.dispatch(CockpitCommand.OpenApp(settings.defaultNavPackage, Destination.Zone("nav")))
            }, 600L)
        }
    }

    override fun onStart() {
        super.onStart()
        if (!cockpitStore.state.oemCameraActive) {
            overlayHost.setDockVisible(true)
        }
        updateTopClockAndConn()
        syncZoneFrames()
    }

    override fun onStop() {
        super.onStop()
        overlayHost.setDockVisible(false)
        zoneFrameOverlay.hideAll()
        veilOverlay.hideAllImmediate()
        (taskController as? FreeformTaskController)?.demoteOrphanedFreeformZones()
    }

    override fun onDestroy() {
        super.onDestroy()
        snapBackHandler.removeCallbacksAndMessages(null)
        mediaController.stop()
        eventBridge.stop()
        telemetryController.stop()
        overlayHost.release()
        veilOverlay.hideAllImmediate()
        zoneFrameOverlay.release()
        taskController.release()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && cockpitStore.onBackPressed()) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun bindViews() {
        overlayScrim = findViewById(R.id.overlayScrim)
        startMenuPanel = findViewById(R.id.startMenuPanel)
        scenePickerPanel = findViewById(R.id.scenePickerPanel)
        vehicleCenterPanel = findViewById(R.id.vehicleCenterPanel)
        quickControlsPanel = findViewById(R.id.quickControlsPanel)
        settingsV3Panel = findViewById(R.id.settingsV3Panel)
        workspaceStudioPanel = findViewById(R.id.workspaceStudioPanel)
        appTargetPickerPanel = findViewById(R.id.appTargetPickerPanel)

        dockBrand = findViewById(R.id.dockBrand)
        dockApps = findViewById(R.id.dockApps)
        dockScene = findViewById(R.id.dockScene)
        tvDockSceneLabel = findViewById(R.id.tvDockSceneLabel)
        dockVehicle = findViewById(R.id.dockVehicle)
        dockMediaPill = findViewById(R.id.dockMediaPill)
        dockIdleClockBar = findViewById(R.id.dockIdleClockBar)
        tvDockClock = findViewById(R.id.tvDockClock)
        tvDockConn = findViewById(R.id.tvDockConn)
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
        btnToggleMotionMode = findViewById(R.id.btnToggleMotionMode)
        tvSettingsDiagnostics = findViewById(R.id.tvSettingsDiagnostics)
        tvTargetPickerPackage = findViewById(R.id.tvTargetPickerPackage)
        zoneGapNavMedia = findViewById(R.id.zoneGapNavMedia)

        leftZonePlaceholder = findViewById(R.id.leftZonePlaceholder)
        musicCompanionPanel = findViewById(R.id.musicCompanionPanel)
        vehicleZoneGap = findViewById(R.id.vehicleZoneGap)
        vehicleZoneCard = findViewById(R.id.vehicleZoneCard)
        tvCockpitSpeedPill = findViewById(R.id.tvCockpitSpeedPill)
        tvActiveZoneLabel = findViewById(R.id.tvActiveZoneLabel)
        tvCanSummary = findViewById(R.id.tvCanSummary)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvWeather = findViewById(R.id.tvWeather)
        ivCover = findViewById(R.id.ivCover)
        tvTitle = findViewById(R.id.tvTitle)
        tvArtist = findViewById(R.id.tvArtist)
        seekTrack = findViewById(R.id.seekTrack)
        tvElapsed = findViewById(R.id.tvElapsed)
        tvDuration = findViewById(R.id.tvDuration)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnLike = findViewById(R.id.btnLike)
        btnDislike = findViewById(R.id.btnDislike)

        etStartSearch = findViewById(R.id.etStartSearch)
        gridStartApps = findViewById(R.id.gridStartApps)

        vehicleSignalsGroup = findViewById(R.id.vehicleSignalsGroup)
        canLabScroll = findViewById(R.id.canLabScroll)
        btnToggleCanLab = findViewById(R.id.btnToggleCanLab)
        tvVehDoorsValue = findViewById(R.id.tvVehDoorsValue)
        tvVehDoorsQuality = findViewById(R.id.tvVehDoorsQuality)
        tvVehSpeedValue = findViewById(R.id.tvVehSpeedValue)
        tvVehSpeedQuality = findViewById(R.id.tvVehSpeedQuality)
        tvVehRpmValue = findViewById(R.id.tvVehRpmValue)
        tvVehRpmQuality = findViewById(R.id.tvVehRpmQuality)
        tvVehCamValue = findViewById(R.id.tvVehCamValue)
        tvDiagnosticsInfo = findViewById(R.id.tvDiagnosticsInfo)
        tvCanLiveLog = findViewById(R.id.tvCanLiveLog)

        btnToggleStartup = findViewById(R.id.btnToggleStartup)
        btnToggleAccent = findViewById(R.id.btnToggleAccent)
        btnToggleSpeedSource = findViewById(R.id.btnToggleSpeedSource)
        btnToggleStatusBar = findViewById(R.id.btnToggleStatusBar)
        topVisorStrip = findViewById(R.id.topVisorStrip)
        vTopAccentBar = findViewById(R.id.vTopAccentBar)

        previewZone1 = findViewById(R.id.previewZone1)
        previewZone2 = findViewById(R.id.previewZone2)
        previewZone3 = findViewById(R.id.previewZone3)
        tvPreviewZone1Title = findViewById(R.id.tvPreviewZone1Title)
        tvPreviewZone1Dims = findViewById(R.id.tvPreviewZone1Dims)
        tvPreviewZone2Title = findViewById(R.id.tvPreviewZone2Title)
        tvPreviewZone2Dims = findViewById(R.id.tvPreviewZone2Dims)
        tvPreviewZone3Dims = findViewById(R.id.tvPreviewZone3Dims)
        seekZoneRatio = findViewById(R.id.seekZoneRatio)
        btnToggleZone2MusicMode = findViewById(R.id.btnToggleZone2MusicMode)
        tvStudioValidation = findViewById(R.id.tvStudioValidation)
    }

    private fun setupInsets() {
        val root = findViewById<View>(R.id.rootLayout)
        topVisorStrip.visibility = View.GONE
        root.setOnApplyWindowInsetsListener { _, insets ->
            val sys = insets.getInsets(WindowInsets.Type.systemBars())
            val effectiveSysTop = sys.top.coerceAtLeast(112)
            root.setPadding(sys.left, effectiveSysTop, sys.right, sys.bottom)
            topVisorStrip.visibility = View.GONE

            val b = windowManager.currentWindowMetrics.bounds
            layoutSnapshot = DisplayLayoutSnapshot(
                widthPx = b.width(),
                heightPx = b.height(),
                insetLeft = sys.left,
                insetTop = effectiveSysTop,
                insetRight = sys.right,
                insetBottom = sys.bottom,
                densityDpi = resources.configuration.densityDpi,
                statusBarHidden = false,
                dockHeightPx = 0
            )
            cockpitStore.dispatch(ShellEvent.LayoutSnapshotChanged(layoutSnapshot))
            overlayHost.updateInsets(layoutSnapshot.effectiveInsetTop, 0)

            val prevNavBounds = Rect(navZoneBounds)
            val contentArea = layoutSnapshot.contentArea()
            val dockArea = layoutSnapshot.dockBounds()
            val profile = BuiltInProfiles.byId(settings.activeProfileId, settings.defaultNavPackage, settings.fullMusicInZone, settings.customPrimaryPercent)
            val zones = layoutSnapshot.zoneRects(profile)
            val zoneRectMap = zones.associate { it.zoneId to Rect(it.left, it.top, it.right, it.bottom) }
            zoneRectMap["nav"]?.let { navZoneBounds = it }
            zoneRectMap["media"]?.let { mediaZoneBounds = it }
            fullContentBounds = Rect(contentArea.left, contentArea.top, contentArea.right, contentArea.bottom)
            dockBounds = Rect(dockArea.left, dockArea.top, dockArea.right, dockArea.bottom)
            updateWorkspaceWeights(profile)

            tvActiveZoneLabel.text = "Сцена: ${profile.title} · Навигатор"
            if (prevNavBounds != navZoneBounds && profile.zones.any { it.id == "nav" }) {
                (taskController as? FreeformTaskController)?.adoptAndResizeIfRunning("nav", settings.defaultNavPackage, navZoneBounds)
            }
            syncZoneFrames()
            updateObservedMusicVisibility()
            updateDiagnosticsView()
            insets
        }
    }

    private fun setupCoreControllers() {
        mediaController = MediaSessionController(this) { state -> renderMedia(state) }
        telemetryController = TelemetryController(
            context = this,
            speedSource = settings.speedSource,
            onStateChanged = {},
            onVehicleStateChanged = { vs -> renderVehicleState(vs) }
        )
        eventBridge = EventCenterBridge(
            context = this,
            onCanUpdated = { can -> telemetryController.updateCanState(can) },
            onWakeFromAcc = {
                if (settings.autoRestoreAfterAcc && !taskController.isOemPriorityActive()) {
                    taskController.ensureZoneGeometry("nav", navZoneBounds)
                }
            },
            onCameraStarted = {
                motion.cancelAll()
                veilOverlay.hideAllImmediate()
                taskController.setOemPriorityActive(true)
                telemetryController.onCamera360Changed(true)
                cockpitStore.dispatch(ShellEvent.OemCameraChanged(true))
                overlayHost.setDockVisible(false)
                zoneFrameOverlay.hideAll()
            },
            onCameraClosed = {
                taskController.setOemPriorityActive(false)
                telemetryController.onCamera360Changed(false)
                val wasActive = cockpitStore.state.oemCameraActive
                cockpitStore.dispatch(ShellEvent.OemCameraChanged(false))
                overlayHost.setDockVisible(true)
                if (wasActive && settings.autoRestoreAfter360) {
                    taskController.ensureZoneGeometry("nav", navZoneBounds)
                }
            },
            onKnobRotate = { dir ->
                val cur = currentFocus ?: window.decorView
                val next = cur.focusSearch(if (dir > 0) View.FOCUS_FORWARD else View.FOCUS_BACKWARD)
                next?.requestFocus()
            },
            onCanLogEvent = {
                if (vehicleCenterPanel.visibility == View.VISIBLE && canLabScroll.visibility == View.VISIBLE) {
                    tvCanLiveLog.text = eventBridge.getRecentLogs().joinToString("\n")
                }
            }
        )
    }

    private fun setupBackHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!cockpitStore.onBackPressed()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    private fun setupDockListeners() {
        dockBrand.setOnClickListener {
            motion.pulseAnchorTap(dockBrand, cockpitStore.state.motionMode)
            commandRouter.dispatch(CockpitCommand.ReturnToCockpit)
        }
        dockApps.setOnClickListener {
            motion.pulseAnchorTap(dockApps, cockpitStore.state.motionMode)
            lastFocusedBeforeOverlay = currentFocus
            commandRouter.dispatch(CockpitCommand.OpenApplications)
        }
        dockScene.setOnClickListener {
            motion.pulseAnchorTap(dockScene, cockpitStore.state.motionMode)
            lastFocusedBeforeOverlay = currentFocus
            commandRouter.dispatch(CockpitCommand.OpenScenePicker)
        }
        dockVehicle.setOnClickListener {
            motion.pulseAnchorTap(dockVehicle, cockpitStore.state.motionMode)
            lastFocusedBeforeOverlay = currentFocus
            commandRouter.dispatch(CockpitCommand.OpenVehicleCenter)
        }
        dockQuickControls.setOnClickListener {
            motion.pulseAnchorTap(dockQuickControls, cockpitStore.state.motionMode)
            lastFocusedBeforeOverlay = currentFocus
            commandRouter.dispatch(CockpitCommand.OpenQuickControls)
        }

        findViewById<View>(R.id.dockMediaInfo).setOnClickListener {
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
            if (cockpitStore.state.verifiedVehicleAlert != null) {
                commandRouter.dispatch(CockpitCommand.OpenVehicleCenter)
            }
        }

        findViewById<View>(R.id.dockCam360).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenOemCamera)
        }
        findViewById<View>(R.id.dockComand).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenOemComand)
        }
        findViewById<View>(R.id.dockClockBtn).setOnClickListener { expandSystemShade() }
        tvDockConn.setOnClickListener { expandSystemShade() }
    }

    private fun setupWorkspaceListeners() {
        findViewById<Button>(R.id.cardNaviYandex).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenApp("ru.yandex.yandexnavi", Destination.Zone("nav")))
        }
        findViewById<Button>(R.id.cardNavi2Gis).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenApp("ru.dublgis.dgismobile", Destination.Zone("nav")))
        }
        findViewById<Button>(R.id.cardNaviGoogle).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenApp("com.google.android.apps.maps", Destination.Zone("nav")))
        }

        findViewById<Button>(R.id.btnOpenMusicApp).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenApp("ru.yandex.music", Destination.Zone("media")))
        }
        findViewById<Button>(R.id.btnZone3VehicleCenter).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenVehicleCenter)
        }
        findViewById<ImageButton>(R.id.btnPrev).setOnClickListener { commandRouter.dispatch(CockpitCommand.MediaPrev) }
        btnPlayPause.setOnClickListener { commandRouter.dispatch(CockpitCommand.MediaPlayPause) }
        findViewById<ImageButton>(R.id.btnNext).setOnClickListener { commandRouter.dispatch(CockpitCommand.MediaNext) }
        btnLike.setOnClickListener { mediaController.sendLike() }
        btnDislike.setOnClickListener { mediaController.sendDislike() }

        seekTrack.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) mediaController.seekToPermille(p)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        val coverGesture = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                commandRouter.dispatch(CockpitCommand.OpenApp("ru.yandex.music", Destination.Zone("media")))
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) > abs(vy) && abs(vx) > 250f) {
                    commandRouter.dispatch(if (vx < 0) CockpitCommand.MediaNext else CockpitCommand.MediaPrev)
                    return true
                }
                return false
            }
        })
        findViewById<View>(R.id.coverFrame).setOnTouchListener { _, ev ->
            coverGesture.onTouchEvent(ev)
            true
        }

        // Outside tap on dimmed scrim closes active panel
        overlayScrim.setOnClickListener { commandRouter.dispatch(CockpitCommand.ClosePanels) }
    }

    private fun setupStartMenuListeners() {
        findViewById<ImageButton>(R.id.btnCloseStartMenu).setOnClickListener { commandRouter.dispatch(CockpitCommand.ClosePanels) }

        findViewById<Button>(R.id.favNavi).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenApp(settings.defaultNavPackage, Destination.Zone("nav")))
        }
        findViewById<Button>(R.id.favMusic).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenApp("ru.yandex.music", Destination.AskUser))
        }
        findViewById<Button>(R.id.favVehicle).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenVehicleCenter)
        }
        findViewById<Button>(R.id.favCam360).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenOemCamera)
        }
        findViewById<Button>(R.id.favDsp).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
            oemGate.openDsp()
        }
        findViewById<Button>(R.id.favComand).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenOemComand)
        }
        findViewById<Button>(R.id.favZlink).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
            oemGate.openZlink()
        }
        findViewById<Button>(R.id.favOptions).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenQuickControls)
        }

        findViewById<Button>(R.id.catAll).setOnClickListener { activeCategory = AppCategory.ALL; refreshDrawerGrid() }
        findViewById<Button>(R.id.catNavi).setOnClickListener { activeCategory = AppCategory.NAVI; refreshDrawerGrid() }
        findViewById<Button>(R.id.catMedia).setOnClickListener { activeCategory = AppCategory.MEDIA; refreshDrawerGrid() }
        findViewById<Button>(R.id.catAuto).setOnClickListener { activeCategory = AppCategory.AUTO; refreshDrawerGrid() }

        etStartSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim().orEmpty()
                refreshDrawerGrid()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun setupVehicleCenterListeners() {
        findViewById<ImageButton>(R.id.btnCloseVehicleCenter).setOnClickListener { commandRouter.dispatch(CockpitCommand.ClosePanels) }
        findViewById<Button>(R.id.btnVehComand).setOnClickListener { commandRouter.dispatch(CockpitCommand.OpenOemComand) }
        findViewById<Button>(R.id.btnVehCam360).setOnClickListener { commandRouter.dispatch(CockpitCommand.OpenOemCamera) }
        findViewById<Button>(R.id.btnVehDsp).setOnClickListener { oemGate.openDsp() }
        findViewById<Button>(R.id.btnVehZlink).setOnClickListener { oemGate.openZlink() }

        btnToggleCanLab.setOnClickListener {
            val showLab = canLabScroll.visibility != View.VISIBLE
            if (showLab) {
                motion.crossFadeViews(vehicleSignalsGroup, canLabScroll, cockpitStore.state.motionMode)
            } else {
                motion.crossFadeViews(canLabScroll, vehicleSignalsGroup, cockpitStore.state.motionMode)
            }
            btnToggleCanLab.text = if (showLab) "ВЕРНУТЬСЯ К СИГНАЛАМ" else "ОТКРЫТЬ CAN LAB И ДИАГНОСТИКУ"
            if (showLab) {
                updateDiagnosticsView()
                val logs = eventBridge.getRecentLogs()
                if (logs.isNotEmpty()) tvCanLiveLog.text = logs.joinToString("\n")
            }
        }
    }

    private fun setupScenePickerListeners() {
        findViewById<ImageButton>(R.id.btnCloseScenePicker).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        findViewById<Button>(R.id.btnSceneCity).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.SwitchScene(BuiltInProfiles.ID_CITY_70_30))
        }
        findViewById<Button>(R.id.btnScene5050).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.SwitchScene(BuiltInProfiles.ID_SPLIT_50_50))
        }
        findViewById<Button>(R.id.btnSceneInfo).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.SwitchScene(BuiltInProfiles.ID_INFO_50_25_25))
        }
        findViewById<Button>(R.id.btnSceneFocus).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.SwitchScene(BuiltInProfiles.ID_FOCUS_100))
        }
        findViewById<Button>(R.id.btnSceneMedia).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.SwitchScene(BuiltInProfiles.ID_MEDIA_100))
        }
        findViewById<Button>(R.id.btnOpenSceneEditorFromPicker).setOnClickListener {
            draftProfileId = settings.activeProfileId
            draftPrimaryPercent = settings.customPrimaryPercent
            draftFullMusic = settings.fullMusicInZone
            refreshStudioPreview()
            commandRouter.dispatch(CockpitCommand.OpenSceneEditor)
        }
    }

    private fun setupQuickControlsListeners() {
        findViewById<ImageButton>(R.id.btnCloseQuickControls).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        btnToggleAccent.setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ToggleTheme)
        }
        findViewById<Button>(R.id.btnQuickScreenOff).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ScreenOff)
        }
        btnToggleMotionMode.setOnClickListener {
            val values = MotionMode.values()
            val cur = cockpitStore.state.motionMode
            val next = values[(values.indexOf(cur) + 1) % values.size]
            commandRouter.dispatch(CockpitCommand.SetMotionMode(next))
        }
        findViewById<Button>(R.id.btnOpenAllSettings).setOnClickListener {
            updateDiagnosticsView()
            commandRouter.dispatch(CockpitCommand.OpenSettings)
        }
    }

    private fun setupSettingsV3Listeners() {
        findViewById<ImageButton>(R.id.btnCloseSettingsV3).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ClosePanels)
        }
        btnToggleStatusBar.setOnClickListener {
            commandRouter.dispatch(CockpitCommand.ToggleStatusBar)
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
        findViewById<Button>(R.id.btnQuickAndroidSettings).setOnClickListener {
            oemGate.openZxwSettings()
        }
        findViewById<Button>(R.id.btnOpenSceneEditorFromSettings).setOnClickListener {
            draftProfileId = settings.activeProfileId
            draftPrimaryPercent = settings.customPrimaryPercent
            draftFullMusic = settings.fullMusicInZone
            refreshStudioPreview()
            commandRouter.dispatch(CockpitCommand.OpenSceneEditor)
        }
        findViewById<Button>(R.id.btnQuickCanLab).setOnClickListener {
            commandRouter.dispatch(CockpitCommand.OpenVehicleCenter)
            canLabScroll.visibility = View.VISIBLE
            vehicleSignalsGroup.visibility = View.GONE
            btnToggleCanLab.text = "ВЕРНУТЬСЯ К СИГНАЛАМ"
            updateDiagnosticsView()
        }
    }

    private fun setupAppTargetPickerListeners() {
        findViewById<Button>(R.id.btnTargetLeftZone).setOnClickListener {
            val pkg = cockpitStore.state.pendingTargetPackage ?: return@setOnClickListener
            commandRouter.dispatch(CockpitCommand.OpenApp(pkg, Destination.Zone("nav")))
        }
        findViewById<Button>(R.id.btnTargetRightZone).setOnClickListener {
            val pkg = cockpitStore.state.pendingTargetPackage ?: return@setOnClickListener
            commandRouter.dispatch(CockpitCommand.OpenApp(pkg, Destination.Zone("media")))
        }
        findViewById<Button>(R.id.btnTargetFullscreen).setOnClickListener {
            val pkg = cockpitStore.state.pendingTargetPackage ?: return@setOnClickListener
            commandRouter.dispatch(CockpitCommand.OpenApp(pkg, Destination.Fullscreen))
        }
    }

    private fun setupWorkspaceStudioListeners() {
        findViewById<ImageButton>(R.id.btnCloseWorkspaceStudio).setOnClickListener { cockpitStore.onBackPressed() }
        findViewById<Button>(R.id.btnStudioCancel).setOnClickListener { cockpitStore.onBackPressed() }

        findViewById<Button>(R.id.btnPreset7030).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_CITY_70_30
            draftPrimaryPercent = 70
            refreshStudioPreview()
        }
        findViewById<Button>(R.id.btnPreset8020).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_FOCUS_100
            draftPrimaryPercent = 100
            draftFullMusic = false
            refreshStudioPreview()
        }
        findViewById<Button>(R.id.btnPreset502525).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_INFO_50_25_25
            draftPrimaryPercent = 50
            refreshStudioPreview()
        }
        findViewById<Button>(R.id.btnPresetCustom).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_CUSTOM
            refreshStudioPreview()
        }

        findViewById<Button>(R.id.btnRatioMinus).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_CUSTOM
            draftPrimaryPercent = (draftPrimaryPercent - 5).coerceIn(50, 80)
            refreshStudioPreview()
        }
        findViewById<Button>(R.id.btnRatioPlus).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_CUSTOM
            draftPrimaryPercent = (draftPrimaryPercent + 5).coerceIn(50, 80)
            refreshStudioPreview()
        }

        seekZoneRatio.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    draftProfileId = BuiltInProfiles.ID_CUSTOM
                    draftPrimaryPercent = (50 + progress).coerceIn(50, 80)
                    refreshStudioPreview()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })

        btnToggleZone2MusicMode.setOnClickListener {
            draftFullMusic = !draftFullMusic
            refreshStudioPreview()
        }

        findViewById<Button>(R.id.btnStudioReset).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_CITY_70_30
            draftPrimaryPercent = 70
            draftFullMusic = false
            refreshStudioPreview()
        }

        findViewById<Button>(R.id.btnStudioApply).setOnClickListener {
            settings = settings.copy(
                activeProfileId = draftProfileId,
                customPrimaryPercent = draftPrimaryPercent,
                fullMusicInZone = draftFullMusic
            )
            settingsStore.save(settings)
            commandRouter.dispatch(CockpitCommand.SwitchScene(draftProfileId))
        }
    }

    private fun refreshStudioPreview() {
        val profile = BuiltInProfiles.byId(draftProfileId, settings.defaultNavPackage, draftFullMusic, draftPrimaryPercent)
        val rects = layoutSnapshot.zoneRects(profile)
        val fractions = profile.zones.map { it.fractionPercent }
        val validation = WorkspaceValidator.validate(profile.zones, rects)

        seekZoneRatio.progress = (fractions.firstOrNull()?.minus(50) ?: 20).coerceIn(0, 30)
        btnToggleZone2MusicMode.text = if (draftFullMusic) {
            "Зона 2: Полная Яндекс Музыка"
        } else {
            "Зона 2: Mini Media (Виджет)"
        }

        val z1 = rects.getOrNull(0)
        val z2 = rects.getOrNull(1)
        val z3 = rects.getOrNull(2)

        if (z1 != null) {
            (previewZone1.layoutParams as LinearLayout.LayoutParams).weight = fractions[0].toFloat()
            tvPreviewZone1Title.text = "Зона 1 · Навигатор"
            tvPreviewZone1Dims.text = "${fractions[0]}% · ${z1.widthPx}×${z1.heightPx} px (${z1.widthDp.toInt()} dp)"
        }
        if (z2 != null) {
            (previewZone2.layoutParams as LinearLayout.LayoutParams).weight = fractions[1].toFloat()
            tvPreviewZone2Title.text = if (draftFullMusic && profile.zones[1].content is ContentSpec.AndroidApp) {
                "Зона 2 · Я.Музыка App"
            } else {
                "Зона 2 · Mini Media"
            }
            tvPreviewZone2Dims.text = "${fractions[1]}% · ${z2.widthPx}×${z2.heightPx} px (${z2.widthDp.toInt()} dp)"
        }
        if (z3 != null) {
            previewZone3.visibility = View.VISIBLE
            (previewZone3.layoutParams as LinearLayout.LayoutParams).weight = fractions[2].toFloat()
            tvPreviewZone3Dims.text = "${fractions[2]}% · ${z3.widthPx}×${z3.heightPx} px (${z3.widthDp.toInt()} dp)"
        } else {
            previewZone3.visibility = View.GONE
        }
        previewZone1.requestLayout()
        previewZone2.requestLayout()
        previewZone3.requestLayout()

        if (validation.valid) {
            tvStudioValidation.text = "Геометрия проверена · minWidthDp соблюдён"
            tvStudioValidation.setTextColor(getColor(R.color.positive))
        } else {
            tvStudioValidation.text = "Предупреждение: ${validation.reason} (рекомендуется Mini Media)"
            tvStudioValidation.setTextColor(getColor(R.color.warning))
        }
    }

    private fun createEffectHandler(): CockpitEffectHandler = object : CockpitEffectHandler {
        override fun applyScene(sceneId: String, generation: Long) {
            applySceneV3(sceneId, generation, launchApps = true)
        }

        override fun launchAppInZone(zoneId: String, packageName: String): CommandProgress {
            val targetBounds = when {
                zoneId == "media" && cockpitStore.state.appliedSceneId == BuiltInProfiles.ID_MEDIA_100 -> fullContentBounds
                zoneId == "media" -> mediaZoneBounds
                else -> navZoneBounds
            }
            if (zoneId == "nav") {
                settings = settings.copy(defaultNavPackage = packageName)
                settingsStore.save(settings)
            }
            val profile = BuiltInProfiles.byId(
                cockpitStore.state.appliedSceneId,
                settings.defaultNavPackage,
                settings.fullMusicInZone,
                settings.customPrimaryPercent
            )
            val allowedZones = profile.zones.map { it.id }.toSet()
            val appLabel = when (packageName) {
                "ru.yandex.yandexnavi" -> "Яндекс Навигатор"
                "ru.yandex.music" -> "Яндекс Музыка"
                "ru.dublgis.dgismobile" -> "2ГИС"
                "com.google.android.apps.maps" -> "Google Карты"
                else -> curatedApps.firstOrNull { it.packageName == packageName }?.displayLabel ?: packageName
            }
            veilOverlay.showVeil(zoneId, targetBounds, label = appLabel, mode = cockpitStore.state.motionMode)
            val res = taskController.placeAppInZone(this@MainActivity, zoneId, packageName, null, targetBounds) {
                (taskController as? FreeformTaskController)?.bringZonesToFront(this@MainActivity, allowedZones, focusZoneId = zoneId)
                syncZoneFrames()
                veilOverlay.dismissVeil(zoneId, cockpitStore.state.motionMode)
                updateObservedMusicVisibility()
                updateDiagnosticsView()
            }
            snapBackHandler.postDelayed({
                (taskController as? FreeformTaskController)?.bringZonesToFront(this@MainActivity, allowedZones, focusZoneId = zoneId)
                syncZoneFrames()
                veilOverlay.dismissVeil(zoneId, cockpitStore.state.motionMode)
            }, 420L)
            syncZoneFrames()
            return if (res.success) CommandProgress.EXECUTING else CommandProgress.FAILED
        }

        override fun launchAppFullscreen(packageName: String): CommandProgress {
            zoneFrameOverlay.hideAll()
            oemGate.launchFullPackage(packageName)
            return CommandProgress.COMMITTED
        }

        override fun maximizeZone(zoneId: String): CommandProgress {
            val res = taskController.resizeZone(zoneId, fullContentBounds)
            syncZoneFrames()
            updateObservedMusicVisibility()
            return if (res.success) CommandProgress.COMMITTED else CommandProgress.DEGRADED
        }

        override fun restoreZone(zoneId: String): CommandProgress {
            val targetBounds = if (zoneId == "media") mediaZoneBounds else navZoneBounds
            val res = taskController.resizeZone(zoneId, targetBounds)
            syncZoneFrames()
            updateObservedMusicVisibility()
            return if (res.success) CommandProgress.COMMITTED else CommandProgress.DEGRADED
        }

        override fun openOemCamera(): Boolean {
            zoneFrameOverlay.hideAll()
            oemGate.openCamera360()
            return true
        }

        override fun openOemComand(): Boolean {
            zoneFrameOverlay.hideAll()
            oemGate.openComand()
            return true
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
            oemGate.triggerScreenOff()
        }

        override fun toggleStatusBar() {
            btnToggleStatusBar.text = "Верхний Command Bar (112 px)"
        }
    }

    private fun updateObservedMusicVisibility(immediate: Boolean = false) {
        val st = cockpitStore.state
        if (st.oemCameraActive) return
        val hasMediaZone = st.appliedSceneId != BuiltInProfiles.ID_FOCUS_100 && st.maximizedZoneId == null
        val targetMediaBounds = if (st.appliedSceneId == BuiltInProfiles.ID_MEDIA_100) fullContentBounds else mediaZoneBounds
        val observed = if (!hasMediaZone) {
            ObservedVisibility.HIDDEN
        } else if (settings.fullMusicInZone && taskController.activePackageForZone("media") == "ru.yandex.music") {
            taskController.observePackageVisibility("ru.yandex.music", targetMediaBounds)
        } else {
            // Native Mini Media widget is directly visible on screen
            ObservedVisibility.VISIBLE
        }
        val now = System.currentTimeMillis()
        val stable = if (immediate) {
            musicVisibilityHysteresis.forceImmediate(observed, now)
        } else {
            musicVisibilityHysteresis.update(observed, now)
        }
        cockpitStore.dispatch(ShellEvent.MusicVisibilityObserved(stable))
    }

    private fun renderDockContextSlot(slot: ContextSlotState) {
        val mode = cockpitStore.state.motionMode
        val showMedia = slot.kind == ContextSlotKind.MEDIA || slot.kind == ContextSlotKind.MEDIA_RETURN
        val showStatus = slot.kind == ContextSlotKind.VERIFIED_VEHICLE_ALERT ||
            slot.kind == ContextSlotKind.SCENE_TRANSITION ||
            slot.kind == ContextSlotKind.VOLUME

        if (showMedia) {
            if (slot.kind == ContextSlotKind.MEDIA_RETURN) {
                tvDockTrack.text = "Вернуть музыку"
                tvDockArtist.text = slot.subtitle.ifBlank { "Яндекс Музыка" }
            }
            motion.showCapsule(dockMediaPill, mode)
        } else {
            motion.hideCapsule(dockMediaPill, mode)
        }

        if (showStatus) {
            tvContextTitle.text = slot.title
            tvContextSubtitle.text = slot.subtitle
            motion.showCapsule(dockStatusCapsule, mode)
        } else {
            motion.hideCapsule(dockStatusCapsule, mode)
        }

        if (!showMedia && !showStatus) {
            motion.showCapsule(dockIdleClockBar, mode)
        } else {
            motion.hideCapsule(dockIdleClockBar, mode)
        }
    }

    private fun syncOverlayViews(state: ShellStateV3 = cockpitStore.state) {
        val p = state.activePanel
        val allPanels = listOf(
            startMenuPanel,
            scenePickerPanel,
            vehicleCenterPanel,
            quickControlsPanel,
            settingsV3Panel,
            workspaceStudioPanel,
            appTargetPickerPanel
        )
        val targetView: View? = when (p) {
            ShellPanel.APPLICATIONS -> startMenuPanel
            ShellPanel.SCENE_PICKER -> scenePickerPanel
            ShellPanel.VEHICLE_CENTER -> vehicleCenterPanel
            ShellPanel.QUICK_CONTROLS -> quickControlsPanel
            ShellPanel.SETTINGS -> settingsV3Panel
            ShellPanel.SCENE_EDITOR -> workspaceStudioPanel
            ShellPanel.APP_TARGET_PICKER -> appTargetPickerPanel
            else -> null
        }
        val pivotX = when (p) {
            ShellPanel.APPLICATIONS -> 0.12f
            ShellPanel.SCENE_PICKER -> 0.28f
            ShellPanel.QUICK_CONTROLS -> 0.92f
            else -> 0.5f
        }

        if (targetView == null) {
            motion.hideAllPanels(allPanels, overlayScrim, state.motionMode) {
                if (cockpitStore.state.activePanel == ShellPanel.NONE) {
                    overlayHost.setPanelsVisible(false)
                }
            }
        } else {
            overlayHost.setPanelsVisible(true)
            for (panel in allPanels) {
                if (panel !== targetView && panel.visibility == View.VISIBLE) {
                    motion.transitionOutPanel(panel, state.motionMode)
                }
            }
            motion.showPanel(targetView, overlayScrim, state.motionMode, pivotX)
        }

        if (p == ShellPanel.APP_TARGET_PICKER) {
            tvTargetPickerPackage.text = state.pendingTargetPackage ?: ""
        }

        dockBrand.isSelected = p == ShellPanel.NONE
        dockApps.isSelected = p == ShellPanel.APPLICATIONS
        dockScene.isSelected = p == ShellPanel.SCENE_PICKER || p == ShellPanel.SCENE_EDITOR
        dockVehicle.isSelected = p == ShellPanel.VEHICLE_CENTER
        dockQuickControls.isSelected = p == ShellPanel.QUICK_CONTROLS || p == ShellPanel.SETTINGS

        if (p == ShellPanel.VEHICLE_CENTER || p == ShellPanel.SETTINGS) {
            updateDiagnosticsView()
        }
        if (p == ShellPanel.NONE) {
            lastFocusedBeforeOverlay?.requestFocus()
            val allowedZones = BuiltInProfiles.byId(
                state.appliedSceneId,
                settings.defaultNavPackage,
                settings.fullMusicInZone,
                settings.customPrimaryPercent
            ).zones.map { it.id }.toSet()
            snapBackHandler.postDelayed({
                if (cockpitStore.state.activePanel == ShellPanel.NONE && !cockpitStore.state.oemCameraActive) {
                    (taskController as? FreeformTaskController)?.bringZonesToFront(this, allowedZones)
                }
            }, 220L)
        }
        syncZoneFrames()
    }

    private fun syncZoneFrames() {
        val st = cockpitStore.state
        if (st.oemCameraActive || st.activePanel != ShellPanel.NONE) {
            zoneFrameOverlay.hideAll()
            return
        }
        val profile = BuiltInProfiles.byId(st.appliedSceneId, settings.defaultNavPackage, settings.fullMusicInZone, settings.customPrimaryPercent)
        val hasNavZone = profile.zones.any { it.id == "nav" }
        val navPkg = taskController.activePackageForZone("nav")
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
        val hasMediaZone = profile.zones.any { it.id == "media" } && st.maximizedZoneId == null
        if (hasMediaZone && mediaPkg != null && mediaZoneBounds.width() >= 540) {
            val mediaTarget = if (st.appliedSceneId == BuiltInProfiles.ID_MEDIA_100) fullContentBounds else mediaZoneBounds
            zoneFrameOverlay.showForZone("media", mediaTarget, cornerRadiusPx = 26f)
        } else {
            zoneFrameOverlay.hideZone("media")
        }
    }

    private fun applySceneV3(sceneId: String, generation: Long, launchApps: Boolean = false) {
        settings = settings.copy(activeProfileId = sceneId)
        settingsStore.save(settings)
        cockpitStore.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.APPLYING))
        applyThemeAndLabels()

        val profile = BuiltInProfiles.byId(sceneId, settings.defaultNavPackage, settings.fullMusicInZone, settings.customPrimaryPercent)
        val zones = layoutSnapshot.zoneRects(profile)
        val zoneRectMap = zones.associate { it.zoneId to Rect(it.left, it.top, it.right, it.bottom) }
        zoneRectMap["nav"]?.let { r ->
            navZoneBounds = r
            tvActiveZoneLabel.text = "Сцена: ${profile.title} · Навигатор"
        }
        zoneRectMap["media"]?.let { r ->
            mediaZoneBounds = r
        }
        updateWorkspaceWeights(profile)
        motion.animateSceneZoneCards(listOf(leftZonePlaceholder, musicCompanionPanel, vehicleZoneCard), cockpitStore.state.motionMode)
        syncZoneFrames()

        val allowedZones = profile.zones.map { it.id }.toSet()
        if (launchApps) {
            // Resize any already-running zone apps (both nav and user-opened media) without relaunching
            if (allowedZones.contains("nav") && taskController.activePackageForZone("nav") != null) {
                taskController.ensureZoneGeometry("nav", navZoneBounds)
            }
            if (allowedZones.contains("media") && taskController.activePackageForZone("media") != null) {
                val targetMedia = if (sceneId == BuiltInProfiles.ID_MEDIA_100) fullContentBounds else mediaZoneBounds
                taskController.ensureZoneGeometry("media", targetMedia)
            }

            val missingAppZones = profile.zones.mapNotNull { z ->
                val app = z.content as? ContentSpec.AndroidApp ?: return@mapNotNull null
                if (taskController.activePackageForZone(z.id) != null) return@mapNotNull null
                z.id to app
            }
            if (missingAppZones.isNotEmpty()) {
                cockpitStore.dispatch(ShellEvent.TransactionUpdated(generation, TransactionPhase.VERIFYING))
                for ((zid, app) in missingAppZones) {
                    val r = zoneRectMap[zid] ?: continue
                    veilOverlay.showVeil(zid, r, label = app.packageName, mode = cockpitStore.state.motionMode)
                }
                taskController.reconcileZones(this, missingAppZones, zoneRectMap) { results ->
                    val allOk = results.isNotEmpty() && results.all { it.success }
                    cockpitStore.dispatch(
                        ShellEvent.TransactionUpdated(
                            generation = generation,
                            phase = if (allOk) TransactionPhase.COMMITTED else TransactionPhase.DEGRADED,
                            appliedSceneId = sceneId,
                            detail = if (allOk) "verified" else "partial_degraded"
                        )
                    )
                    (taskController as? FreeformTaskController)?.bringZonesToFront(this, allowedZones)
                    syncZoneFrames()
                    for ((zid, _) in missingAppZones) {
                        veilOverlay.dismissVeil(zid, cockpitStore.state.motionMode)
                    }
                    updateObservedMusicVisibility(immediate = true)
                    updateDiagnosticsView()
                }
            } else if (allowedZones.none { taskController.activePackageForZone(it) != null }) {
                // e.g. Музыка 100% with native Mini Media: bring MainActivity in front of any old freeform nav
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                cockpitStore.dispatch(
                    ShellEvent.TransactionUpdated(generation, TransactionPhase.COMMITTED, appliedSceneId = sceneId)
                )
                syncZoneFrames()
                updateObservedMusicVisibility(immediate = true)
            } else {
                snapBackHandler.postDelayed({
                    if (cockpitStore.state.activePanel == ShellPanel.NONE && !cockpitStore.state.oemCameraActive) {
                        (taskController as? FreeformTaskController)?.bringZonesToFront(this, allowedZones)
                        syncZoneFrames()
                    }
                }, 220L)
                cockpitStore.dispatch(
                    ShellEvent.TransactionUpdated(generation, TransactionPhase.COMMITTED, appliedSceneId = sceneId)
                )
                syncZoneFrames()
                updateObservedMusicVisibility(immediate = true)
            }
        } else {
            if (allowedZones.contains("nav")) {
                taskController.ensureZoneGeometry("nav", navZoneBounds)
            }
            if (allowedZones.contains("media") && taskController.activePackageForZone("media") != null) {
                val targetMedia = if (sceneId == BuiltInProfiles.ID_MEDIA_100) fullContentBounds else mediaZoneBounds
                taskController.ensureZoneGeometry("media", targetMedia)
            }
            (taskController as? FreeformTaskController)?.bringZonesToFront(this, allowedZones)
            cockpitStore.dispatch(
                ShellEvent.TransactionUpdated(generation, TransactionPhase.COMMITTED, appliedSceneId = sceneId)
            )
            syncZoneFrames()
            updateObservedMusicVisibility(immediate = true)
        }
    }

    private fun updateWorkspaceWeights(profile: com.c207.drive.core.model.WorkspaceProfile) {
        val navZone = profile.zones.firstOrNull { it.id == "nav" }
        val mediaZone = profile.zones.firstOrNull { it.id == "media" }
        val vehZone = profile.zones.firstOrNull { it.id == "vehicle" }

        if (navZone != null) {
            leftZonePlaceholder.visibility = View.VISIBLE
            (leftZonePlaceholder.layoutParams as LinearLayout.LayoutParams).weight = navZone.fractionPercent.toFloat()
        } else {
            leftZonePlaceholder.visibility = View.GONE
        }

        if (mediaZone != null) {
            zoneGapNavMedia.visibility = if (navZone != null) View.VISIBLE else View.GONE
            musicCompanionPanel.visibility = View.VISIBLE
            (musicCompanionPanel.layoutParams as LinearLayout.LayoutParams).weight = mediaZone.fractionPercent.toFloat()
        } else {
            zoneGapNavMedia.visibility = View.GONE
            musicCompanionPanel.visibility = View.GONE
        }

        if (vehZone != null) {
            vehicleZoneGap.visibility = View.VISIBLE
            vehicleZoneCard.visibility = View.VISIBLE
            (vehicleZoneCard.layoutParams as LinearLayout.LayoutParams).weight = vehZone.fractionPercent.toFloat()
        } else {
            vehicleZoneGap.visibility = View.GONE
            vehicleZoneCard.visibility = View.GONE
        }

        leftZonePlaceholder.requestLayout()
        musicCompanionPanel.requestLayout()
        vehicleZoneCard.requestLayout()
    }

    private fun applyThemeAndLabels() {
        val profile = BuiltInProfiles.byId(settings.activeProfileId, settings.defaultNavPackage, settings.fullMusicInZone, settings.customPrimaryPercent)
        tvDockSceneLabel.text = "Сцена · ${profile.title.substringBefore(" ")}"

        btnToggleStartup.text = if (settings.startupMode == StartupMode.DASHBOARD) "Старт: Cockpit" else "Старт: 70/30"
        btnToggleAccent.text = when (settings.accentTheme) {
            AccentTheme.NTG_AMBER -> "Акцент: Янтарь NTG"
            AccentTheme.AMG_ICE -> "Акцент: Лёд AMG"
            AccentTheme.POLAR_WHITE -> "Акцент: Белый"
        }
        btnToggleSpeedSource.text = when (settings.speedSource) {
            SpeedSource.AUTO_CAN_GPS -> "Скорость: CAN + GPS"
            SpeedSource.GPS_ONLY -> "Скорость: GPS"
            SpeedSource.HIDDEN -> "Скорость: Скрыта"
        }
        btnToggleStatusBar.text = "Верхний Command Bar (112 px)"
        btnToggleMotionMode.text = when (cockpitStore.state.motionMode) {
            MotionMode.FULL -> "Анимации: Полные"
            MotionMode.REDUCED -> "Анимации: Сниженные"
            MotionMode.OFF -> "Анимации: Выкл"
        }
        val color = settings.accentTheme.hexColor
        tvDockEmblem.setTextColor(color)
        vTopAccentBar.setBackgroundColor(color)
        vTopBarAmberLine.setBackgroundColor(color)
        seekTrack.progressTintList = android.content.res.ColorStateList.valueOf(color)
        seekTrack.thumbTintList = android.content.res.ColorStateList.valueOf(color)
    }

    private fun applyStatusBarMode() {
        val controller = window.insetsController ?: return
        // Always keep system status bar visible on ZXW Android 14 so freeform child tasks
        // never cause 0 <-> 112px inset oscillation on focus switch.
        controller.show(WindowInsets.Type.statusBars())
    }

    private fun renderMedia(s: MediaUiState) {
        tvTitle.text = s.title
        tvArtist.text = s.subtitle
        if (s.cover != null) {
            if (tvTitle.text != s.title) {
                motion.animateMediaArtFade(ivCover, cockpitStore.state.motionMode)
            }
            ivCover.setImageBitmap(s.cover)
            ivDockCover.setImageBitmap(s.cover)
        } else {
            ivCover.setImageDrawable(null)
            ivDockCover.setImageDrawable(null)
        }
        seekTrack.progress = s.progressPermille
        tvElapsed.text = s.elapsedLabel
        tvDuration.text = s.durationLabel

        val playIcon = if (s.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        btnPlayPause.setImageResource(playIcon)
        btnDockPlayPause.setImageResource(playIcon)

        motion.animateVisibility(btnLike, s.hasLike, cockpitStore.state.motionMode)
        motion.animateVisibility(btnDislike, s.hasDislike, cockpitStore.state.motionMode)

        tvDockTrack.text = s.title
        tvDockArtist.text = s.subtitle
        cockpitStore.dispatch(ShellEvent.MediaPlaybackChanged(s.isPlaying, s.title, s.subtitle))
    }

    private fun renderVehicleState(vs: VehicleState) {
        val spdText = if (vs.speedKmh.value != null && vs.speedKmh.quality != SignalQuality.UNAVAILABLE) {
            "${vs.speedKmh.value} км/ч"
        } else {
            "— км/ч"
        }
        val weatherText = if (vs.weatherLabel.isNotEmpty()) vs.weatherLabel else "--°C"
        tvSpeed.text = spdText
        tvWeather.text = weatherText
        tvCockpitSpeedPill.text = "$spdText · $weatherText"

        // Honest Vehicle Center signals (never invent P or closed doors)
        tvVehDoorsValue.text = "—"
        tvVehDoorsQuality.text = "НЕТ ДАННЫХ · ТРЕБУЕТ CAN"

        tvVehSpeedValue.text = spdText
        tvVehSpeedQuality.text = when (vs.parkGear.quality) {
            SignalQuality.VALID -> if (vs.parkGear.value == true) "СЕЛЕКТОР: P" else "СЕЛЕКТОР: ДВИЖЕНИЕ"
            else -> "СЕЛЕКТОР P: НЕ ОПРЕДЕЛЕНО"
        }

        if (vs.rpm.value != null && vs.rpm.quality != SignalQuality.UNAVAILABLE) {
            tvVehRpmValue.text = "${vs.rpm.value} об/мин"
            tvVehRpmQuality.text = "${vs.rpm.source} · ${vs.rpm.quality.name}"
        } else {
            tvVehRpmValue.text = "—"
            tvVehRpmQuality.text = "CAN · ОЖИДАНИЕ СИГНАЛА"
        }

        tvVehCamValue.text = if (vs.camera360Active.value == true) "АКТИВНА" else "ZXW"

        val summaryParts = mutableListOf<String>()
        if (vs.speedKmh.isUsable()) summaryParts.add("${vs.speedKmh.value} км/ч")
        if (vs.rpm.isUsable()) summaryParts.add("${vs.rpm.value} об/мин")
        if (vs.rawCanHex.value != null) summaryParts.add("CAN OK")
        tvCanSummary.text = if (summaryParts.isEmpty()) {
            "CAN: ожидание сигналов · Навигатор готов"
        } else {
            summaryParts.joinToString(" · ")
        }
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
        refreshDrawerGrid()
    }

    private fun refreshDrawerGrid() {
        val items = curatedApps.filter { item ->
            val catOk = activeCategory == AppCategory.ALL || item.category == activeCategory
            val queryOk = searchQuery.isEmpty() || item.displayLabel.contains(searchQuery, ignoreCase = true) ||
                item.packageName.contains(searchQuery, ignoreCase = true)
            catOk && queryOk
        }

        gridStartApps.adapter = object : BaseAdapter() {
            override fun getCount(): Int = items.size
            override fun getItem(p: Int): Any = items[p]
            override fun getItemId(p: Int): Long = p.toLong()
            override fun getView(p: Int, convertView: View?, parent: ViewGroup?): View {
                val item = items[p]
                val row = (convertView as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setBackgroundResource(R.drawable.bg_tile_oem)
                    setPadding(16, 12, 16, 12)
                    minimumHeight = 84
                    isFocusable = true
                    isClickable = true
                    val iv = ImageView(this@MainActivity).apply {
                        id = android.R.id.icon
                        layoutParams = LinearLayout.LayoutParams(44, 44)
                    }
                    val tv = TextView(this@MainActivity).apply {
                        id = android.R.id.text1
                        setTextColor(getColor(R.color.text_primary))
                        textSize = 11f
                        maxLines = 2
                        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        lp.marginStart = 12
                        layoutParams = lp
                    }
                    addView(iv)
                    addView(tv)
                }
                row.findViewById<ImageView>(android.R.id.icon).setImageDrawable(appIconCache[item.packageName])
                row.findViewById<TextView>(android.R.id.text1).text = item.displayLabel
                row.setOnClickListener {
                    commandRouter.dispatch(
                        CockpitCommand.OpenApp(
                            packageName = item.packageName,
                            destination = Destination.AskUser
                        )
                    )
                }
                row.setOnLongClickListener {
                    commandRouter.dispatch(
                        CockpitCommand.OpenApp(
                            packageName = item.packageName,
                            destination = Destination.Zone(cockpitStore.state.activeZoneId)
                        )
                    )
                    true
                }
                return row
            }
        }
    }

    private fun updateDiagnosticsView() {
        val lastRes = taskController.lastPlacementResult()
        val st = cockpitStore.state
        val diagText = buildString {
            appendLine("UID: ${Process.myUid()} | NotificationListener: ${mediaController.isListenerGranted()}")
            appendLine("Scene: ${st.appliedSceneId} (${st.transactionPhase}) | NavZone: $navZoneBounds | Dock: $dockBounds")
            appendLine("Snapshot: ${layoutSnapshot.widthPx}x${layoutSnapshot.heightPx} insetTop=${layoutSnapshot.effectiveInsetTop} | MusicVis: ${st.musicZoneVisibility}")
            appendLine("Active Media: ${mediaController.activePackage() ?: "none"} | OEM Cam360: ${st.oemCameraActive}")
            if (lastRes != null) {
                append("LastTask[${lastRes.packageName}]: phase=${lastRes.phase}, ok=${lastRes.success}, req=${lastRes.requested}, obs=${lastRes.observed}, mode=${lastRes.observedWindowingMode}, err=${lastRes.error}")
            } else {
                append("LastTask: none")
            }
        }
        tvDiagnosticsInfo.text = diagText
        tvSettingsDiagnostics.text = diagText
    }

    private fun updateTopClockAndConn() {
        val timeText = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
        tvDockClock.text = timeText
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val netLabel = when {
            caps == null -> "Офлайн"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "LTE"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETH"
            else -> "Сеть"
        }
        tvDockConn.text = "$netLabel · Шторка ▾"
    }

    private fun expandSystemShade() {
        runCatching {
            val sbm = getSystemService("statusbar") ?: return
            val cls = Class.forName("android.app.StatusBarManager")
            cls.getMethod("expandNotificationsPanel").invoke(sbm)
        }
    }
}

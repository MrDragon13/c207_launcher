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
import com.c207.drive.core.geometry.WorkspaceGeometryEngine
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.ShellOverlay
import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleState
import com.c207.drive.core.model.WorkspaceValidator
import com.c207.drive.shell.CockpitCoordinator
import com.c207.drive.shell.ShellState
import com.c207.drive.vehicle.OemActionGate
import com.c207.drive.windowing.AppTaskController
import com.c207.drive.windowing.FreeformTaskController
import com.c207.drive.windowing.ZoneFrameOverlay
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var settingsStore: DriveSettingsStore
    private lateinit var settings: DriveSettings
    private lateinit var coordinator: CockpitCoordinator
    private lateinit var taskController: AppTaskController
    private lateinit var zoneFrameOverlay: ZoneFrameOverlay
    private lateinit var oemGate: OemActionGate
    private lateinit var mediaController: MediaSessionController
    private lateinit var eventBridge: EventCenterBridge
    private lateinit var telemetryController: TelemetryController

    private var navZoneBounds = Rect(14, 126, 1665, 778)
    private var mediaZoneBounds = Rect(1679, 126, 2386, 778)
    private var fullContentBounds = Rect(14, 126, 2386, 778)
    private var dockBounds = Rect(0, 792, 2400, 896)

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
            if (!taskController.isOemPriorityActive() && coordinator.state.activeOverlay == ShellOverlay.NONE) {
                val expected = mutableMapOf<String, Rect>()
                if (taskController.activePackageForZone("nav") != null) expected["nav"] = navZoneBounds
                if (taskController.activePackageForZone("media") != null && settings.fullMusicInZone) {
                    expected["media"] = mediaZoneBounds
                }
                if (expected.isNotEmpty()) {
                    (taskController as? FreeformTaskController)?.reconcileDriftedZones(expected)
                }
            }
            snapBackHandler.postDelayed(this, 1200L)
        }
    }

    // Shell & Overlay Views
    private lateinit var overlayScrim: View
    private lateinit var startMenuPanel: View
    private lateinit var vehicleCenterPanel: View
    private lateinit var quickControlsPanel: View
    private lateinit var workspaceStudioPanel: View

    // Dock Views
    private lateinit var dockStart: View
    private lateinit var dockMap: View
    private lateinit var dockMusic: View
    private lateinit var dockProfiles: View
    private lateinit var dockVehicle: View
    private lateinit var dockQuickControls: View
    private lateinit var tvDockEmblem: TextView
    private lateinit var tvDockProfileBadge: TextView
    private lateinit var ivDockCover: ImageView
    private lateinit var tvDockTrack: TextView
    private lateinit var tvDockArtist: TextView
    private lateinit var btnDockPlayPause: ImageButton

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
        settings = settingsStore.load()
        coordinator = CockpitCoordinator(
            ShellState(
                activeProfileId = settings.activeProfileId,
                activeNavPackage = settings.defaultNavPackage
            )
        )
        taskController = FreeformTaskController()
        zoneFrameOverlay = ZoneFrameOverlay(this)
        oemGate = OemActionGate(this)

        bindViews()
        setupInsets()
        setupCoreControllers()
        setupDockListeners()
        setupWorkspaceListeners()
        setupStartMenuListeners()
        setupVehicleCenterListeners()
        setupQuickControlsListeners()
        setupWorkspaceStudioListeners()
        setupBackHandler()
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
                launchAppInNavZone(settings.defaultNavPackage, null)
            }, 600L)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        snapBackHandler.removeCallbacksAndMessages(null)
        mediaController.stop()
        eventBridge.stop()
        telemetryController.stop()
        zoneFrameOverlay.release()
        taskController.release()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && coordinator.state.activeOverlay != ShellOverlay.NONE) {
            closeOverlayWithFocusReturn()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun bindViews() {
        overlayScrim = findViewById(R.id.overlayScrim)
        startMenuPanel = findViewById(R.id.startMenuPanel)
        vehicleCenterPanel = findViewById(R.id.vehicleCenterPanel)
        quickControlsPanel = findViewById(R.id.quickControlsPanel)
        workspaceStudioPanel = findViewById(R.id.workspaceStudioPanel)

        dockStart = findViewById(R.id.dockStart)
        dockMap = findViewById(R.id.dockMap)
        dockMusic = findViewById(R.id.dockMusic)
        dockProfiles = findViewById(R.id.dockProfiles)
        dockVehicle = findViewById(R.id.dockVehicle)
        dockQuickControls = findViewById(R.id.dockQuickControls)
        tvDockEmblem = findViewById(R.id.tvDockEmblem)
        tvDockProfileBadge = findViewById(R.id.tvDockProfileBadge)
        ivDockCover = findViewById(R.id.ivDockCover)
        tvDockTrack = findViewById(R.id.tvDockTrack)
        tvDockArtist = findViewById(R.id.tvDockArtist)
        btnDockPlayPause = findViewById(R.id.btnDockPlayPause)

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
        root.setOnApplyWindowInsetsListener { _, insets ->
            val sys = insets.getInsets(WindowInsets.Type.systemBars())
            root.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            val showVisor = sys.top > 0
            topVisorStrip.visibility = if (showVisor) View.VISIBLE else View.GONE
            val visorOffset = if (showVisor) 8 else 0

            val b = windowManager.currentWindowMetrics.bounds
            val contentArea = WorkspaceGeometryEngine.computeContentArea(
                widthPx = b.width(),
                heightPx = b.height(),
                insetLeft = sys.left,
                insetTop = sys.top + visorOffset,
                insetRight = sys.right,
                insetBottom = sys.bottom,
                dockHeightPx = WorkspaceGeometryEngine.DEFAULT_DOCK_HEIGHT_PX,
                outerPaddingPx = WorkspaceGeometryEngine.DEFAULT_OUTER_PADDING_PX
            )
            val dockArea = WorkspaceGeometryEngine.computeDockBounds(
                widthPx = b.width(),
                heightPx = b.height(),
                insetLeft = sys.left,
                insetRight = sys.right,
                insetBottom = sys.bottom,
                dockHeightPx = WorkspaceGeometryEngine.DEFAULT_DOCK_HEIGHT_PX
            )
            val profile = BuiltInProfiles.byId(settings.activeProfileId, settings.defaultNavPackage, settings.fullMusicInZone, settings.customPrimaryPercent)
            val fractions = profile.zones.map { it.fractionPercent }
            val zoneIds = profile.zones.map { it.id }
            val zones = WorkspaceGeometryEngine.computeZoneRects(
                contentArea = contentArea,
                fractions = fractions,
                zoneIds = zoneIds,
                densityDpi = resources.configuration.densityDpi,
                zoneGapPx = WorkspaceGeometryEngine.DEFAULT_ZONE_GAP_PX
            )
            val zoneRectMap = zones.associate { it.zoneId to Rect(it.left, it.top, it.right, it.bottom) }
            zoneRectMap["nav"]?.let { navZoneBounds = it }
            zoneRectMap["media"]?.let { mediaZoneBounds = it }
            fullContentBounds = Rect(contentArea.left, contentArea.top, contentArea.right, contentArea.bottom)
            dockBounds = Rect(dockArea.left, dockArea.top, dockArea.right, dockArea.bottom)
            updateWorkspaceWeights(fractions)

            tvActiveZoneLabel.text = "Зона ${fractions.firstOrNull() ?: 70}% · Rect(${navZoneBounds.left}, ${navZoneBounds.top}, ${navZoneBounds.right}, ${navZoneBounds.bottom})"
            (taskController as? FreeformTaskController)?.adoptAndResizeIfRunning("nav", settings.defaultNavPackage, navZoneBounds)
            syncZoneFrames()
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
                taskController.setOemPriorityActive(true)
                telemetryController.onCamera360Changed(true)
                coordinator.onOemCameraChanged(true)
                syncOverlayViews()
            },
            onCameraClosed = {
                taskController.setOemPriorityActive(false)
                telemetryController.onCamera360Changed(false)
                val shouldRestore = coordinator.onOemCameraChanged(false)
                if (shouldRestore && settings.autoRestoreAfter360) {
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
                if (!closeOverlayWithFocusReturn()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    private fun setupDockListeners() {
        dockStart.setOnClickListener { toggleOverlayWithFocus(ShellOverlay.START_MENU, dockStart) }
        dockVehicle.setOnClickListener { toggleOverlayWithFocus(ShellOverlay.VEHICLE_CENTER, dockVehicle) }
        dockQuickControls.setOnClickListener { toggleOverlayWithFocus(ShellOverlay.QUICK_CONTROLS, dockQuickControls) }

        dockMap.setOnClickListener {
            coordinator.closeOverlay()
            syncOverlayViews()
            if (taskController.activePackageForZone("nav") != null) {
                taskController.toggleFullscreen("nav", fullContentBounds, navZoneBounds)
                coordinator.setNavFullscreen(taskController.isFullscreen("nav"))
                syncZoneFrames()
                updateDiagnosticsView()
            } else {
                launchAppInNavZone(settings.defaultNavPackage, null)
            }
        }
        dockMap.setOnLongClickListener {
            val order = listOf("ru.yandex.yandexnavi", "ru.dublgis.dgismobile", "com.google.android.apps.maps")
            val nextIdx = (order.indexOf(settings.defaultNavPackage) + 1) % order.size
            settings = settings.copy(defaultNavPackage = order[nextIdx])
            settingsStore.save(settings)
            coordinator.selectNavPackage(settings.defaultNavPackage)
            launchAppInNavZone(settings.defaultNavPackage, null)
            true
        }

        dockMusic.setOnClickListener {
            coordinator.closeOverlay()
            syncOverlayViews()
            openYandexMusicInZoneOrFull()
        }

        dockProfiles.setOnClickListener {
            draftProfileId = settings.activeProfileId
            draftPrimaryPercent = settings.customPrimaryPercent
            draftFullMusic = settings.fullMusicInZone
            refreshStudioPreview()
            toggleOverlayWithFocus(ShellOverlay.WORKSPACE_STUDIO, dockProfiles)
        }
        dockProfiles.setOnLongClickListener {
            cycleProfile()
            true
        }

        findViewById<View>(R.id.dockMediaInfo).setOnClickListener { oemGate.launchFullPackage("ru.yandex.music") }
        findViewById<ImageButton>(R.id.btnDockPrev).setOnClickListener { mediaController.prev() }
        btnDockPlayPause.setOnClickListener { mediaController.togglePlayPause() }
        findViewById<ImageButton>(R.id.btnDockNext).setOnClickListener { mediaController.next() }

        findViewById<View>(R.id.dockCam360).setOnClickListener {
            zoneFrameOverlay.hideAll()
            oemGate.openCamera360()
        }
        findViewById<View>(R.id.dockComand).setOnClickListener {
            zoneFrameOverlay.hideAll()
            oemGate.openComand()
        }
    }

    private fun setupWorkspaceListeners() {
        findViewById<Button>(R.id.cardNaviYandex).setOnClickListener { launchAppInNavZone("ru.yandex.yandexnavi", null) }
        findViewById<Button>(R.id.cardNavi2Gis).setOnClickListener { launchAppInNavZone("ru.dublgis.dgismobile", null) }
        findViewById<Button>(R.id.cardNaviGoogle).setOnClickListener { launchAppInNavZone("com.google.android.apps.maps", null) }

        findViewById<Button>(R.id.btnOpenMusicApp).setOnClickListener { openYandexMusicInZoneOrFull() }
        findViewById<Button>(R.id.btnZone3VehicleCenter).setOnClickListener {
            toggleOverlayWithFocus(ShellOverlay.VEHICLE_CENTER, dockVehicle)
        }
        findViewById<ImageButton>(R.id.btnPrev).setOnClickListener { mediaController.prev() }
        btnPlayPause.setOnClickListener { mediaController.togglePlayPause() }
        findViewById<ImageButton>(R.id.btnNext).setOnClickListener { mediaController.next() }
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
                oemGate.launchFullPackage("ru.yandex.music")
                return true
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) > abs(vy) && abs(vx) > 250f) {
                    if (vx < 0) mediaController.next() else mediaController.prev()
                    return true
                }
                return false
            }
        })
        findViewById<View>(R.id.coverFrame).setOnTouchListener { _, ev ->
            coverGesture.onTouchEvent(ev)
            true
        }

        // Outside tap on dimmed scrim closes active overlay
        overlayScrim.setOnClickListener { closeOverlayWithFocusReturn() }
    }

    private fun setupStartMenuListeners() {
        findViewById<ImageButton>(R.id.btnCloseStartMenu).setOnClickListener { closeOverlayWithFocusReturn() }

        findViewById<Button>(R.id.favNavi).setOnClickListener { launchAppInNavZone(settings.defaultNavPackage, null) }
        findViewById<Button>(R.id.favMusic).setOnClickListener {
            closeOverlayWithFocusReturn()
            oemGate.launchFullPackage("ru.yandex.music")
        }
        findViewById<Button>(R.id.favVehicle).setOnClickListener {
            coordinator.openOverlay(ShellOverlay.VEHICLE_CENTER)
            syncOverlayViews()
        }
        findViewById<Button>(R.id.favCam360).setOnClickListener {
            closeOverlayWithFocusReturn()
            oemGate.openCamera360()
        }
        findViewById<Button>(R.id.favDsp).setOnClickListener {
            closeOverlayWithFocusReturn()
            oemGate.openDsp()
        }
        findViewById<Button>(R.id.favComand).setOnClickListener {
            closeOverlayWithFocusReturn()
            oemGate.openComand()
        }
        findViewById<Button>(R.id.favZlink).setOnClickListener {
            closeOverlayWithFocusReturn()
            oemGate.openZlink()
        }
        findViewById<Button>(R.id.favOptions).setOnClickListener {
            coordinator.openOverlay(ShellOverlay.QUICK_CONTROLS)
            syncOverlayViews()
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
        findViewById<ImageButton>(R.id.btnCloseVehicleCenter).setOnClickListener { closeOverlayWithFocusReturn() }
        findViewById<Button>(R.id.btnVehComand).setOnClickListener { oemGate.openComand() }
        findViewById<Button>(R.id.btnVehCam360).setOnClickListener { oemGate.openCamera360() }
        findViewById<Button>(R.id.btnVehDsp).setOnClickListener { oemGate.openDsp() }
        findViewById<Button>(R.id.btnVehZlink).setOnClickListener { oemGate.openZlink() }

        btnToggleCanLab.setOnClickListener {
            val showLab = canLabScroll.visibility != View.VISIBLE
            canLabScroll.visibility = if (showLab) View.VISIBLE else View.GONE
            vehicleSignalsGroup.visibility = if (showLab) View.GONE else View.VISIBLE
            btnToggleCanLab.text = if (showLab) "ВЕРНУТЬСЯ К СИГНАЛАМ" else "ОТКРЫТЬ CAN LAB И ДИАГНОСТИКУ"
            if (showLab) {
                updateDiagnosticsView()
                val logs = eventBridge.getRecentLogs()
                if (logs.isNotEmpty()) tvCanLiveLog.text = logs.joinToString("\n")
            }
        }
    }

    private fun setupQuickControlsListeners() {
        findViewById<ImageButton>(R.id.btnCloseQuickControls).setOnClickListener { closeOverlayWithFocusReturn() }
        btnToggleAccent.setOnClickListener {
            val values = AccentTheme.values()
            val next = values[(values.indexOf(settings.accentTheme) + 1) % values.size]
            settings = settings.copy(accentTheme = next)
            settingsStore.save(settings)
            applyThemeAndLabels()
        }
        findViewById<Button>(R.id.btnQuickComand).setOnClickListener { oemGate.openComand() }
        findViewById<Button>(R.id.btnQuickCam360).setOnClickListener { oemGate.openCamera360() }
        findViewById<Button>(R.id.btnQuickAndroidSettings).setOnClickListener { oemGate.openZxwSettings() }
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
        findViewById<Button>(R.id.btnScreenOff).setOnClickListener { oemGate.triggerScreenOff() }
        btnToggleStatusBar.setOnClickListener {
            settings = settings.copy(hideStatusBar = !settings.hideStatusBar)
            settingsStore.save(settings)
            applyStatusBarMode()
            applyThemeAndLabels()
        }
        findViewById<Button>(R.id.btnOpenCanLabFromQuick).setOnClickListener {
            coordinator.openOverlay(ShellOverlay.VEHICLE_CENTER)
            syncOverlayViews()
            canLabScroll.visibility = View.VISIBLE
            vehicleSignalsGroup.visibility = View.GONE
            btnToggleCanLab.text = "ВЕРНУТЬСЯ К СИГНАЛАМ"
            updateDiagnosticsView()
        }
    }

    private fun setupWorkspaceStudioListeners() {
        findViewById<ImageButton>(R.id.btnCloseWorkspaceStudio).setOnClickListener { closeOverlayWithFocusReturn() }
        findViewById<Button>(R.id.btnStudioCancel).setOnClickListener { closeOverlayWithFocusReturn() }

        findViewById<Button>(R.id.btnPreset7030).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_CITY_70_30
            draftPrimaryPercent = 70
            refreshStudioPreview()
        }
        findViewById<Button>(R.id.btnPreset8020).setOnClickListener {
            draftProfileId = BuiltInProfiles.ID_DRIVE_80_20
            draftPrimaryPercent = 80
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
            coordinator.closeOverlay()
            syncOverlayViews()
            applyProfile(draftProfileId, launchApps = true)
        }
    }

    private fun refreshStudioPreview() {
        val profile = BuiltInProfiles.byId(draftProfileId, settings.defaultNavPackage, draftFullMusic, draftPrimaryPercent)
        val contentArea = WorkspaceGeometryEngine.computeContentArea(2400, 896, 0, 112, 0, 0, 104)
        val fractions = profile.zones.map { it.fractionPercent }
        val zoneIds = profile.zones.map { it.id }
        val rects = WorkspaceGeometryEngine.computeZoneRects(contentArea, fractions, zoneIds, 300)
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

    private fun toggleOverlayWithFocus(target: ShellOverlay, anchor: View) {
        if (coordinator.state.activeOverlay == ShellOverlay.NONE) {
            lastFocusedBeforeOverlay = currentFocus ?: anchor
        }
        coordinator.toggleOverlay(target)
        syncOverlayViews()
        if (coordinator.state.activeOverlay == ShellOverlay.NONE) {
            lastFocusedBeforeOverlay?.requestFocus()
        } else {
            when (coordinator.state.activeOverlay) {
                ShellOverlay.START_MENU -> findViewById<View>(R.id.favNavi).requestFocus()
                ShellOverlay.VEHICLE_CENTER -> findViewById<View>(R.id.btnToggleCanLab).requestFocus()
                ShellOverlay.QUICK_CONTROLS -> btnToggleAccent.requestFocus()
                else -> Unit
            }
        }
    }

    private fun closeOverlayWithFocusReturn(): Boolean {
        val consumed = coordinator.onBackPressed()
        if (consumed) {
            syncOverlayViews()
            lastFocusedBeforeOverlay?.requestFocus()
        }
        return consumed
    }

    private fun syncOverlayViews() {
        val ov = coordinator.state.activeOverlay
        overlayScrim.visibility = if (ov == ShellOverlay.NONE) View.GONE else View.VISIBLE
        startMenuPanel.visibility = if (ov == ShellOverlay.START_MENU) View.VISIBLE else View.GONE
        vehicleCenterPanel.visibility = if (ov == ShellOverlay.VEHICLE_CENTER) View.VISIBLE else View.GONE
        quickControlsPanel.visibility = if (ov == ShellOverlay.QUICK_CONTROLS) View.VISIBLE else View.GONE
        workspaceStudioPanel.visibility = if (ov == ShellOverlay.WORKSPACE_STUDIO) View.VISIBLE else View.GONE

        dockStart.isSelected = ov == ShellOverlay.START_MENU
        dockProfiles.isSelected = ov == ShellOverlay.WORKSPACE_STUDIO
        dockVehicle.isSelected = ov == ShellOverlay.VEHICLE_CENTER
        dockQuickControls.isSelected = ov == ShellOverlay.QUICK_CONTROLS

        if (ov == ShellOverlay.VEHICLE_CENTER) {
            updateDiagnosticsView()
        }
        syncZoneFrames()
    }

    private fun syncZoneFrames() {
        if (coordinator.state.oemCameraActive || coordinator.state.activeOverlay != ShellOverlay.NONE) {
            zoneFrameOverlay.hideAll()
            return
        }
        val navPkg = taskController.activePackageForZone("nav")
        if (navPkg != null) {
            val navTarget = if (taskController.isFullscreen("nav")) fullContentBounds else navZoneBounds
            zoneFrameOverlay.showForZone("nav", navTarget, cornerRadiusPx = 26f)
        } else {
            zoneFrameOverlay.hideZone("nav")
        }
        val mediaPkg = taskController.activePackageForZone("media")
        if (mediaPkg != null && mediaZoneBounds.width() >= 540) {
            zoneFrameOverlay.showForZone("media", mediaZoneBounds, cornerRadiusPx = 26f)
        } else {
            zoneFrameOverlay.hideZone("media")
        }
    }

    private fun openYandexMusicInZoneOrFull() {
        if (mediaZoneBounds.width() >= 540) {
            taskController.placeAppInZone(this, "media", "ru.yandex.music", null, mediaZoneBounds) {
                syncZoneFrames()
                updateDiagnosticsView()
            }
            syncZoneFrames()
        } else {
            zoneFrameOverlay.hideAll()
            oemGate.launchFullPackage("ru.yandex.music")
        }
    }

    private fun launchAppInNavZone(pkg: String, activityName: String?) {
        coordinator.closeOverlay()
        syncOverlayViews()
        taskController.placeAppInZone(this, "nav", pkg, activityName, navZoneBounds) {
            syncZoneFrames()
            updateDiagnosticsView()
        }
        syncZoneFrames()
    }

    private fun cycleProfile() {
        val profiles = BuiltInProfiles.all(settings.defaultNavPackage, settings.fullMusicInZone, settings.customPrimaryPercent)
        val idx = profiles.indexOfFirst { it.id == settings.activeProfileId }
        val next = profiles[(idx + 1) % profiles.size]
        applyProfile(next.id, launchApps = false)
    }

    private fun applyProfile(profileId: String, launchApps: Boolean = false) {
        settings = settings.copy(activeProfileId = profileId)
        settingsStore.save(settings)
        coordinator.selectProfile(profileId)
        applyThemeAndLabels()

        val b = windowManager.currentWindowMetrics.bounds
        val contentArea = WorkspaceGeometryEngine.computeContentArea(
            widthPx = b.width(),
            heightPx = b.height(),
            insetLeft = 0,
            insetTop = 112,
            insetRight = 0,
            insetBottom = 0,
            dockHeightPx = WorkspaceGeometryEngine.DEFAULT_DOCK_HEIGHT_PX,
            outerPaddingPx = WorkspaceGeometryEngine.DEFAULT_OUTER_PADDING_PX
        )
        val profile = BuiltInProfiles.byId(profileId, settings.defaultNavPackage, settings.fullMusicInZone, settings.customPrimaryPercent)
        val fractions = profile.zones.map { it.fractionPercent }
        val zoneIds = profile.zones.map { it.id }
        val zones = WorkspaceGeometryEngine.computeZoneRects(
            contentArea = contentArea,
            fractions = fractions,
            zoneIds = zoneIds,
            densityDpi = resources.configuration.densityDpi,
            zoneGapPx = WorkspaceGeometryEngine.DEFAULT_ZONE_GAP_PX
        )
        val zoneRectMap = zones.associate { it.zoneId to Rect(it.left, it.top, it.right, it.bottom) }
        zoneRectMap["nav"]?.let { r ->
            navZoneBounds = r
            tvActiveZoneLabel.text = "Зона ${fractions.firstOrNull() ?: 70}% · Rect(${r.left}, ${r.top}, ${r.right}, ${r.bottom})"
        }
        zoneRectMap["media"]?.let { r ->
            mediaZoneBounds = r
        }
        updateWorkspaceWeights(fractions)
        syncZoneFrames()

        if (launchApps) {
            val appZones = profile.zones.mapNotNull { z ->
                val app = z.content as? ContentSpec.AndroidApp ?: return@mapNotNull null
                z.id to app
            }
            if (appZones.isNotEmpty()) {
                taskController.reconcileZones(this, appZones, zoneRectMap) {
                    syncZoneFrames()
                    updateDiagnosticsView()
                }
            }
        } else {
            taskController.ensureZoneGeometry("nav", navZoneBounds)
            if (settings.fullMusicInZone) {
                taskController.ensureZoneGeometry("media", mediaZoneBounds)
            }
            syncZoneFrames()
        }
    }

    private fun updateWorkspaceWeights(fractions: List<Int>) {
        val w1 = (fractions.getOrNull(0) ?: 70).toFloat()
        val w2 = (fractions.getOrNull(1) ?: 30).toFloat()
        val w3 = fractions.getOrNull(2)?.toFloat()
        (leftZonePlaceholder.layoutParams as LinearLayout.LayoutParams).weight = w1
        (musicCompanionPanel.layoutParams as LinearLayout.LayoutParams).weight = w2
        if (w3 != null && w3 > 0f) {
            vehicleZoneGap.visibility = View.VISIBLE
            vehicleZoneCard.visibility = View.VISIBLE
            (vehicleZoneCard.layoutParams as LinearLayout.LayoutParams).weight = w3
        } else {
            vehicleZoneGap.visibility = View.GONE
            vehicleZoneCard.visibility = View.GONE
        }
        leftZonePlaceholder.requestLayout()
        musicCompanionPanel.requestLayout()
        vehicleZoneCard.requestLayout()
    }

    private fun applyThemeAndLabels() {
        val profile = BuiltInProfiles.byId(settings.activeProfileId, settings.defaultNavPackage)
        tvDockProfileBadge.text = profile.title.uppercase()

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
        btnToggleStatusBar.text = if (settings.hideStatusBar) "Верхний бар: Скрыт" else "Верхний бар: Штатный"
        val color = settings.accentTheme.hexColor
        tvDockEmblem.setTextColor(color)
        vTopAccentBar.setBackgroundColor(color)
        seekTrack.progressTintList = android.content.res.ColorStateList.valueOf(color)
        seekTrack.thumbTintList = android.content.res.ColorStateList.valueOf(color)
    }

    private fun applyStatusBarMode() {
        val controller = window.insetsController ?: return
        if (settings.hideStatusBar) {
            controller.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsets.Type.statusBars())
        } else {
            controller.show(WindowInsets.Type.statusBars())
        }
    }

    private fun renderMedia(s: MediaUiState) {
        tvTitle.text = s.title
        tvArtist.text = s.subtitle
        if (s.cover != null) {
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

        btnLike.visibility = if (s.hasLike) View.VISIBLE else View.GONE
        btnDislike.visibility = if (s.hasDislike) View.VISIBLE else View.GONE

        tvDockTrack.text = s.title
        tvDockArtist.text = s.subtitle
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
                    closeOverlayWithFocusReturn()
                    oemGate.launchFullPackage(item.packageName)
                }
                row.setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(item.displayLabel)
                        .setItems(arrayOf("Открыть в зоне слева", "Открыть на весь экран")) { _, which ->
                            if (which == 0) launchAppInNavZone(item.packageName, item.activityName)
                            else {
                                closeOverlayWithFocusReturn()
                                oemGate.launchFullPackage(item.packageName)
                            }
                        }
                        .show()
                    true
                }
                return row
            }
        }
    }

    private fun updateDiagnosticsView() {
        val lastRes = taskController.lastPlacementResult()
        tvDiagnosticsInfo.text = buildString {
            appendLine("UID: ${Process.myUid()} | NotificationListener: ${mediaController.isListenerGranted()}")
            appendLine("Profile: ${coordinator.state.activeProfileId} | NavZone: $navZoneBounds | Dock: $dockBounds")
            appendLine("Active Media: ${mediaController.activePackage() ?: "none"} | OEM Cam360: ${coordinator.state.oemCameraActive}")
            if (lastRes != null) {
                append("LastTask[${lastRes.packageName}]: ok=${lastRes.success}, req=${lastRes.requested}, obs=${lastRes.observed}, mode=${lastRes.observedWindowingMode}, err=${lastRes.error}")
            } else {
                append("LastTask: none")
            }
        }
    }
}

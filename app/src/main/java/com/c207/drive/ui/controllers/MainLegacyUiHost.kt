package com.c207.drive.ui.controllers

import android.content.Intent
import android.content.pm.PackageManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.doOnLayout
import com.c207.drive.R
import com.c207.drive.catalog.AppCategory
import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.catalog.RawAppInfo
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.VehicleState
import com.c207.drive.journal.BoardJournalOverlay
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.media.MediaSessionController
import com.c207.drive.media.MediaUiState
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.MiniCockpitWidgetView
import com.c207.drive.ui.SportCockpitView
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import com.c207.drive.ui.theme.CockpitThemeEngine
import com.c207.drive.vehicle.VehicleStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Clean View-binding host for the exact pixel-tuned `main` UI layouts already inside
 * `activity_main.xml`. Reuses the pre-inflated, `CockpitThemeEngine`-styled submenus
 * (never inflates unstyled duplicates), places the command bar at the TOP (matching
 * `hu_v522_live.png`), and applies real `WorkspaceProfile` scene geometry to
 * `vdContainer`, `navigationStandby`, `musicCompanionPanel`, and `vehicleZoneCard`.
 */
internal class MainLegacyUiHost(
    private val activity: AppCompatActivity,
    private val vdHostController: VdHostController,
    private val boardJournalService: BoardJournalService,
    private val platformActions: PlatformActionsController,
    private val getSettings: () -> DriveSettings,
    private val updateSettings: ((DriveSettings) -> DriveSettings) -> Unit,
    private val getVehicleState: () -> VehicleState,
    private val getEventServiceStatus: () -> String,
    private val getEventServiceEvents: () -> String,
    private val onSwitchScene: (String) -> Unit
) {
    lateinit var rootView: View
        private set

    private var themeEngine: CockpitThemeEngine? = null
    private var journalOverlay: BoardJournalOverlay? = null
    private var mediaController: MediaSessionController? = null

    private var workspaceLayer: FrameLayout? = null
    private var vdContainer: FrameLayout? = null
    private var navStandby: View? = null
    private var mediaPanel: View? = null
    private var vehicleZoneCard: View? = null
    private var miniCockpit: MiniCockpitWidgetView? = null
    private var tvDockClock: TextView? = null
    private var tvZone3ClimL: TextView? = null
    private var tvZone3ClimR: TextView? = null
    private var tvZone3ClimStatus: TextView? = null
    private var pbZone3ClimFan: ProgressBar? = null
    private var tvZone3TripFooter: TextView? = null
    private var tvZone3CanStatus: TextView? = null

    private var overlayPanels: FrameLayout? = null
    private var overlayScrim: View? = null

    // Pre-inflated overlays already living inside activity_main.xml (styled by CockpitThemeEngine!)
    private var scenePickerPanel: View? = null
    private var vehicleCenterPanel: View? = null
    private var quickControlsPanel: View? = null
    private var settingsPanel: View? = null
    private var diagnosticsPanel: View? = null
    private var nightDrivePanel: View? = null
    private var workspaceStudioPanel: View? = null
    private var zoneActionsPanel: View? = null
    private var appTargetPickerPanel: View? = null
    private var drawerPanel: View? = null

    private var activeOverlay: View? = null
    private var lastAppliedThemeKey: String = ""

    fun inflate(): View {
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false) as LinearLayout
        rootView = root

        // 1. Move Command Bar (`shellDock`) to the TOP below the Android status bar (matching hu_v522_live.png)
        val shellDock = root.findViewById<View>(R.id.shellDock)
        if (shellDock != null) {
            (shellDock.parent as? ViewGroup)?.removeView(shellDock)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                shellDock.layoutParams?.height ?: 104
            )
            root.addView(shellDock, 0, lp)
        }
        val statusBarHeight = statusBarHeightPx()
        root.setPadding(0, statusBarHeight, 0, 0)

        workspaceLayer = root.findViewById(R.id.workspaceLayer)
        overlayPanels = root.findViewById(R.id.overlayPanels)
        overlayScrim = root.findViewById(R.id.overlayScrim)
        overlayScrim?.setOnClickListener { closeOverlays() }

        // 2. Bind pre-inflated overlays inside activity_main.xml (ALL styled by CockpitThemeEngine!)
        scenePickerPanel = root.findViewById(R.id.scenePickerPanel)
        vehicleCenterPanel = root.findViewById(R.id.vehicleCenterPanel)
        quickControlsPanel = root.findViewById(R.id.quickControlsPanel)
        settingsPanel = root.findViewById(R.id.settingsV3Panel)
        diagnosticsPanel = root.findViewById(R.id.diagnosticsPanel)
        nightDrivePanel = root.findViewById(R.id.nightDriveOverlay)
        workspaceStudioPanel = root.findViewById(R.id.workspaceStudioPanel)
        zoneActionsPanel = root.findViewById(R.id.zoneActionsPanel)
        appTargetPickerPanel = root.findViewById(R.id.appTargetPickerPanel)

        // Drawer lives inside overlay_drawer.xml (not included in activity_main by default) — add once BEFORE themeEngine binds!
        if (overlayPanels != null) {
            val drawer = LayoutInflater.from(activity).inflate(R.layout.overlay_drawer, overlayPanels, false)
            drawer.visibility = View.GONE
            overlayPanels?.addView(drawer)
            drawerPanel = drawer
        }

        // 3. Bind dock controls
        tvDockClock = root.findViewById(R.id.tvDockClock)
        updateClock()
        root.findViewById<View>(R.id.dockBack)?.setOnClickListener { closeOverlays() }
        root.findViewById<View>(R.id.dockApps)?.setOnClickListener { toggleOverlay(drawerPanel, onOpen = ::populateDrawer) }
        root.findViewById<View>(R.id.dockScene)?.setOnClickListener { toggleOverlay(scenePickerPanel) }
        root.findViewById<View>(R.id.dockComand)?.setOnClickListener { toggleOverlay(vehicleCenterPanel, onOpen = ::refreshVehicleCenter) }
        root.findViewById<View>(R.id.dockQuickControls)?.setOnClickListener { toggleOverlay(quickControlsPanel) }
        root.findViewById<View>(R.id.dockVehicle)?.setOnClickListener { toggleJournal() }

        // 4. Bind workspace zones (using existing pre-inflated views!)
        navStandby = root.findViewById(R.id.leftZonePlaceholder)
        mediaPanel = root.findViewById(R.id.musicCompanionPanel)
        vehicleZoneCard = root.findViewById(R.id.vehicleZoneCard)
        miniCockpit = root.findViewById(R.id.miniCockpitWidget)
        tvZone3ClimL = root.findViewById(R.id.tvZone3ClimL)
        tvZone3ClimR = root.findViewById(R.id.tvZone3ClimR)
        tvZone3ClimStatus = root.findViewById(R.id.tvZone3ClimStatus)
        pbZone3ClimFan = root.findViewById(R.id.pbZone3ClimFan)
        pbZone3ClimFan?.max = 5
        tvZone3TripFooter = root.findViewById(R.id.tvZone3TripFooter)
        tvZone3CanStatus = root.findViewById(R.id.tvZone3CanStatus)

        mediaPanel?.let(::bindMediaControls)
        vehicleZoneCard?.setOnClickListener { updateSettings { it.copy(showFuelLiters = !it.showFuelLiters) } }
        tvZone3TripFooter?.setOnClickListener { toggleJournal() }

        // Mount VD host container inside workspaceLayer (above standby bg, below overlays)
        workspaceLayer?.let { wl ->
            val container = vdHostController.createContainer()
            vdContainer = container
            wl.addView(
                container,
                0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            wl.doOnLayout {
                applySceneGeometry(getSettings().activeProfileId)
            }
        }

        // 5. Wire all overlay buttons once
        wireScenePicker()
        wireQuickControls()
        wireVehicleCenter()
        wireDiagnostics()
        wireSettings()
        wireNightDrive()
        wireDrawerFilters()

        // 6. Mount original 8-tab BoardJournalOverlay (1,308 LOC)
        journalOverlay = BoardJournalOverlay(
            context = activity,
            service = boardJournalService,
            onRestoreBackup = {},
            onClose = { closeOverlays() }
        ).also { jo ->
            overlayPanels?.addView(
                jo.rootView,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            jo.hide()
        }

        // 7. Create CockpitThemeEngine AFTER ALL overlays (including drawer & journal!) are mounted
        themeEngine = CockpitThemeEngine(root)
        applyTheme(getSettings())

        // 8. Live MediaSessionController from `:feature-media`
        mediaController = MediaSessionController(
            context = activity,
            onStateChanged = { state -> bindMediaState(state) }
        )

        return root
    }

    fun start() {
        updateClock()
        runCatching { mediaController?.start() }
        applySceneGeometry(getSettings().activeProfileId)
        onVehicleState(getVehicleState())
    }

    fun stop() {
        runCatching { mediaController?.stop() }
    }

    fun applyTheme(settings: DriveSettings) {
        val key = "${settings.cockpitTheme}|${settings.cockpitAppearance}|${settings.accentTheme}"
        if (key == lastAppliedThemeKey) return
        lastAppliedThemeKey = key
        val color = runCatching {
            themeEngine?.apply(settings.cockpitTheme, settings.cockpitAppearance, settings.accentTheme)
        }.getOrNull() ?: return
        val accentTint = android.content.res.ColorStateList.valueOf(color)
        val isLight = settings.cockpitAppearance == CockpitAppearance.DAY
        val isModern = settings.cockpitTheme == CockpitTheme.MODERN

        rootView.findViewById<TextView>(R.id.tvDockEmblem)?.setTextColor(color)
        rootView.findViewById<View>(R.id.vTopAccentBar)?.setBackgroundColor(color)
        if (!isModern) rootView.findViewById<View>(R.id.vTopBarAmberLine)?.setBackgroundColor(color)
        quickControlsPanel?.findViewById<SeekBar>(R.id.seekQuickBrightness)?.apply {
            progressTintList = accentTint
            thumbTintList = accentTint
        }
        workspaceStudioPanel?.findViewById<SeekBar>(R.id.seekZoneRatio)?.apply {
            progressTintList = accentTint
            thumbTintList = accentTint
        }
        pbZone3ClimFan?.progressTintList = accentTint
        vehicleCenterPanel?.findViewById<ProgressBar>(R.id.pbClimateFan)?.progressTintList = accentTint
        vehicleCenterPanel?.findViewById<SportCockpitView>(R.id.sportCockpitGauge)?.setPalette(
            track = if (isLight) 0x26000000 else 0x3CFFFFFF,
            accent = color,
            primary = if (isLight) 0xFF14181F.toInt() else 0xFFFFFFFF.toInt(),
            secondary = if (isLight) 0x9914181F.toInt() else 0xAAFFFFFF.toInt()
        )
        vehicleCenterPanel?.findViewById<com.c207.drive.ui.CarTelemetryOverlayView>(R.id.carTelemetryOverlay)?.setPalette(
            accent = color,
            primary = if (isLight) 0xFF14181F.toInt() else 0xFFF1EEE8.toInt(),
            secondary = if (isLight) 0x9914181F.toInt() else 0xFFB5B0A6.toInt()
        )
        val vdBorder = if (isModern) (color and 0x00FFFFFF) or 0x66000000 else (color and 0x00FFFFFF) or 0x44000000
        vdHostController.vdHost?.setBorderStyle(vdBorder, radiusPx = 26f, strokePx = 2)
    }

    fun applySceneGeometry(profileId: String) {
        val wl = workspaceLayer ?: return
        val w = wl.width
        val h = wl.height
        if (w <= 0 || h <= 0) return

        val gap = 12
        when (profileId) {
            BuiltInProfiles.ID_FOCUS_100 -> {
                placeZone(vdContainer, 0, 0, w, h)
                placeZone(navStandby, 0, 0, w, h)
                mediaPanel?.visibility = View.GONE
                vehicleZoneCard?.visibility = View.GONE
            }
            BuiltInProfiles.ID_MEDIA_100 -> {
                vdContainer?.visibility = View.GONE
                navStandby?.visibility = View.GONE
                placeZone(mediaPanel, 0, 0, w, h)
                vehicleZoneCard?.visibility = View.GONE
            }
            BuiltInProfiles.ID_SPLIT_50_50 -> {
                val leftW = (w - gap) / 2
                placeZone(vdContainer, 0, 0, leftW, h)
                placeZone(navStandby, 0, 0, leftW, h)
                placeZone(mediaPanel, leftW + gap, 0, w - leftW - gap, h)
                vehicleZoneCard?.visibility = View.GONE
            }
            BuiltInProfiles.ID_INFO_50_25_25 -> {
                val leftW = (w * 0.50f).toInt()
                val midW = (w * 0.25f).toInt() - gap
                val rightW = w - leftW - midW - gap * 2
                placeZone(vdContainer, 0, 0, leftW, h)
                placeZone(navStandby, 0, 0, leftW, h)
                placeZone(mediaPanel, leftW + gap, 0, midW, h)
                placeZone(vehicleZoneCard, leftW + gap + midW + gap, 0, rightW, h)
            }
            else -> { // city_70_30 / custom_split -> 3-zone luxury default matching hu_v522_live.png
                val leftW = (w * 0.48f).toInt()
                val midW = (w * 0.25f).toInt() - gap
                val rightW = w - leftW - midW - gap * 2
                placeZone(vdContainer, 0, 0, leftW, h)
                placeZone(navStandby, 0, 0, leftW, h)
                placeZone(mediaPanel, leftW + gap, 0, midW, h)
                placeZone(vehicleZoneCard, leftW + gap + midW + gap, 0, rightW, h)
            }
        }
        vdHostController.vdHost?.setBorderStyle(
            if (getSettings().cockpitTheme == CockpitTheme.MODERN) 0x66E0BD87 else 0x44E0BD87,
            radiusPx = 26f,
            strokePx = 2
        )
        vdHostController.applyProfile(profileId)
    }

    private fun placeZone(view: View?, left: Int, top: Int, width: Int, height: Int) {
        view ?: return
        view.visibility = View.VISIBLE
        val lp = (view.layoutParams as? FrameLayout.LayoutParams
            ?: FrameLayout.LayoutParams(width, height)).apply {
            this.width = width.coerceAtLeast(1)
            this.height = height.coerceAtLeast(1)
            this.gravity = Gravity.TOP or Gravity.START
            this.leftMargin = left
            this.topMargin = top
            this.rightMargin = 0
            this.bottomMargin = 0
        }
        view.layoutParams = lp
    }

    fun onVehicleState(state: VehicleState) {
        val settings = getSettings()
        val status = VehicleStatus.from(state)
        miniCockpit?.updateState(
            MiniCockpitWidgetView.State(
                speedKmh = status.displaySpeed,
                rpm = status.displayRpm,
                gear = status.gearLabel ?: status.gearFromCan1 ?: "--",
                coolantC = status.coolantTempC,
                outsideTempC = status.outsideTempC,
                batteryV = status.batteryVoltage,
                fuelPct = status.fuelPercent,
                fuelLiters = status.fuelLiters,
                showFuelLiters = settings.showFuelLiters,
                rangeKm = status.rangeKm,
                isParked = status.parkGear == true,
                isFrost = (status.outsideTempC ?: 10f) <= 3f,
                alertText = when {
                    status.seatbeltAlert == true -> "РЕМЕНЬ"
                    status.holdActive == true -> "HOLD"
                    status.hoodOpen == true -> "КАПОТ"
                    status.trunkOpen == true -> "БАГАЖНИК"
                    status.driverDoorOpen == true -> "ДВЕРЬ ВОД."
                    status.passengerDoorOpen == true -> "ДВЕРЬ ПАСС."
                    status.pdcOff == true -> "PDC ВЫКЛ"
                    status.ecoStartStop == true -> "ECO"
                    else -> null
                },
                alertLevel = if (status.seatbeltAlert == true || status.hoodOpen == true) 2 else 1,
                rangeEstimated = status.rangeKmIsEstimate
            )
        )
        tvZone3ClimL?.text = status.climateTempDriverC?.let { String.format(Locale.US, "%.0f°", it) } ?: "--"
        tvZone3ClimR?.text = status.climateTempPassengerC?.let { String.format(Locale.US, "%.0f°", it) } ?: "--"
        tvZone3ClimStatus?.text = buildString {
            append(if (status.frontDefrost == true) "MAX" else "AC")
            if (status.climateAutoCan1 == true) append(" · AUTO")
            if (status.climateZoneSplit == true) append(" · ZONE")
        }
        pbZone3ClimFan?.progress = (status.climateFanLevelCan1 ?: 0).coerceIn(0, 5)
        val odo = status.odometerKm?.let { String.format(Locale.US, "%,.0f км", it).replace(',', ' ') } ?: "--"
        val trip = status.tripDistanceKm?.let { String.format(Locale.US, "Поездка %.1f км", it) } ?: "Поездка --"
        tvZone3TripFooter?.text = "$odo  ·  $trip  ▸"
        tvZone3CanStatus?.text = if (status.hasCarReadings) "CAN ON" else ""
        journalOverlay?.updateLiveState(state, null)
        updateClock()
    }

    private fun updateClock() {
        val settings = getSettings()
        tvDockClock?.text = if (settings.clockShowsSpeed) {
            val spd = VehicleStatus.from(getVehicleState()).displaySpeed
            "${spd ?: "--"} км/ч"
        } else {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        }
    }

    private fun bindMediaControls(mp: View) {
        mp.findViewById<View>(R.id.btnPlayPause)?.setOnClickListener { runCatching { mediaController?.togglePlayPause() } }
        mp.findViewById<View>(R.id.btnNext)?.setOnClickListener { runCatching { mediaController?.next() } }
        mp.findViewById<View>(R.id.btnPrev)?.setOnClickListener { runCatching { mediaController?.prev() } }
        mp.findViewById<View>(R.id.btnLike)?.setOnClickListener { runCatching { mediaController?.sendLike() } }
        mp.findViewById<View>(R.id.btnDislike)?.setOnClickListener { runCatching { mediaController?.sendDislike() } }
        mp.findViewById<View>(R.id.tvTitle)?.setOnClickListener {
            val pkg = mediaController?.activePackage() ?: getSettings().preferredMediaPackage ?: "ru.yandex.music"
            launchPackage(pkg)
        }
    }

    private fun bindMediaState(state: MediaUiState) {
        val mp = mediaPanel ?: return
        mp.findViewById<TextView>(R.id.tvTitle)?.text = state.title
        mp.findViewById<TextView>(R.id.tvArtist)?.text = state.subtitle
        mp.findViewById<TextView>(R.id.tvElapsed)?.text = state.elapsedLabel
        mp.findViewById<TextView>(R.id.tvDuration)?.text = state.durationLabel
        mp.findViewById<SeekBar>(R.id.seekTrack)?.progress = state.progressPermille
        mp.findViewById<ImageView>(R.id.btnPlayPause)?.setImageResource(
            if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
        )
        val cover = mp.findViewById<ImageView>(R.id.ivCover)
        val placeholder = mp.findViewById<View>(R.id.ivMediaPlaceholder)
        if (state.cover != null) {
            cover?.setImageBitmap(state.cover)
            cover?.visibility = View.VISIBLE
            placeholder?.visibility = View.GONE
        } else {
            cover?.visibility = View.INVISIBLE
            placeholder?.visibility = View.VISIBLE
        }
    }

    private fun toggleOverlay(panel: View?, onOpen: (() -> Unit)? = null) {
        panel ?: return
        if (activeOverlay === panel && panel.visibility == View.VISIBLE) {
            closeOverlays()
        } else {
            closeOverlays()
            onOpen?.invoke()
            overlayScrim?.visibility = View.VISIBLE
            overlayPanels?.visibility = View.VISIBLE
            panel.visibility = View.VISIBLE
            activeOverlay = panel
        }
    }

    fun closeOverlays() {
        journalOverlay?.hide()
        activeOverlay?.visibility = View.GONE
        activeOverlay = null
        overlayScrim?.visibility = View.GONE
        overlayPanels?.visibility = View.GONE
    }

    private fun toggleJournal() {
        val jo = journalOverlay ?: return
        if (jo.isVisible()) {
            closeOverlays()
        } else {
            closeOverlays()
            overlayScrim?.visibility = View.VISIBLE
            overlayPanels?.visibility = View.VISIBLE
            jo.show()
            activeOverlay = jo.rootView
        }
    }

    private fun wireQuickControls() {
        val v = quickControlsPanel ?: return
        v.findViewById<View>(R.id.btnCloseQuickControls)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnQuickScreenOff)?.setOnClickListener { platformActions.screenOff() }
        v.findViewById<View>(R.id.btnOpenAllSettings)?.setOnClickListener { toggleOverlay(settingsPanel) }
        v.findViewById<View>(R.id.btnQuickHeadUnitSettings)?.setOnClickListener { platformActions.openHeadUnitSettings() }
        v.findViewById<View>(R.id.btnNightDrive)?.setOnClickListener { toggleOverlay(nightDrivePanel, onOpen = ::refreshNightDrive) }
        v.findViewById<View>(R.id.btnPreferredWifi)?.setOnClickListener { platformActions.connectPreferredWifi() }
        v.findViewById<SeekBar>(R.id.seekQuickBrightness)?.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                v.findViewById<TextView>(R.id.tvQuickBrightnessVal)?.text = "$progress%"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                seekBar?.let { platformActions.applyBrightness(it.progress) }
            }
        })
    }

    private fun wireScenePicker() {
        val v = scenePickerPanel ?: return
        v.findViewById<View>(R.id.btnCloseScenePicker)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnSceneCity)?.setOnClickListener { selectScene(BuiltInProfiles.ID_CITY_70_30) }
        v.findViewById<View>(R.id.btnScene5050)?.setOnClickListener { selectScene(BuiltInProfiles.ID_SPLIT_50_50) }
        v.findViewById<View>(R.id.btnSceneInfo)?.setOnClickListener { selectScene(BuiltInProfiles.ID_INFO_50_25_25) }
        v.findViewById<View>(R.id.btnSceneFocus)?.setOnClickListener { selectScene(BuiltInProfiles.ID_FOCUS_100) }
        v.findViewById<View>(R.id.btnSceneMedia)?.setOnClickListener { selectScene(BuiltInProfiles.ID_MEDIA_100) }
        v.findViewById<View>(R.id.btnSceneCustom)?.setOnClickListener { selectScene(BuiltInProfiles.ID_CUSTOM) }
        v.findViewById<View>(R.id.btnOpenSceneEditorFromPicker)?.setOnClickListener { toggleOverlay(workspaceStudioPanel) }
    }

    private fun selectScene(profileId: String) {
        onSwitchScene(profileId)
        applySceneGeometry(profileId)
        closeOverlays()
    }

    private fun wireVehicleCenter() {
        val v = vehicleCenterPanel ?: return
        v.findViewById<View>(R.id.btnCloseVehicleCenter)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnOpenBoardJournal)?.setOnClickListener { toggleJournal() }
    }

    private fun refreshVehicleCenter() {
        val v = vehicleCenterPanel ?: return
        val status = VehicleStatus.from(getVehicleState())
        v.findViewById<TextView>(R.id.tvClimateTempLeft)?.text = status.climateTempDriverC?.let { String.format(Locale.US, "%.0f°", it) } ?: "--"
        v.findViewById<ProgressBar>(R.id.pbClimateFan)?.progress = (status.climateFanLevelCan1 ?: 0).coerceIn(0, 5)
        v.findViewById<TextView>(R.id.tvOutsideUnderTitle)?.text = status.outsideTempC?.let { String.format(Locale.US, "%.1f°", it) } ?: "--"
        v.findViewById<SportCockpitView>(R.id.sportCockpitGauge)?.updateMetrics(
            speed = status.displaySpeed,
            rpm = status.displayRpm,
            gear = status.gearLabel ?: status.gearFromCan1,
            speedStale = status.speedStale,
            rpmStale = status.rpmStale,
            gas = status.gasPedalPercent,
            coolant = status.coolantTempC,
            voltage = status.batteryVoltage,
            fuel = status.fuelPercent,
            range = status.rangeKm,
            rangeEstimated = status.rangeKmIsEstimate
        )
    }

    private fun wireDiagnostics() {
        val v = diagnosticsPanel ?: return
        v.findViewById<View>(R.id.btnCloseDiagnostics)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnToggleWifiAdb)?.setOnClickListener { platformActions.toggleWifiAdb() }
    }

    private fun wireSettings() {
        val v = settingsPanel ?: return
        v.findViewById<View>(R.id.btnCloseSettingsV3)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnPreviewTheme)?.setOnClickListener {
            updateSettings { s ->
                val next = if (s.cockpitTheme == CockpitTheme.CLASSIC) CockpitTheme.MODERN else CockpitTheme.CLASSIC
                s.copy(cockpitTheme = next)
            }
        }
        v.findViewById<View>(R.id.btnPreviewAppearance)?.setOnClickListener {
            updateSettings { s ->
                val entries = CockpitAppearance.entries
                val next = entries[(entries.indexOf(s.cockpitAppearance) + 1) % entries.size]
                s.copy(cockpitAppearance = next)
            }
        }
        v.findViewById<View>(R.id.btnToggleAccent)?.setOnClickListener {
            updateSettings { s ->
                val entries = AccentTheme.entries
                val next = entries[(entries.indexOf(s.accentTheme) + 1) % entries.size]
                s.copy(accentTheme = next)
            }
        }
        v.findViewById<View>(R.id.btnApplyAppearance)?.setOnClickListener {
            applyTheme(getSettings())
            closeOverlays()
        }
    }

    private fun wireNightDrive() {
        nightDrivePanel?.setOnClickListener { closeOverlays() }
    }

    private fun refreshNightDrive() {
        val v = nightDrivePanel ?: return
        val status = VehicleStatus.from(getVehicleState())
        v.findViewById<TextView>(R.id.tvNightDriveClock)?.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        v.findViewById<TextView>(R.id.tvNightDriveSpeed)?.text = status.displaySpeed?.toString() ?: "--"
    }

    private fun wireDrawerFilters() {
        val v = drawerPanel ?: return
        v.findViewById<View>(R.id.btnCloseDrawer)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.catAll)?.setOnClickListener { populateDrawer(AppCategory.ALL) }
        v.findViewById<View>(R.id.catAuto)?.setOnClickListener { populateDrawer(AppCategory.AUTO) }
        v.findViewById<View>(R.id.catNavi)?.setOnClickListener { populateDrawer(AppCategory.NAVI) }
        v.findViewById<View>(R.id.catMedia)?.setOnClickListener { populateDrawer(AppCategory.MEDIA) }
    }

    private fun populateDrawer(filter: AppCategory = AppCategory.ALL) {
        val grid = drawerPanel?.findViewById<GridView>(R.id.gridApps) ?: return
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = activity.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        val raw = resolved.mapNotNull { info ->
            val ai = info.activityInfo ?: return@mapNotNull null
            RawAppInfo(ai.packageName, ai.name, info.loadLabel(activity.packageManager)?.toString() ?: ai.packageName)
        }
        val apps = AppDrawerCatalog.curate(raw, showSystemApps = getSettings().showSystemApps)
            .filter { filter == AppCategory.ALL || it.category == filter }
        grid.adapter = object : BaseAdapter() {
            override fun getCount(): Int = apps.size
            override fun getItem(position: Int): Any = apps[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val card = convertView ?: LayoutInflater.from(activity).inflate(R.layout.item_catalog_card, parent, false)
                val app = apps[position]
                card.findViewById<TextView>(R.id.cardName)?.text = app.displayLabel
                card.findViewById<ImageView>(R.id.cardIcon)?.setImageDrawable(
                    runCatching { activity.packageManager.getApplicationIcon(app.packageName) }.getOrNull()
                )
                card.setOnClickListener {
                    launchPackage(app.packageName)
                    closeOverlays()
                }
                return card
            }
        }
    }

    private fun statusBarHeightPx(): Int {
        val id = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) activity.resources.getDimensionPixelSize(id) else 0
    }

    private fun launchPackage(packageName: String) {
        runCatching {
            val launch = activity.packageManager.getLaunchIntentForPackage(packageName)
            if (launch != null) activity.startActivity(launch)
        }
    }
}

package com.c207.drive.ui.controllers

import android.content.Intent
import android.content.pm.PackageManager
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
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
 * Thin View-binding host for the exact pixel-tuned `main` UI layouts and custom views
 * (`activity_main.xml`, `view_shell_dock.xml`, `view_media_companion.xml`,
 * `MiniCockpitWidgetView`, `SportCockpitView`, `CockpitThemeEngine`, `BoardJournalOverlay`,
 * and all `overlay_*.xml`), wired strictly to `redesign-techdebt`'s clean backend
 * (Hilt, Room, DataStore, VehicleStateStore, DebugDiagnosticsOwner, VdHostController).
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
    private var mediaPanel: View? = null
    private var activeOverlay: View? = null
    private var lastAppliedThemeKey: String = ""

    fun inflate(): View {
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        rootView = root

        val workspaceLayer = root.findViewById<FrameLayout>(R.id.workspaceLayer)
        overlayPanels = root.findViewById(R.id.overlayPanels)
        overlayPanels?.setPadding(0, 32, 0, 0)
        overlayScrim = root.findViewById(R.id.overlayScrim)
        overlayScrim?.setOnClickListener { closeOverlays() }

        // Bind exact original dock (`view_shell_dock.xml`)
        tvDockClock = root.findViewById(R.id.tvDockClock)
        updateClock()
        root.findViewById<View>(R.id.dockBack)?.setOnClickListener { closeOverlays() }
        root.findViewById<View>(R.id.dockApps)?.setOnClickListener { toggleDrawer() }
        root.findViewById<View>(R.id.dockScene)?.setOnClickListener { toggleScenePicker() }
        root.findViewById<View>(R.id.dockComand)?.setOnClickListener { toggleVehicleCenter() }
        root.findViewById<View>(R.id.dockQuickControls)?.setOnClickListener { toggleQuickControls() }
        root.findViewById<View>(R.id.dockVehicle)?.setOnClickListener { toggleJournal() }

        // Bind exact original E-Coupe zone (`MiniCockpitWidgetView` + climate strip + C207 render)
        miniCockpit = root.findViewById(R.id.miniCockpitWidget)
        tvZone3ClimL = root.findViewById(R.id.tvZone3ClimL)
        tvZone3ClimR = root.findViewById(R.id.tvZone3ClimR)
        tvZone3ClimStatus = root.findViewById(R.id.tvZone3ClimStatus)
        pbZone3ClimFan = root.findViewById(R.id.pbZone3ClimFan)
        pbZone3ClimFan?.max = 5
        tvZone3TripFooter = root.findViewById(R.id.tvZone3TripFooter)
        tvZone3CanStatus = root.findViewById(R.id.tvZone3CanStatus)

        val screenW = activity.resources.displayMetrics.widthPixels
        root.findViewById<View>(R.id.vehicleZoneCard)?.let { vz ->
            vz.visibility = View.VISIBLE
            vz.layoutParams = (vz.layoutParams as? FrameLayout.LayoutParams
                ?: FrameLayout.LayoutParams((screenW * 0.265f).toInt(), ViewGroup.LayoutParams.MATCH_PARENT)).apply {
                width = (screenW * 0.265f).toInt()
                height = ViewGroup.LayoutParams.MATCH_PARENT
                gravity = Gravity.END
                marginEnd = 10
                topMargin = 10
                bottomMargin = 10
            }
            vz.setOnClickListener {
                updateSettings { it.copy(showFuelLiters = !it.showFuelLiters) }
            }
        }
        tvZone3TripFooter?.setOnClickListener { toggleJournal() }

        // Mount VD host (left) and exact original `view_media_companion.xml` (center)
        if (workspaceLayer != null) {
            val vdContainer = vdHostController.createContainer()
            workspaceLayer.addView(
                vdContainer,
                0,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            mediaPanel = LayoutInflater.from(activity).inflate(R.layout.view_media_companion, workspaceLayer, false).also { mp ->
                val lp = FrameLayout.LayoutParams(
                    (screenW * 0.23f).toInt(),
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply {
                    gravity = Gravity.END
                    marginEnd = (screenW * 0.275f).toInt() + 10
                    topMargin = 10
                    bottomMargin = 10
                }
                workspaceLayer.addView(mp, lp)
                bindMediaControls(mp)
            }
            workspaceLayer.doOnLayout {
                vdHostController.restoreCurrentScene()
            }
        }

        // Exact original theme engine from `main`
        themeEngine = CockpitThemeEngine(root)
        applyTheme(getSettings())

        // Exact original 8-tab BoardJournalOverlay (1,308 LOC) from `main`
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

        // Live MediaSessionController from `:feature-media`
        mediaController = MediaSessionController(
            context = activity,
            onStateChanged = { state -> bindMediaState(state) }
        )

        return root
    }

    fun start() {
        updateClock()
        runCatching { mediaController?.start() }
        onVehicleState(getVehicleState())
    }

    fun stop() {
        runCatching { mediaController?.stop() }
    }

    fun applyTheme(settings: DriveSettings) {
        val key = "${settings.cockpitTheme}|${settings.cockpitAppearance}|${settings.accentTheme}"
        if (key == lastAppliedThemeKey) return
        lastAppliedThemeKey = key
        runCatching {
            themeEngine?.apply(settings.cockpitTheme, settings.cockpitAppearance, settings.accentTheme)
        }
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

    private fun showOverlayView(view: View) {
        closeOverlays()
        overlayScrim?.visibility = View.VISIBLE
        overlayPanels?.visibility = View.VISIBLE
        if (view.parent == null) {
            overlayPanels?.addView(
                view,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        view.visibility = View.VISIBLE
        activeOverlay = view
    }

    fun closeOverlays() {
        journalOverlay?.hide()
        activeOverlay?.let { v ->
            if (v !== journalOverlay?.rootView) {
                (v.parent as? ViewGroup)?.removeView(v)
            }
        }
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

    private fun toggleQuickControls() {
        val v = LayoutInflater.from(activity).inflate(R.layout.overlay_quick_controls, overlayPanels, false)
        v.findViewById<View>(R.id.btnCloseQuickControls)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnQuickScreenOff)?.setOnClickListener { platformActions.screenOff() }
        v.findViewById<View>(R.id.btnOpenAllSettings)?.setOnClickListener { toggleSettings() }
        v.findViewById<View>(R.id.btnQuickHeadUnitSettings)?.setOnClickListener { platformActions.openHeadUnitSettings() }
        v.findViewById<View>(R.id.btnNightDrive)?.setOnClickListener { toggleNightDrive() }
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
        showOverlayView(v)
    }

    private fun toggleScenePicker() {
        val v = LayoutInflater.from(activity).inflate(R.layout.overlay_scene_picker, overlayPanels, false)
        v.findViewById<View>(R.id.btnCloseScenePicker)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnSceneCity)?.setOnClickListener { onSwitchScene(BuiltInProfiles.ID_CITY_70_30); closeOverlays() }
        v.findViewById<View>(R.id.btnScene5050)?.setOnClickListener { onSwitchScene(BuiltInProfiles.ID_SPLIT_50_50); closeOverlays() }
        v.findViewById<View>(R.id.btnSceneInfo)?.setOnClickListener { onSwitchScene(BuiltInProfiles.ID_INFO_50_25_25); closeOverlays() }
        v.findViewById<View>(R.id.btnSceneFocus)?.setOnClickListener { onSwitchScene(BuiltInProfiles.ID_FOCUS_100); closeOverlays() }
        v.findViewById<View>(R.id.btnSceneMedia)?.setOnClickListener { onSwitchScene(BuiltInProfiles.ID_MEDIA_100); closeOverlays() }
        v.findViewById<View>(R.id.btnSceneCustom)?.setOnClickListener { onSwitchScene(BuiltInProfiles.ID_CUSTOM); closeOverlays() }
        showOverlayView(v)
    }

    private fun toggleVehicleCenter() {
        val v = LayoutInflater.from(activity).inflate(R.layout.overlay_vehicle_center, overlayPanels, false)
        val status = VehicleStatus.from(getVehicleState())
        v.findViewById<View>(R.id.btnCloseVehicleCenter)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnOpenBoardJournal)?.setOnClickListener { toggleJournal() }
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
        showOverlayView(v)
    }

    private fun toggleDiagnostics() {
        val v = LayoutInflater.from(activity).inflate(R.layout.overlay_diagnostics, overlayPanels, false)
        v.findViewById<View>(R.id.btnCloseDiagnostics)?.setOnClickListener { closeOverlays() }
        v.findViewById<View>(R.id.btnToggleWifiAdb)?.setOnClickListener { platformActions.toggleWifiAdb() }
        val status = VehicleStatus.from(getVehicleState())
        v.findViewById<TextView>(R.id.tvDiagnosticsInfo)?.text = buildString {
            appendLine("ОЖ (0x355.b0): ${status.coolantTempC ?: "--"} °C")
            appendLine("ОЖ (0x231.b1): ${status.coolantSecondaryC ?: "--"} °C")
            appendLine("Темп. 0x355.b1 (не КПП): ${status.temp355B1C ?: "--"} °C")
            appendLine("Режим скорости: ${when (status.limActive) { true -> "Режим LIM"; false -> "Режим TEMPO"; null -> "--" }}")
            appendLine("EventService: ${getEventServiceStatus()}")
        }
        v.findViewById<TextView>(R.id.tvDiagnosticEvents)?.text = getEventServiceEvents().take(1800)
        showOverlayView(v)
    }

    private fun toggleSettings() {
        val v = LayoutInflater.from(activity).inflate(R.layout.overlay_settings_v3, overlayPanels, false)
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
        showOverlayView(v)
    }

    private fun toggleNightDrive() {
        val v = LayoutInflater.from(activity).inflate(R.layout.overlay_night_drive, overlayPanels, false)
        val status = VehicleStatus.from(getVehicleState())
        v.findViewById<TextView>(R.id.tvNightDriveClock)?.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        v.findViewById<TextView>(R.id.tvNightDriveSpeed)?.text = status.displaySpeed?.toString() ?: "--"
        v.setOnClickListener { closeOverlays() }
        showOverlayView(v)
    }

    private fun toggleDrawer() {
        val v = LayoutInflater.from(activity).inflate(R.layout.overlay_drawer, overlayPanels, false)
        v.findViewById<View>(R.id.btnCloseDrawer)?.setOnClickListener { closeOverlays() }
        val grid = v.findViewById<android.widget.GridView>(R.id.gridApps)
        fun renderApps(filter: AppCategory) {
            grid ?: return
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = activity.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            val raw = resolved.mapNotNull { info ->
                val ai = info.activityInfo ?: return@mapNotNull null
                RawAppInfo(ai.packageName, ai.name, info.loadLabel(activity.packageManager)?.toString() ?: ai.packageName)
            }
            val apps = AppDrawerCatalog.curate(raw, showSystemApps = getSettings().showSystemApps)
                .filter { filter == AppCategory.ALL || it.category == filter }
            grid.adapter = object : android.widget.BaseAdapter() {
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
        renderApps(AppCategory.ALL)
        v.findViewById<View>(R.id.catAll)?.setOnClickListener { renderApps(AppCategory.ALL) }
        v.findViewById<View>(R.id.catAuto)?.setOnClickListener { renderApps(AppCategory.AUTO) }
        v.findViewById<View>(R.id.catNavi)?.setOnClickListener { renderApps(AppCategory.NAVI) }
        v.findViewById<View>(R.id.catMedia)?.setOnClickListener { renderApps(AppCategory.MEDIA) }
        showOverlayView(v)
    }

    private fun launchPackage(packageName: String) {
        runCatching {
            val launch = activity.packageManager.getLaunchIntentForPackage(packageName)
            if (launch != null) activity.startActivity(launch)
        }
    }
}

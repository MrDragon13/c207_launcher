package com.c207.drive

import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.GridView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var settingsStore: DriveSettingsStore
    private lateinit var settings: DriveSettings
    private lateinit var navHost: NavigationHost
    private lateinit var mediaController: MediaSessionController
    private lateinit var eventBridge: EventCenterBridge
    private lateinit var telemetryController: TelemetryController

    private var left70Bounds = Rect(0, 112, 1680, 896)
    private var fullBounds = Rect(0, 112, 2400, 896)
    private var activeCategory = AppCategory.ALL
    private var curatedApps = emptyList<CuratedAppEntry>()

    private lateinit var dashboardLayer: View
    private lateinit var drawerOverlay: View
    private lateinit var settingsOverlay: View
    private lateinit var gridApps: GridView

    private lateinit var tvSpeed: TextView
    private lateinit var tvWeather: TextView
    private lateinit var progressRpmSide: ProgressBar
    private lateinit var tvCanSummary: TextView
    private lateinit var progressRpmDash: ProgressBar

    private lateinit var ivCover: ImageView
    private lateinit var tvTitle: TextView
    private lateinit var tvArtist: TextView
    private lateinit var seekTrack: SeekBar
    private lateinit var tvElapsed: TextView
    private lateinit var tvDuration: TextView
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnLike: ImageButton
    private lateinit var btnDislike: ImageButton

    private lateinit var tvDiagnosticsInfo: TextView
    private lateinit var tvCanLiveLog: TextView
    private lateinit var btnToggleStartup: Button
    private lateinit var btnToggleAccent: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        settingsStore = DriveSettingsStore(this)
        settings = settingsStore.load()
        navHost = FreeformNavigationHost()

        bindViews()
        setupInsets()
        setupCoreControllers()
        setupClickListeners()
        applyThemeAccent()
        loadCuratedApps()

        if (settings.startupMode == StartupMode.DRIVING_7030) {
            window.decorView.postDelayed({
                navHost.launchAppInZone(this, settings.defaultNavPackage, null, left70Bounds)
            }, 600L)
        }
    }

    override fun onStart() {
        super.onStart()
        mediaController.start()
        eventBridge.start()
        telemetryController.start()
    }

    override fun onStop() {
        super.onStop()
        mediaController.stop()
        eventBridge.stop()
        telemetryController.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        navHost.release()
    }

    private fun bindViews() {
        dashboardLayer = findViewById(R.id.dashboardLayer)
        drawerOverlay = findViewById(R.id.drawerOverlay)
        settingsOverlay = findViewById(R.id.settingsOverlay)
        gridApps = findViewById(R.id.gridApps)

        tvSpeed = findViewById(R.id.tvSpeed)
        tvWeather = findViewById(R.id.tvWeather)
        progressRpmSide = findViewById(R.id.progressRpmSide)
        tvCanSummary = findViewById(R.id.tvCanSummary)
        progressRpmDash = findViewById(R.id.progressRpmDash)

        ivCover = findViewById(R.id.ivCover)
        tvTitle = findViewById(R.id.tvTitle)
        tvArtist = findViewById(R.id.tvArtist)
        seekTrack = findViewById(R.id.seekTrack)
        tvElapsed = findViewById(R.id.tvElapsed)
        tvDuration = findViewById(R.id.tvDuration)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnLike = findViewById(R.id.btnLike)
        btnDislike = findViewById(R.id.btnDislike)

        tvDiagnosticsInfo = findViewById(R.id.tvDiagnosticsInfo)
        tvCanLiveLog = findViewById(R.id.tvCanLiveLog)
        btnToggleStartup = findViewById(R.id.btnToggleStartup)
        btnToggleAccent = findViewById(R.id.btnToggleAccent)
    }

    private fun setupInsets() {
        val root = findViewById<View>(R.id.rootLayout)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val sys = insets.getInsets(WindowInsets.Type.systemBars())
            val b = windowManager.currentWindowMetrics.bounds
            val z70 = DisplayMetricsCalculator.calculateLeft70Bounds(b.width(), b.height(), sys.left, sys.top, sys.right, sys.bottom)
            val zFull = DisplayMetricsCalculator.calculateFullscreenBounds(b.width(), b.height(), sys.left, sys.top, sys.right, sys.bottom)
            left70Bounds = Rect(z70.left, z70.top, z70.right, z70.bottom)
            fullBounds = Rect(zFull.left, zFull.top, zFull.right, zFull.bottom)
            updateDiagnosticsView()
            insets
        }
    }

    private fun setupCoreControllers() {
        mediaController = MediaSessionController(this) { state -> renderMedia(state) }
        telemetryController = TelemetryController(this, settings.speedSource) { t -> renderTelemetry(t) }
        eventBridge = EventCenterBridge(
            context = this,
            onCanUpdated = { can -> telemetryController.updateCanState(can) },
            onWakeFromAcc = { if (settings.autoRestoreAfterAcc) navHost.ensureZoneGeometry(left70Bounds) },
            onCameraClosed = { if (settings.autoRestoreAfter360) navHost.ensureZoneGeometry(left70Bounds) },
            onKnobRotate = { dir ->
                val cur = currentFocus ?: window.decorView
                val next = cur.focusSearch(if (dir > 0) View.FOCUS_FORWARD else View.FOCUS_BACKWARD)
                next?.requestFocus()
            },
            onCanLogEvent = {
                if (settingsOverlay.visibility == View.VISIBLE) {
                    tvCanLiveLog.text = eventBridge.getRecentLogs().joinToString("\n")
                }
            }
        )
    }

    private fun setupClickListeners() {
        findViewById<Button>(R.id.cardNaviYandex).setOnClickListener { launchMap("ru.yandex.yandexnavi") }
        findViewById<Button>(R.id.cardNavi2Gis).setOnClickListener { launchMap("ru.dublgis.dgismobile") }
        findViewById<Button>(R.id.cardNaviGoogle).setOnClickListener { launchMap("com.google.android.apps.maps") }

        findViewById<Button>(R.id.btnTileComand).setOnClickListener { EventCenterBridge.switchToComand(this) }
        findViewById<Button>(R.id.btnTileCam360).setOnClickListener { launchFull("com.ivicar.avm") }
        findViewById<Button>(R.id.btnTileDsp).setOnClickListener { launchFull("com.szchoiceway.dsp") }
        findViewById<Button>(R.id.btnTileZlink).setOnClickListener { launchFull("com.zjinnova.zlink") }
        findViewById<Button>(R.id.btnTileSettings).setOnClickListener { showOverlay(settingsOverlay) }

        findViewById<ImageButton>(R.id.dockApps).setOnClickListener {
            if (drawerOverlay.visibility == View.VISIBLE) showOverlay(dashboardLayer)
            else showOverlay(drawerOverlay)
        }
        findViewById<ImageButton>(R.id.dockComand).setOnClickListener { EventCenterBridge.switchToComand(this) }
        findViewById<ImageButton>(R.id.dockCam360).setOnClickListener { launchFull("com.ivicar.avm") }
        findViewById<ImageButton>(R.id.dockMap).setOnClickListener {
            if (navHost.currentPackage() != null) {
                navHost.toggleFullscreen(this, fullBounds, left70Bounds)
            } else {
                launchMap(settings.defaultNavPackage)
            }
        }
        findViewById<ImageButton>(R.id.dockMap).setOnLongClickListener {
            val order = listOf("ru.yandex.yandexnavi", "ru.dublgis.dgismobile", "com.google.android.apps.maps")
            val nextIdx = (order.indexOf(settings.defaultNavPackage) + 1) % order.size
            settings = settings.copy(defaultNavPackage = order[nextIdx])
            settingsStore.save(settings)
            launchMap(settings.defaultNavPackage)
            true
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
                launchFull("ru.yandex.music")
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

        findViewById<Button>(R.id.catAll).setOnClickListener { activeCategory = AppCategory.ALL; refreshDrawerGrid() }
        findViewById<Button>(R.id.catAuto).setOnClickListener { activeCategory = AppCategory.AUTO; refreshDrawerGrid() }
        findViewById<Button>(R.id.catNavi).setOnClickListener { activeCategory = AppCategory.NAVI; refreshDrawerGrid() }
        findViewById<Button>(R.id.catMedia).setOnClickListener { activeCategory = AppCategory.MEDIA; refreshDrawerGrid() }
        findViewById<Button>(R.id.btnCloseDrawer).setOnClickListener { showOverlay(dashboardLayer) }

        findViewById<Button>(R.id.btnCloseSettings).setOnClickListener { showOverlay(dashboardLayer) }
        btnToggleStartup.setOnClickListener {
            val next = if (settings.startupMode == StartupMode.DASHBOARD) StartupMode.DRIVING_7030 else StartupMode.DASHBOARD
            settings = settings.copy(startupMode = next)
            settingsStore.save(settings)
            applyThemeAccent()
        }
        btnToggleAccent.setOnClickListener {
            val values = AccentTheme.values()
            val next = values[(values.indexOf(settings.accentTheme) + 1) % values.size]
            settings = settings.copy(accentTheme = next)
            settingsStore.save(settings)
            applyThemeAccent()
        }
        findViewById<Button>(R.id.btnScreenOff).setOnClickListener { EventCenterBridge.triggerScreenOff(this) }
    }

    private fun launchMap(pkg: String) {
        navHost.launchAppInZone(this, pkg, null, left70Bounds)
    }

    private fun launchFull(pkg: String) {
        packageManager.getLaunchIntentForPackage(pkg)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(it)
        }
    }

    private fun showOverlay(target: View) {
        dashboardLayer.visibility = if (target == dashboardLayer) View.VISIBLE else View.GONE
        drawerOverlay.visibility = if (target == drawerOverlay) View.VISIBLE else View.GONE
        settingsOverlay.visibility = if (target == settingsOverlay) View.VISIBLE else View.GONE
        if (target == settingsOverlay) updateDiagnosticsView()
    }

    private fun applyThemeAccent() {
        btnToggleStartup.text = if (settings.startupMode == StartupMode.DASHBOARD) "Старт: Дашборд" else "Старт: 70/30"
        btnToggleAccent.text = when (settings.accentTheme) {
            AccentTheme.NTG_AMBER -> "Акцент: Янтарь NTG"
            AccentTheme.AMG_ICE -> "Акцент: Лёд AMG"
            AccentTheme.POLAR_WHITE -> "Акцент: Белый"
        }
        val color = settings.accentTheme.hexColor
        progressRpmDash.progressTintList = android.content.res.ColorStateList.valueOf(color)
        progressRpmSide.progressTintList = android.content.res.ColorStateList.valueOf(color)
        seekTrack.progressTintList = android.content.res.ColorStateList.valueOf(color)
        seekTrack.thumbTintList = android.content.res.ColorStateList.valueOf(color)
    }

    private fun renderMedia(s: MediaUiState) {
        tvTitle.text = s.title
        tvArtist.text = s.subtitle
        if (s.cover != null) ivCover.setImageBitmap(s.cover) else ivCover.setImageDrawable(null)
        seekTrack.progress = s.progressPermille
        tvElapsed.text = s.elapsedLabel
        tvDuration.text = s.durationLabel
        btnPlayPause.setImageResource(if (s.isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        btnLike.visibility = if (s.hasLike) View.VISIBLE else View.GONE
        btnDislike.visibility = if (s.hasDislike) View.VISIBLE else View.GONE
    }

    private fun renderTelemetry(t: TelemetryState) {
        val spd = t.speedKmh?.toString() ?: "--"
        tvSpeed.text = if (t.isParked) "P · $spd км/ч" else "$spd км/ч"
        tvWeather.text = if (t.weatherLabel.isNotEmpty()) t.weatherLabel else "--°C"
        val rpmVal = (t.rpm ?: 0).coerceIn(0, 7000)
        progressRpmSide.progress = rpmVal
        progressRpmDash.progress = rpmVal

        val can = t.canState
        val statusParts = mutableListOf<String>()
        statusParts.add(if (t.isParked) "Парковка (P)" else "В движении · $spd км/ч")
        t.rpm?.let { statusParts.add("$it об/мин") }
        if (can.seatbeltAlert == true) statusParts.add("Ремень!")
        if (can.rawHexDump.isNotEmpty()) statusParts.add("CAN OK")
        tvCanSummary.text = statusParts.joinToString(" · ")
    }

    private fun loadCuratedApps() {
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = packageManager.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
        val raw = resolved.map { ri ->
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
        val items = if (activeCategory == AppCategory.ALL) curatedApps
        else curatedApps.filter { it.category == activeCategory }

        gridApps.adapter = object : BaseAdapter() {
            override fun getCount(): Int = items.size
            override fun getItem(p: Int): Any = items[p]
            override fun getItemId(p: Int): Long = p.toLong()
            override fun getView(p: Int, convertView: View?, parent: ViewGroup?): View {
                val item = items[p]
                val btn = (convertView as? Button) ?: Button(this@MainActivity).apply {
                    setBackgroundResource(R.drawable.btn_oem)
                    setTextColor(getColor(R.color.text_primary))
                    isAllCaps = false
                    textSize = 14f
                    minHeight = 140
                    setPadding(12, 16, 12, 16)
                    isFocusable = true
                }
                btn.text = item.displayLabel
                btn.setOnClickListener { launchFull(item.packageName) }
                btn.setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(item.displayLabel)
                        .setItems(arrayOf("Открыть в 70% слева", "Открыть на весь экран")) { _, which ->
                            if (which == 0) navHost.launchAppInZone(this@MainActivity, item.packageName, item.activityName, left70Bounds)
                            else launchFull(item.packageName)
                        }
                        .show()
                    true
                }
                return btn
            }
        }
    }

    private fun updateDiagnosticsView() {
        tvDiagnosticsInfo.text = buildString {
            appendLine("UID: ${Process.myUid()} | NotificationListener: ${mediaController.isListenerGranted()}")
            appendLine("Active Media: ${mediaController.activePackage() ?: "none"}")
            appendLine("Zone 70%: $left70Bounds | Full: $fullBounds")
            append("Default Nav: ${settings.defaultNavPackage} | Startup: ${settings.startupMode}")
        }
        val logs = eventBridge.getRecentLogs()
        if (logs.isNotEmpty()) tvCanLiveLog.text = logs.joinToString("\n")
    }
}

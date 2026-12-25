package com.c207.drive.ui.shell

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.graphics.Bitmap
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.view.animation.PathInterpolator
import com.c207.drive.R
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SpeedSource
import com.c207.drive.settings.StartupMode
import com.c207.drive.settings.SteeringThresholdSteps
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.art.blurAlbumBackdrop
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import com.c207.drive.ui.theme.CockpitThemeEngine

/**
 * Owns:
 * - `overlay_quick_controls.xml` (brightness, normal/night-drive/off, Wi-Fi, Interface, System)
 * - `overlay_night_drive.xml` (clock + speed blackout overlay with verified brightness restore)
 * - `overlay_settings_v3.xml` (all 6 interactive tabs + inflated `view_theme_preview.xml`)
 * - `overlay_diagnostics.xml` (all 8 action buttons + full status + live EventCenter log)
 */
class QuickControlsAndSettingsController(
    root: View,
    private val settingsProvider: () -> DriveSettings,
    private val onSettingsMutated: (DriveSettings) -> Unit,
    private val callbacks: Callbacks,
    private val isDebuggable: Boolean = false,
    private val useExternalNightDim: Boolean = false,
) {
    interface Callbacks {
        fun onBrightnessChanged(percent: Int)
        fun onScreenOff()
        fun onPreferredWifiClick()
        fun onPreferredWifiLongClick()
        fun onOpenSettingsV3()
        fun onOpenHeadUnitSettings()
        fun onOpenAndroidSettings()
        fun onChooseHomeApp()
        fun onOpenSceneEditor()
        fun onSyncCarTime()
        fun onCheckLocalApk()
        fun onBackupSettings()
        fun onRestoreSettings()
        fun onOpenDiagnostics()
        fun onToggleWifiAdb()
        fun onOpenWireGuard()
        fun onSaveDiagLog()
        fun onShareDiagLog()
        fun onToggleEvtCallbacks()
        fun onDemoArtworkMotion()
        fun onOpenVdLab()
        fun onToggleDebugRecord()
        fun onCloseOverlay()
        fun onApplyAppearance(theme: CockpitTheme, appearance: CockpitAppearance, accent: AccentTheme, motionMode: MotionMode)
        fun onToggleDebugHttp(enabled: Boolean)
        fun onNightDriveChanged(active: Boolean)
    }

    // Quick Controls
    val quickControlsPanel: View = root.findViewById(R.id.quickControlsPanel)
    private val tvQuickBrightnessVal: TextView = root.findViewById(R.id.tvQuickBrightnessVal)
    private val seekQuickBrightness: SeekBar = root.findViewById(R.id.seekQuickBrightness)
    private val btnCloseQuickControls: View = root.findViewById(R.id.btnCloseQuickControls)
    private val btnNormalDisplay: View = root.findViewById(R.id.btnNormalDisplay)
    private val btnNightDrive: View = root.findViewById(R.id.btnNightDrive)
    private val btnQuickScreenOff: View = root.findViewById(R.id.btnQuickScreenOff)
    private val btnPreferredWifi: Button = root.findViewById(R.id.btnPreferredWifi)
    private val btnOpenAllSettings: View = root.findViewById(R.id.btnOpenAllSettings)
    private val btnQuickHeadUnitSettings: View = root.findViewById(R.id.btnQuickHeadUnitSettings)

    // Night Drive
    val nightDriveOverlay: View = root.findViewById(R.id.nightDriveOverlay)
    private val tvNightDriveClock: TextView = root.findViewById(R.id.tvNightDriveClock)
    private val tvNightDriveSpeed: TextView = root.findViewById(R.id.tvNightDriveSpeed)

    // Settings V3 (6 tabs)
    val settingsV3Panel: View = root.findViewById(R.id.settingsV3Panel)
    private val btnCloseSettingsV3: View = root.findViewById(R.id.btnCloseSettingsV3)
    private val tabs = listOf<Pair<View, View>>(
        root.findViewById<View>(R.id.settingsTabAppearance) to root.findViewById(R.id.settingsPageAppearance),
        root.findViewById<View>(R.id.settingsTabMusic) to root.findViewById(R.id.settingsPageMusic),
        root.findViewById<View>(R.id.settingsTabStartup) to root.findViewById(R.id.settingsPageStartup),
        root.findViewById<View>(R.id.settingsTabCar) to root.findViewById(R.id.settingsPageCar),
        root.findViewById<View>(R.id.settingsTabSystem) to root.findViewById(R.id.settingsPageSystem),
        root.findViewById<View>(R.id.settingsTabService) to root.findViewById(R.id.settingsPageService),
    )

    // Appearance + live preview
    private val appearancePreviewContainer: FrameLayout = root.findViewById(R.id.appearancePreview)
    private val previewView: View = if (appearancePreviewContainer.childCount == 0) {
        LayoutInflater.from(root.context).inflate(R.layout.view_theme_preview, appearancePreviewContainer, true)
    } else appearancePreviewContainer
    private val previewEngine: CockpitThemeEngine? = runCatching { CockpitThemeEngine(previewView) }.getOrNull()
    private val tvThemePreviewTitle: TextView? = previewView.findViewById(R.id.tvThemePreviewTitle)
    private val tvThemePreviewDetail: TextView? = previewView.findViewById(R.id.tvThemePreviewDetail)
    private val btnPreviewTheme: Button = root.findViewById(R.id.btnPreviewTheme)
    private val btnPreviewAppearance: Button = root.findViewById(R.id.btnPreviewAppearance)
    private val btnAppearanceMotion: Button = root.findViewById(R.id.btnAppearanceMotion)
    private val btnApplyAppearance: View = root.findViewById(R.id.btnApplyAppearance)
    private val btnToggleAccent: Button = root.findViewById(R.id.btnToggleAccent)

    // Music
    private val switchMusicArtworkBackground: Switch = root.findViewById(R.id.switchMusicArtworkBackground)
    private val switchMusicArtworkBlur: Switch = root.findViewById(R.id.switchMusicArtworkBlur)
    private val switchMusicArtworkCenter: Switch = root.findViewById(R.id.switchMusicArtworkCenter)
    private val switchMusicBackgroundTexture: Switch = root.findViewById(R.id.switchMusicBackgroundTexture)
    private val switchMusicAutostart: Switch = root.findViewById(R.id.switchMusicAutostart)
    private val tvArtworkMotionVal: TextView = root.findViewById(R.id.tvArtworkMotionVal)
    private val seekArtworkMotion: SeekBar = root.findViewById(R.id.seekArtworkMotion)
    private val ivMusicPreviewBg: ImageView? = root.findViewById(R.id.ivMusicPreviewBg)
    private val ivMusicPreviewTexture: View? = root.findViewById(R.id.ivMusicPreviewTexture)
    private val ivMusicPreviewArt: ImageView? = root.findViewById(R.id.ivMusicPreviewArt)
    private val tvMusicPreviewTitle: TextView? = root.findViewById(R.id.tvMusicPreviewTitle)
    private val tvMusicPreviewSub: TextView? = root.findViewById(R.id.tvMusicPreviewSub)
    private var lastPreviewCover: Bitmap? = null
    private var lastPreviewTitle: String = ""
    private var lastPreviewSub: String = ""
    private var previewBlurredFor: Bitmap? = null
    private var previewBlurredBitmap: Bitmap? = null

    // Startup
    private val btnToggleStartup: Button = root.findViewById(R.id.btnToggleStartup)
    private val btnChooseHomeApp: Button = root.findViewById(R.id.btnChooseHomeApp)
    private val btnOpenSceneEditorFromSettings: View = root.findViewById(R.id.btnOpenSceneEditorFromSettings)
    private val switchPreferredWifiAuto: Switch = root.findViewById(R.id.switchPreferredWifiAuto)

    // Car
    private val switchWindowSmartLogic: Switch = root.findViewById(R.id.switchWindowSmartLogic)
    private val btnToggleSpeedSource: Button = root.findViewById(R.id.btnToggleSpeedSource)
    private val btnToggleAccRestore: Button = root.findViewById(R.id.btnToggleAccRestore)
    private val btnSyncCarTime: View = root.findViewById(R.id.btnSyncCarTime)
    private val btnToggleWheelArtwork: Button = root.findViewById(R.id.btnToggleWheelArtwork)
    private val btnSteeringThreshold: Button = root.findViewById(R.id.btnSteeringThreshold)
    private val btnBlinkerSpeed: Button = root.findViewById(R.id.btnBlinkerSpeed)

    // System
    private val btnQuickAndroidSettings: View = root.findViewById(R.id.btnQuickAndroidSettings)
    private val btnCheckLocalApk: View = root.findViewById(R.id.btnCheckLocalApk)
    private val btnBackupSettings: View = root.findViewById(R.id.btnBackupSettings)
    private val btnRestoreSettings: View = root.findViewById(R.id.btnRestoreSettings)

    // Service
    private val btnQuickCanLab: View = root.findViewById(R.id.btnQuickCanLab)
    private val btnToggleVdDpi: Button = root.findViewById(R.id.btnToggleVdDpi)
    private val btnToggleWifiAdbAuto: Button = root.findViewById(R.id.btnToggleWifiAdbAuto)
    private val btnToggleDebugHttp: Button = root.findViewById(R.id.btnToggleDebugHttp)
    private val tvDebugHttpHint: TextView = root.findViewById(R.id.tvDebugHttpHint)
    private val tvSettingsTopBarHeight: TextView = root.findViewById(R.id.tvSettingsTopBarHeight)

    // Diagnostics
    val diagnosticsPanel: View = root.findViewById(R.id.diagnosticsPanel)
    private val btnToggleWifiAdb: Button = root.findViewById(R.id.btnToggleWifiAdb)
    private val btnOpenWireGuard: View = root.findViewById(R.id.btnOpenWireGuard)
    private val btnSaveDiagLog: View = root.findViewById(R.id.btnSaveDiagLog)
    private val btnShareDiagLog: View = root.findViewById(R.id.btnShareDiagLog)
    private val btnToggleEvtCallbacks: Button = root.findViewById(R.id.btnToggleEvtCallbacks)
    private val btnDemoArtworkMotion: View = root.findViewById(R.id.btnDemoArtworkMotion)
    private val btnOpenVdLab: View = root.findViewById(R.id.btnOpenVdLab)
    private val btnToggleDebugRecord: Button = root.findViewById(R.id.btnToggleDebugRecord)
    private val btnCloseDiagnostics: View = root.findViewById(R.id.btnCloseDiagnostics)
    private val tvDiagnosticsInfo: TextView = root.findViewById(R.id.tvDiagnosticsInfo)
    private val tvDiagnosticEvents: TextView = root.findViewById(R.id.tvDiagnosticEvents)

    private var updatingUi = false
    private var lastSyncedBrightness: Int = 55
    private var savedBrightnessBeforeNightDrive: Int? = null
    private var nightDriveClosing: Boolean = false
    private var draftTheme: CockpitTheme = CockpitTheme.MODERN
    private var draftAppearance: CockpitAppearance = CockpitAppearance.NIGHT
    private var draftAccent: AccentTheme = AccentTheme.NTG_AMBER
    private var draftMotion: MotionMode = MotionMode.FULL

    init {
        bindQuickControls()
        bindNightDrive()
        bindSettingsTabs()
        bindDiagnostics()
        applyAccentColor(Color.parseColor("#E0BD87"))
        renderAppearanceButtons()
    }

    private fun bindQuickControls() {
        val amber = ColorStateList.valueOf(Color.parseColor("#E0BD87"))
        val trackBg = ColorStateList.valueOf(Color.parseColor("#44FFFFFF"))
        seekQuickBrightness.progressTintList = amber
        seekQuickBrightness.thumbTintList = amber
        seekQuickBrightness.progressBackgroundTintList = trackBg
        btnCloseQuickControls.setOnClickListener { callbacks.onCloseOverlay() }
        btnNormalDisplay.setOnClickListener { exitNightDrive() }
        btnNightDrive.setOnClickListener { enterNightDrive() }
        btnQuickScreenOff.setOnClickListener { callbacks.onScreenOff() }
        btnPreferredWifi.setOnClickListener { callbacks.onPreferredWifiClick() }
        btnPreferredWifi.setOnLongClickListener { callbacks.onPreferredWifiLongClick(); true }
        btnOpenAllSettings.setOnClickListener { callbacks.onOpenSettingsV3() }
        btnQuickHeadUnitSettings.setOnClickListener { callbacks.onOpenHeadUnitSettings() }
        seekQuickBrightness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (updatingUi) return
                val pct = progress.coerceIn(5, 100)
                lastSyncedBrightness = pct
                tvQuickBrightnessVal.text = "$pct%"
                if (fromUser) callbacks.onBrightnessChanged(pct)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    fun applyAccentColor(color: Int) {
        val csl = ColorStateList.valueOf(color)
        seekArtworkMotion.progressTintList = csl
        seekArtworkMotion.thumbTintList = csl
        seekQuickBrightness.progressTintList = csl
        seekQuickBrightness.thumbTintList = csl
    }

    fun renderQuickControls(brightnessPercent: Int, wifiStatus: String? = null) {
        val pct = brightnessPercent.coerceIn(5, 100)
        lastSyncedBrightness = pct
        updatingUi = true
        try {
            seekQuickBrightness.progress = pct
            tvQuickBrightnessVal.text = "$pct%"
            if (!wifiStatus.isNullOrBlank()) {
                btnPreferredWifi.text = "Wi-Fi · iPhone 16 pro — $wifiStatus"
            }
        } finally {
            updatingUi = false
        }
    }

    private fun bindNightDrive() {
        nightDriveOverlay.setOnClickListener { exitNightDrive() }
    }

    fun enterNightDrive() {
        val clocks = (nightDriveOverlay as? android.view.ViewGroup)?.getChildAt(0)
        val hint = nightDriveOverlay.findViewById<TextView>(R.id.nightHint)
        if (nightDriveOverlay.visibility == View.VISIBLE && !nightDriveClosing) return
        if (savedBrightnessBeforeNightDrive == null) {
            savedBrightnessBeforeNightDrive = lastSyncedBrightness.coerceIn(10, 100)
        }
        nightDriveClosing = false
        val mode = settingsProvider().motionMode
        val duration = when (mode) {
            MotionMode.FULL -> 450L
            MotionMode.REDUCED -> 180L
            MotionMode.OFF -> 0L
        }
        val hintFadeMs = when (mode) {
            MotionMode.FULL -> 350L
            MotionMode.REDUCED -> 150L
            MotionMode.OFF -> 0L
        }
        nightDriveOverlay.animate().cancel()
        clocks?.animate()?.cancel()
        hint?.animate()?.cancel()
        hint?.alpha = 1f
        nightDriveOverlay.alpha = if (duration > 0L) 0f else 1f
        clocks?.alpha = if (duration > 0L) 0f else 1f
        nightDriveOverlay.visibility = View.VISIBLE
        nightDriveOverlay.bringToFront()
        if (duration > 0L) {
            val curve = PathInterpolator(0.2f, 0f, 0f, 1f)
            nightDriveOverlay.animate().alpha(1f).setDuration(duration).setInterpolator(curve).start()
            clocks?.animate()?.alpha(1f)?.setStartDelay(duration / 3)?.setDuration(duration * 2 / 3)
                ?.setInterpolator(curve)?.start()
        }
        hint?.animate()?.alpha(0f)?.setStartDelay(2800L)?.setDuration(hintFadeMs)?.start()
        if (!useExternalNightDim) callbacks.onBrightnessChanged(10)
        callbacks.onNightDriveChanged(true)
    }

    fun exitNightDrive(animate: Boolean = true) {
        if (nightDriveOverlay.visibility != View.VISIBLE) return
        val mode = settingsProvider().motionMode
        val duration = when {
            !animate || mode == MotionMode.OFF -> 0L
            mode == MotionMode.FULL -> 400L
            else -> 160L
        }
        if (nightDriveClosing && duration > 0L) return
        val clocks = (nightDriveOverlay as? android.view.ViewGroup)?.getChildAt(0)
        val hint = nightDriveOverlay.findViewById<View>(R.id.nightHint)
        nightDriveOverlay.animate().cancel()
        clocks?.animate()?.cancel()
        hint?.animate()?.cancel()
        if (duration > 0L) {
            nightDriveClosing = true
            val curve = PathInterpolator(0.2f, 0f, 0f, 1f)
            clocks?.animate()?.alpha(0f)?.setDuration(duration / 2)?.setInterpolator(curve)?.start()
            nightDriveOverlay.animate().alpha(0f).setDuration(duration).setInterpolator(curve)
                .withEndAction { if (nightDriveClosing) finishNightDrive() }
                .start()
        } else {
            finishNightDrive()
        }
    }

    private fun finishNightDrive() {
        nightDriveClosing = false
        nightDriveOverlay.visibility = View.GONE
        nightDriveOverlay.alpha = 1f
        (nightDriveOverlay as? android.view.ViewGroup)?.getChildAt(0)?.alpha = 1f
        val restore = savedBrightnessBeforeNightDrive ?: lastSyncedBrightness
        savedBrightnessBeforeNightDrive = null
        if (!useExternalNightDim) callbacks.onBrightnessChanged(restore.coerceIn(10, 100))
        callbacks.onNightDriveChanged(false)
    }

    val isNightDriveActive: Boolean
        get() = nightDriveOverlay.visibility == View.VISIBLE

    fun updateNightDrive(clock: String, speed: Int?) {
        tvNightDriveClock.text = clock
        tvNightDriveSpeed.text = speed?.let { "$it км/ч" } ?: "— км/ч"
    }

    private fun bindSettingsTabs() {
        btnCloseSettingsV3.setOnClickListener { callbacks.onCloseOverlay() }
        tabs.forEachIndexed { idx, (tab, _) -> tab.setOnClickListener { selectSettingsTab(idx) } }
        selectSettingsTab(0)

        btnPreviewTheme.setOnClickListener {
            draftTheme = if (draftTheme == CockpitTheme.MODERN) CockpitTheme.CLASSIC else CockpitTheme.MODERN
            renderAppearanceButtons()
            callbacks.onApplyAppearance(draftTheme, draftAppearance, draftAccent, draftMotion)
        }
        btnPreviewAppearance.setOnClickListener {
            draftAppearance = when (draftAppearance) {
                CockpitAppearance.NIGHT -> CockpitAppearance.AUTO
                CockpitAppearance.AUTO -> CockpitAppearance.DAY
                CockpitAppearance.DAY -> CockpitAppearance.NIGHT
            }
            renderAppearanceButtons()
            callbacks.onApplyAppearance(draftTheme, draftAppearance, draftAccent, draftMotion)
        }
        btnAppearanceMotion.setOnClickListener {
            draftMotion = when (draftMotion) {
                MotionMode.FULL -> MotionMode.REDUCED
                MotionMode.REDUCED -> MotionMode.OFF
                MotionMode.OFF -> MotionMode.FULL
            }
            renderAppearanceButtons()
        }
        btnToggleAccent.setOnClickListener {
            val all = AccentTheme.values()
            draftAccent = all[(all.indexOf(draftAccent) + 1) % all.size]
            renderAppearanceButtons()
            callbacks.onApplyAppearance(draftTheme, draftAppearance, draftAccent, draftMotion)
        }
        btnApplyAppearance.setOnClickListener {
            onSettingsMutated(
                settingsProvider().copy(
                    cockpitTheme = draftTheme,
                    cockpitAppearance = draftAppearance,
                    accentTheme = draftAccent,
                    motionMode = draftMotion
                )
            )
            callbacks.onApplyAppearance(draftTheme, draftAppearance, draftAccent, draftMotion)
        }

        switchMusicArtworkBackground.setOnCheckedChangeListener { _, checked ->
            if (!updatingUi) onSettingsMutated(settingsProvider().copy(musicArtworkBackground = checked))
        }
        switchMusicArtworkBlur.setOnCheckedChangeListener { _, checked ->
            if (!updatingUi) onSettingsMutated(settingsProvider().copy(musicArtworkBlur = checked))
        }
        switchMusicArtworkCenter.setOnCheckedChangeListener { _, checked ->
            if (!updatingUi) onSettingsMutated(settingsProvider().copy(musicArtworkCenter = checked))
        }
        switchMusicBackgroundTexture.setOnCheckedChangeListener { _, checked ->
            if (!updatingUi) onSettingsMutated(settingsProvider().copy(musicBackgroundTexture = checked))
        }
        switchMusicAutostart.setOnCheckedChangeListener { _, checked ->
            if (!updatingUi) onSettingsMutated(settingsProvider().copy(musicAutostart = checked))
        }
        seekArtworkMotion.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val ms = (500 + progress).coerceIn(500, 5000)
                tvArtworkMotionVal.text = "$ms мс"
                if (fromUser && !updatingUi) onSettingsMutated(settingsProvider().copy(artworkTransitionMs = ms))
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        btnToggleStartup.setOnClickListener {
            val s = settingsProvider()
            val modes = StartupMode.values()
            val next = modes[(modes.indexOf(s.startupMode) + 1) % modes.size]
            onSettingsMutated(s.copy(startupMode = next))
            renderSettings(settingsProvider())
        }
        btnChooseHomeApp.setOnClickListener { callbacks.onChooseHomeApp() }
        btnOpenSceneEditorFromSettings.setOnClickListener { callbacks.onOpenSceneEditor() }
        switchPreferredWifiAuto.setOnCheckedChangeListener { _, checked ->
            if (!updatingUi) onSettingsMutated(settingsProvider().copy(preferredWifiAutoConnect = checked))
        }

        switchWindowSmartLogic.setOnCheckedChangeListener { _, checked ->
            if (!updatingUi) onSettingsMutated(settingsProvider().copy(windowSmartLogic = checked))
        }
        btnToggleSpeedSource.setOnClickListener {
            val s = settingsProvider()
            val sources = SpeedSource.values()
            val next = sources[(sources.indexOf(s.speedSource) + 1) % sources.size]
            onSettingsMutated(s.copy(speedSource = next))
            renderSettings(settingsProvider())
        }
        btnToggleAccRestore.setOnClickListener {
            val s = settingsProvider()
            onSettingsMutated(s.copy(autoRestoreAfterAcc = !s.autoRestoreAfterAcc))
            renderSettings(settingsProvider())
        }
        btnSyncCarTime.setOnClickListener { callbacks.onSyncCarTime() }
        btnToggleWheelArtwork.setOnClickListener {
            val s = settingsProvider()
            onSettingsMutated(s.copy(showSteeringArtwork = !s.showSteeringArtwork))
            renderSettings(settingsProvider())
        }
        btnSteeringThreshold.setOnClickListener {
            val s = settingsProvider()
            val next = SteeringThresholdSteps.next(s.steeringThresholdDeg)
            onSettingsMutated(s.copy(steeringThresholdDeg = next))
            renderSettings(settingsProvider())
        }
        btnBlinkerSpeed.setOnClickListener {
            val s = settingsProvider()
            val next = if (s.blinkerHalfPeriodMs <= 300) 333 else 250
            onSettingsMutated(s.copy(blinkerHalfPeriodMs = next))
            renderSettings(settingsProvider())
        }

        btnQuickAndroidSettings.setOnClickListener { callbacks.onOpenAndroidSettings() }
        btnCheckLocalApk.setOnClickListener { callbacks.onCheckLocalApk() }
        btnBackupSettings.setOnClickListener { callbacks.onBackupSettings() }
        btnRestoreSettings.setOnClickListener { callbacks.onRestoreSettings() }

        btnQuickCanLab.setOnClickListener { callbacks.onOpenDiagnostics() }
        btnToggleVdDpi.setOnClickListener {
            val s = settingsProvider()
            val next = if (s.vdDpi == 240) 300 else 240
            onSettingsMutated(s.copy(vdDpi = next))
            renderSettings(settingsProvider())
        }
        btnToggleWifiAdbAuto.setOnClickListener {
            val s = settingsProvider()
            onSettingsMutated(s.copy(wifiAdbAutoStart = !s.wifiAdbAutoStart))
            renderSettings(settingsProvider())
        }
        btnToggleDebugHttp.setOnClickListener {
            val next = !settingsProvider().debugHttpEnabled
            onSettingsMutated(settingsProvider().copy(debugHttpEnabled = next))
            callbacks.onToggleDebugHttp(next)
            renderSettings(settingsProvider())
        }
    }

    private fun bindDiagnostics() {
        btnCloseDiagnostics.visibility = View.GONE
        btnCloseDiagnostics.setOnClickListener { callbacks.onCloseOverlay() }
        btnToggleWifiAdb.setOnClickListener { callbacks.onToggleWifiAdb() }
        btnOpenWireGuard.setOnClickListener { callbacks.onOpenWireGuard() }
        btnSaveDiagLog.setOnClickListener { callbacks.onSaveDiagLog() }
        btnShareDiagLog.setOnClickListener { callbacks.onShareDiagLog() }
        btnToggleEvtCallbacks.setOnClickListener { callbacks.onToggleEvtCallbacks() }
        btnDemoArtworkMotion.visibility = if (isDebuggable) View.VISIBLE else View.GONE
        btnDemoArtworkMotion.setOnClickListener { callbacks.onDemoArtworkMotion() }
        btnOpenVdLab.setOnClickListener { callbacks.onOpenVdLab() }
        btnToggleDebugRecord.setOnClickListener { callbacks.onToggleDebugRecord() }
    }

    fun selectSettingsTab(index: Int) {
        tabs.forEachIndexed { idx, (tab, page) ->
            val selected = idx == index
            tab.isSelected = selected
            page.visibility = if (selected) View.VISIBLE else View.GONE
        }
    }

    fun updateMusicSettingsPreview(cover: Bitmap? = lastPreviewCover, title: String = lastPreviewTitle, subtitle: String = lastPreviewSub) {
        lastPreviewCover = cover
        lastPreviewTitle = title
        lastPreviewSub = subtitle
        val s = settingsProvider()
        val showBg = s.musicArtworkBackground && cover != null
        ivMusicPreviewBg?.visibility = if (showBg) View.VISIBLE else View.GONE
        if (showBg && cover != null) {
            val bg = if (s.blurMusicArtwork) {
                if (previewBlurredFor !== cover || previewBlurredBitmap == null) {
                    previewBlurredFor = cover
                    previewBlurredBitmap = blurAlbumBackdrop(cover)
                }
                previewBlurredBitmap
            } else cover
            ivMusicPreviewBg?.setImageBitmap(bg)
            ivMusicPreviewBg?.alpha = if (s.showCenteredMusicArtwork) 0.38f else 0.90f
        } else {
            ivMusicPreviewBg?.setImageDrawable(null)
        }
        ivMusicPreviewTexture?.visibility = if (s.musicBackgroundTexture) View.VISIBLE else View.GONE
        ivMusicPreviewTexture?.alpha = if (showBg) 0.32f else 0.92f
        ivMusicPreviewArt?.visibility = if (s.showCenteredMusicArtwork) View.VISIBLE else View.INVISIBLE
        if (s.showCenteredMusicArtwork) {
            if (cover != null) {
                ivMusicPreviewArt?.setImageBitmap(cover)
                ivMusicPreviewArt?.scaleType = ImageView.ScaleType.CENTER_CROP
            } else {
                ivMusicPreviewArt?.setImageResource(R.drawable.ic_music_note)
                ivMusicPreviewArt?.scaleType = ImageView.ScaleType.CENTER_INSIDE
            }
        }
        tvMusicPreviewTitle?.text = title.ifBlank { "Превью виджета" }
        tvMusicPreviewSub?.text = subtitle.ifBlank { "Текущие настройки фона и обложки" }
    }

    fun revertUnsavedAppearance() {
        val s = settingsProvider()
        val changed = draftTheme != s.cockpitTheme || draftAppearance != s.cockpitAppearance ||
            draftAccent != s.accentTheme || draftMotion != s.motionMode
        if (!changed) return
        draftTheme = s.cockpitTheme
        draftAppearance = s.cockpitAppearance
        draftAccent = s.accentTheme
        draftMotion = s.motionMode
        renderAppearanceButtons()
        callbacks.onApplyAppearance(draftTheme, draftAppearance, draftAccent, draftMotion)
    }

    fun updateHomeLauncherLabel(label: String?) {
        btnChooseHomeApp.text = if (label.isNullOrBlank()) {
            btnChooseHomeApp.context.getString(R.string.settings_home_app)
        } else {
            btnChooseHomeApp.context.getString(R.string.settings_home_app_current, label)
        }
    }

    fun renderSettings(s: DriveSettings) {
        updatingUi = true
        try {
            draftTheme = s.cockpitTheme
            draftAppearance = s.cockpitAppearance
            draftAccent = s.accentTheme
            draftMotion = s.motionMode
            renderAppearanceButtons()
            switchMusicArtworkBackground.isChecked = s.musicArtworkBackground
            switchMusicArtworkBlur.isChecked = s.blurMusicArtwork
            switchMusicArtworkCenter.isChecked = s.showCenteredMusicArtwork
            switchMusicBackgroundTexture.isChecked = s.musicBackgroundTexture
            switchMusicAutostart.isChecked = s.musicAutostart
            tvArtworkMotionVal.text = "${s.artworkTransitionMs} мс"
            seekArtworkMotion.progress = (s.artworkTransitionMs - 500).coerceIn(0, 4500)
            btnToggleStartup.text = startupLabel(s.startupMode)
            switchPreferredWifiAuto.isChecked = s.preferredWifiAutoConnect
            switchWindowSmartLogic.isChecked = s.windowSmartLogic
            btnToggleSpeedSource.text = speedSourceLabel(s.speedSource)
            btnToggleAccRestore.text = if (s.autoRestoreAfterAcc) "После ACC: восстановить" else "После ACC: не трогать"
            btnToggleWheelArtwork.text = if (s.showSteeringArtwork) "Поворот колёс: вкл (${s.steeringThresholdDeg}°)" else "Поворот колёс: выкл"
            btnSteeringThreshold.text = "Порог поворота руля: ${s.steeringThresholdDeg}°"
            btnBlinkerSpeed.text = "Поворотники: ${s.blinkerHalfPeriodMs} мс"
            btnToggleVdDpi.text = "VD DPI: ${s.vdDpi}"
            btnToggleWifiAdbAuto.text = "Авто Wi-Fi ADB: ${if (s.wifiAdbAutoStart) "вкл" else "выкл"}"
            btnToggleDebugHttp.text = "Debug HTTP: ${if (s.debugHttpEnabled) "ON" else "OFF"}"
            tvDebugHttpHint.text = "adb forward tcp:8765 tcp:8765"
            tvSettingsTopBarHeight.text = tvSettingsTopBarHeight.context.getString(R.string.top_command_bar_height_label, 112)
            updateMusicSettingsPreview()
        } finally {
            updatingUi = false
        }
    }

    private fun renderAppearanceButtons() {
        btnPreviewTheme.text = "Тема · ${if (draftTheme == CockpitTheme.MODERN) "Modern" else "Classic"}"
        btnPreviewAppearance.text = "Режим · ${
            when (draftAppearance) {
                CockpitAppearance.NIGHT -> "Ночь"
                CockpitAppearance.AUTO -> "Авто"
                CockpitAppearance.DAY -> "День"
            }
        }"
        btnAppearanceMotion.text = "Анимации · ${
            when (draftMotion) {
                MotionMode.FULL -> "Полные"
                MotionMode.REDUCED -> "Сокращ."
                MotionMode.OFF -> "Выкл"
            }
        }"
        btnToggleAccent.text = "Акцент · ${accentLabel(draftAccent)}"
        appearancePreviewContainer.visibility = View.VISIBLE
        previewEngine?.apply(draftTheme, draftAppearance, draftAccent)
        tvThemePreviewTitle?.text = if (draftTheme == CockpitTheme.MODERN) "Modern Living Cockpit v4" else "Classic / Material Flat"
        tvThemePreviewDetail?.text = accentLabel(draftAccent)
    }

    private fun startupLabel(mode: StartupMode): String = when (mode) {
        StartupMode.DASHBOARD -> "Старт: дашборд"
        StartupMode.DRIVING_7030 -> "Старт: Город 70/30"
    }

    private fun speedSourceLabel(source: SpeedSource): String = when (source) {
        SpeedSource.AUTO_CAN_GPS -> "Скорость: CAN + GPS"
        SpeedSource.GPS_ONLY -> "Скорость: только GPS"
        SpeedSource.HIDDEN -> "Скорость: скрыта"
    }

    private fun accentLabel(accent: AccentTheme): String = when (accent) {
        AccentTheme.NTG_AMBER -> "Шампань"
        AccentTheme.AMG_ICE -> "Лёд AMG"
        AccentTheme.POLAR_WHITE -> "Белый"
    }

    fun renderDiagnostics(info: String, events: String, recording: Boolean, wifiAdbPort: Int? = null) {
        tvDiagnosticsInfo.text = info
        renderDiagnosticEvents(events)
        btnToggleDebugRecord.text = "REC: ${if (recording) "ON" else "OFF"}"
        btnToggleWifiAdb.text = if (wifiAdbPort != null) "Wi-Fi ADB: $wifiAdbPort" else "Wi-Fi ADB: нет подтверждения"
    }

    fun renderDiagnosticEvents(events: String) {
        tvDiagnosticEvents.text = events.ifBlank { "Событий пока нет" }
    }

    fun setWifiAdbBusy(busy: Boolean) {
        btnToggleWifiAdb.isEnabled = !busy
    }

    fun setUpdateApkBusy(busy: Boolean) {
        btnCheckLocalApk.isEnabled = !busy
    }
}

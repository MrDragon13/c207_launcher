package com.c207.drive.ui.shell

import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.c207.drive.R
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme

/**
 * Owns:
 * - `overlay_quick_controls.xml` (brightness, normal/night-drive/off, Wi-Fi, Interface, System)
 * - `overlay_night_drive.xml` (clock + speed blackout overlay with brightness restore!)
 * - `overlay_settings_v3.xml` (all 6 interactive tabs: Оформление, Музыка, Запуск, Автомобиль, Система, Сервис)
 * - `overlay_diagnostics.xml` (all 8 action buttons + status + live EventCenter log)
 */
class QuickControlsAndSettingsController(
    root: View,
    private val settingsProvider: () -> DriveSettings,
    private val onSettingsMutated: (DriveSettings) -> Unit,
    private val callbacks: Callbacks,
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

    // Appearance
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

    private var savedBrightnessBeforeNightDrive: Int? = null
    private var draftTheme: CockpitTheme = CockpitTheme.MODERN
    private var draftAppearance: CockpitAppearance = CockpitAppearance.NIGHT
    private var draftAccent: AccentTheme = AccentTheme.NTG_AMBER
    private var draftMotion: MotionMode = MotionMode.FULL

    init {
        bindQuickControls()
        bindNightDrive()
        bindSettingsTabs()
        bindDiagnostics()
    }

    private fun bindQuickControls() {
        val amber = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#E0BD87"))
        val trackBg = android.content.res.ColorStateList.valueOf(android.graphics.Color.parseColor("#44FFFFFF"))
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
                tvQuickBrightnessVal.text = "$progress%"
                if (fromUser) callbacks.onBrightnessChanged(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    private fun bindNightDrive() {
        nightDriveOverlay.setOnClickListener { exitNightDrive() }
    }

    fun enterNightDrive() {
        if (savedBrightnessBeforeNightDrive == null) {
            savedBrightnessBeforeNightDrive = seekQuickBrightness.progress.coerceIn(10, 100)
        }
        nightDriveOverlay.visibility = View.VISIBLE
        nightDriveOverlay.bringToFront()
        callbacks.onBrightnessChanged(10)
        callbacks.onNightDriveChanged(true)
    }

    fun exitNightDrive() {
        if (nightDriveOverlay.visibility == View.VISIBLE) {
            nightDriveOverlay.visibility = View.GONE
            savedBrightnessBeforeNightDrive?.let { callbacks.onBrightnessChanged(it) }
            savedBrightnessBeforeNightDrive = null
            callbacks.onNightDriveChanged(false)
        }
    }

    val isNightDriveActive: Boolean
        get() = nightDriveOverlay.visibility == View.VISIBLE

    fun updateNightDrive(clock: String, speed: Int?) {
        tvNightDriveClock.text = clock
        tvNightDriveSpeed.text = speed?.let { "$it км/ч" } ?: "— км/ч"
    }

    private fun bindSettingsTabs() {
        btnCloseSettingsV3.setOnClickListener { callbacks.onCloseOverlay() }
        tabs.forEachIndexed { idx, (tab, _) ->
            tab.setOnClickListener { selectSettingsTab(idx) }
        }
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
            onSettingsMutated(settingsProvider().copy(musicArtworkBackground = checked))
        }
        switchMusicArtworkBlur.setOnCheckedChangeListener { _, checked ->
            onSettingsMutated(settingsProvider().copy(musicArtworkBlur = checked))
        }
        switchMusicArtworkCenter.setOnCheckedChangeListener { _, checked ->
            onSettingsMutated(settingsProvider().copy(musicArtworkCenter = checked))
        }
        switchMusicBackgroundTexture.setOnCheckedChangeListener { _, checked ->
            onSettingsMutated(settingsProvider().copy(musicBackgroundTexture = checked))
        }
        switchMusicAutostart.setOnCheckedChangeListener { _, checked ->
            onSettingsMutated(settingsProvider().copy(musicAutostart = checked))
        }
        seekArtworkMotion.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val ms = (500 + progress).coerceIn(500, 5000)
                tvArtworkMotionVal.text = "$ms мс"
                if (fromUser) onSettingsMutated(settingsProvider().copy(artworkTransitionMs = ms))
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        btnToggleStartup.setOnClickListener {
            val s = settingsProvider()
            val modes = com.c207.drive.settings.StartupMode.values()
            val next = modes[(modes.indexOf(s.startupMode) + 1) % modes.size]
            onSettingsMutated(s.copy(startupMode = next))
            renderSettings(settingsProvider())
        }
        btnChooseHomeApp.setOnClickListener { callbacks.onChooseHomeApp() }
        btnOpenSceneEditorFromSettings.setOnClickListener { callbacks.onOpenSceneEditor() }
        switchPreferredWifiAuto.setOnCheckedChangeListener { _, checked ->
            onSettingsMutated(settingsProvider().copy(preferredWifiAutoConnect = checked))
        }

        switchWindowSmartLogic.setOnCheckedChangeListener { _, checked ->
            onSettingsMutated(settingsProvider().copy(windowSmartLogic = checked))
        }
        btnToggleSpeedSource.setOnClickListener {
            val s = settingsProvider()
            val sources = com.c207.drive.settings.SpeedSource.values()
            val next = sources[(sources.indexOf(s.speedSource) + 1) % sources.size]
            onSettingsMutated(s.copy(speedSource = next))
            renderSettings(settingsProvider())
        }
        btnToggleAccRestore.setOnClickListener { callbacks.onOpenSceneEditor() }
        btnSyncCarTime.setOnClickListener { callbacks.onSyncCarTime() }
        btnToggleWheelArtwork.setOnClickListener {
            val s = settingsProvider()
            onSettingsMutated(s.copy(showSteeringArtwork = !s.showSteeringArtwork))
            renderSettings(settingsProvider())
        }
        btnSteeringThreshold.setOnClickListener {
            val s = settingsProvider()
            val next = com.c207.drive.settings.SteeringThresholdSteps.next(s.steeringThresholdDeg)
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
            val next = when (s.vdDpi) { 240 -> 280; 280 -> 300; 300 -> 320; else -> 240 }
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
        btnCloseDiagnostics.setOnClickListener { callbacks.onCloseOverlay() }
        btnToggleWifiAdb.setOnClickListener { callbacks.onToggleWifiAdb() }
        btnOpenWireGuard.setOnClickListener { callbacks.onOpenWireGuard() }
        btnSaveDiagLog.setOnClickListener { callbacks.onSaveDiagLog() }
        btnShareDiagLog.setOnClickListener { callbacks.onShareDiagLog() }
        btnToggleEvtCallbacks.setOnClickListener { callbacks.onToggleEvtCallbacks() }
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

    fun renderSettings(s: DriveSettings) {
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
        btnToggleStartup.text = "Старт: ${s.startupMode.name}"
        switchPreferredWifiAuto.isChecked = s.preferredWifiAutoConnect
        switchWindowSmartLogic.isChecked = s.windowSmartLogic
        btnToggleSpeedSource.text = "Скорость: ${s.speedSource.name}"
        btnToggleWheelArtwork.text = if (s.showSteeringArtwork) "Поворот колёс: вкл (${s.steeringThresholdDeg}°)" else "Поворот колёс: выкл"
        btnSteeringThreshold.text = "Порог поворота руля: ${s.steeringThresholdDeg}°"
        btnBlinkerSpeed.text = "Поворотники: ${s.blinkerHalfPeriodMs} мс"
        btnToggleVdDpi.text = "VD DPI: ${s.vdDpi}"
        btnToggleWifiAdbAuto.text = "Авто Wi-Fi ADB: ${if (s.wifiAdbAutoStart) "вкл" else "выкл"}"
        btnToggleDebugHttp.text = "Debug HTTP: ${if (s.debugHttpEnabled) "ON" else "OFF"}"
        tvDebugHttpHint.text = "adb forward tcp:8765 tcp:8765"
        tvSettingsTopBarHeight.text = tvSettingsTopBarHeight.context.getString(R.string.top_command_bar_height_label, 112)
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
        settingsV3Panel.findViewById<View?>(R.id.appearancePreview)?.visibility = View.VISIBLE
        settingsV3Panel.findViewById<TextView?>(R.id.tvThemePreviewTitle)?.text =
            if (draftTheme == CockpitTheme.MODERN) "Modern Living Cockpit v4" else "Classic / Material Flat"
        settingsV3Panel.findViewById<TextView?>(R.id.tvThemePreviewDetail)?.text = accentLabel(draftAccent)
    }

    private fun accentLabel(accent: AccentTheme): String = when (accent) {
        AccentTheme.NTG_AMBER -> "Шампань"
        else -> accent.name.replace('_', ' ')
    }

    fun renderDiagnostics(info: String, events: String, recording: Boolean, wifiAdbPort: Int? = 5555) {
        tvDiagnosticsInfo.text = info
        tvDiagnosticEvents.text = events.ifBlank { "Событий пока нет" }
        btnToggleDebugRecord.text = "REC: ${if (recording) "ON" else "OFF"}"
        btnToggleWifiAdb.text = if (wifiAdbPort != null) "Wi-Fi ADB: $wifiAdbPort" else "Wi-Fi ADB: OFF"
    }
}

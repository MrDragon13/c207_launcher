package com.c207.drive.ui.controllers

import android.content.Intent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.c207.drive.R
import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SpeedSource
import com.c207.drive.settings.StartupMode
import com.c207.drive.settings.SteeringThresholdSteps
import com.c207.drive.shell.v3.CockpitCommand
import com.c207.drive.shell.v3.ShellStateV3
import com.c207.drive.shell.v3.SceneLayoutDrawable
import com.c207.drive.core.geometry.ResolvedZoneRect
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.core.model.ZoneSpec

internal data class SettingsViews(
    val settingsV3Panel: View,
    val scenePickerPanel: View,
    val zoneActionsPanel: View,
    val appTargetPickerPanel: View,
    val workspaceStudioPanel: View,
    val catalogFloatingControls: View,
    val btnPanelFloatingClose: ImageButton,
    val btnRestartZoneApp: Button,
    val tvStudioValidation: TextView,
    val seekZoneRatio: SeekBar,
    val previewZone1: View,
    val previewZone2: View,
    val previewZone3: View,
    val tvPreviewZone1Title: TextView,
    val tvPreviewZone2Title: TextView,
    val tvPreviewZone3Title: TextView,
    val tvPreviewZone1Dims: TextView,
    val tvPreviewZone2Dims: TextView,
    val tvPreviewZone3Dims: TextView,
    val tvTargetPickerPackage: TextView,
)

internal interface SettingsHost {
    fun settings(): DriveSettings
    fun mutateSettings(transform: (DriveSettings) -> DriveSettings)
    fun saveSettings()
    fun dispatch(command: CockpitCommand)
    fun onBackPressed()
    fun openNestedPanel(opener: View, command: CockpitCommand)
    fun startPreferredWifi()
    fun stopPreferredWifi()
    fun state(): ShellStateV3
    fun scenePickerButtons(): Map<String, Button>
    fun sceneZoneButtons(): Map<String, Int>
    fun restartZoneApp(zoneId: String): Boolean
    fun toast(msg: String)
    fun openZxwSettings()
    fun updateSpeedSource(source: SpeedSource)
    fun updateWindowSmartLogic(enabled: Boolean)
    fun setVdDpi(dpi: Int)
    fun applyThemeAndLabels()
    fun showNightDrive()
    fun syncCarTime(button: Button)
    fun backupSettings()
    fun restoreSettings()
    fun pickLocalApk()
    fun onOpenHomeApp()
    fun onAppearanceBound(panel: View)
    fun studioPresets(): Map<String, Int>
    fun onStudioPreset(sceneId: String)
    fun adjustStudioRatio(delta: Int)
    fun setStudioRatioFromSeek(percent: Int)
    fun showStudioAppChoices(anchor: View, zoneId: String)
    fun resetStudioDraft()
    fun applyStudioDraft()
    fun openCatalogAppFullscreen(pkg: String)
    fun color(res: Int): Int
    fun string(res: Int, vararg args: Any): String
    fun presentedProfile(configured: WorkspaceProfile, maximizedZoneId: String?): WorkspaceProfile
    fun zoneRects(profile: WorkspaceProfile): List<ResolvedZoneRect>
    fun studioAppName(pkg: String): String
    fun activePackageForZone(zoneId: String): String?
    fun appPlacementTargets(pkg: String, state: ShellStateV3): List<String>
    fun curatedAppLabel(pkg: String): String?
    fun catalogZoneLabel(zoneId: String): Int
}

internal class SettingsController() : LifecycleBound {
    private var views: SettingsViews? = null
    private var host: SettingsHost? = null

    fun bind(views: SettingsViews, host: SettingsHost) {
        this.views = views
        this.host = host
    }

    fun setupListeners() {
        val v = views ?: return
        val h = host ?: return
        setupScenePickerListeners(v, h)
        setupSettingsV3Listeners(v, h)
        setupAppearanceControls(v, h)
        setupWorkspaceStudioListeners(v, h)
        setupAppTargetPickerListeners(v, h)
    }

    fun renderScenePicker(appliedSceneId: String, settings: DriveSettings) {
        val h = host ?: return
        for ((sceneId, button) in h.scenePickerButtons()) {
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
            val diagram = SceneLayoutDrawable(profile.zones.map { it.fractionPercent }, h.color(color))
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(diagram, null, null, null)
        }
    }

    fun renderSceneRecoveryActions(state: ShellStateV3) {
        val v = views ?: return
        val retry = state.sceneRetry
        v.scenePickerPanel.findViewById<View>(R.id.sceneRecoveryActions).visibility =
            if (retry == null) View.GONE else View.VISIBLE
        v.scenePickerPanel.findViewById<View>(R.id.btnSceneRetry).visibility =
            if (retry != CockpitCommand.SwitchScene(state.appliedSceneId)) View.VISIBLE else View.GONE
    }

    fun renderSceneZoneLinks() {
        val v = views ?: return
        val h = host ?: return
        for ((_, buttonId) in h.sceneZoneButtons()) {
            v.scenePickerPanel.findViewById<View>(buttonId).visibility = View.GONE
        }
    }

    fun renderZoneActions(state: ShellStateV3, settings: DriveSettings) {
        val v = views ?: return
        val h = host ?: return
        val configured = settings.profile(state.appliedSceneId)
        val profile = h.presentedProfile(configured, state.maximizedZoneId)
        val zone: ZoneSpec = profile.zones.firstOrNull { it.id == state.zoneActionsTargetId } ?: return
        val rect = h.zoneRects(profile).first { it.zoneId == zone.id }
        val description = when (val content = zone.content) {
            is ContentSpec.AndroidApp -> h.studioAppName(content.packageName)
            is ContentSpec.MiniMedia -> h.string(R.string.scene_mini_media)
            else -> h.string(R.string.scene_vehicle_widget)
        }
        val zoneLabel = v.scenePickerPanel.findViewById<Button>(h.sceneZoneButtons().getValue(zone.id)).text
        v.zoneActionsPanel.findViewById<TextView>(R.id.tvZoneActionTitle).text =
            h.string(R.string.zone_action_title, zoneLabel)
        val size = h.string(R.string.scene_preview_dimensions, zone.fractionPercent, rect.widthPx, rect.heightPx)
        v.zoneActionsPanel.findViewById<TextView>(R.id.tvZoneActionDetails).text =
            h.string(R.string.zone_action_details, description, size)
        v.zoneActionsPanel.findViewById<Button>(R.id.btnZonePresentation).apply {
            visibility = if (configured.zones.size > 1) View.VISIBLE else View.GONE
            setText(if (state.maximizedZoneId == zone.id) R.string.zone_action_restore else R.string.zone_action_maximize)
        }
        v.zoneActionsPanel.findViewById<Button>(R.id.btnZoneChooseApp).apply {
            visibility = if (zone.id != "media" || configured.supportsMediaApp) View.VISIBLE else View.GONE
            setText(if (zone.id == "vehicle") R.string.scene_vehicle_widget else R.string.zone_action_choose_app)
        }
        v.btnRestartZoneApp.visibility = if (h.activePackageForZone(zone.id) != null) View.VISIBLE else View.GONE
        val swapTargets: List<ZoneSpec> = profile.zones.filter { it.id != zone.id }
        for ((index, id) in listOf(R.id.btnZoneSwapFirst, R.id.btnZoneSwapSecond).withIndex()) {
            val button = v.zoneActionsPanel.findViewById<Button>(id)
            val other = swapTargets.getOrNull(index)
            button.visibility = if (other == null) View.GONE else View.VISIBLE
            if (other == null) continue
            val label = v.scenePickerPanel.findViewById<Button>(h.sceneZoneButtons().getValue(other.id)).text
            button.text = h.string(R.string.zone_action_swap, label)
            button.setOnClickListener {
                h.dispatch(CockpitCommand.SwapZones(zone.id, other.id))
            }
        }
    }

    fun renderAppTargetPicker(state: ShellStateV3) {
        val v = views ?: return
        val h = host ?: return
        val pkg = state.pendingTargetPackage ?: return
        val targets = h.appPlacementTargets(pkg, state)
        v.tvTargetPickerPackage.text = h.curatedAppLabel(pkg) ?: pkg
        val left = v.appTargetPickerPanel.findViewById<Button>(R.id.btnTargetLeftZone)
        val right = v.appTargetPickerPanel.findViewById<Button>(R.id.btnTargetRightZone)
        left.visibility = if ("nav" in targets) View.VISIBLE else View.GONE
        left.setText(h.catalogZoneLabel("nav"))
        right.visibility = if ("media" in targets) View.VISIBLE else View.GONE
        right.setText(h.catalogZoneLabel("media"))
    }

    private fun setupScenePickerListeners(v: SettingsViews, h: SettingsHost) {
        v.scenePickerPanel.findViewById<ImageButton>(R.id.btnCloseScenePicker).setOnClickListener {
            h.dispatch(CockpitCommand.ClosePanels)
        }
        v.btnPanelFloatingClose.setOnClickListener {
            h.dispatch(CockpitCommand.ClosePanels)
        }
        for ((sceneId, button) in h.scenePickerButtons()) {
            button.setBackgroundResource(R.drawable.bg_capsule_action)
            button.compoundDrawablePadding = 16
            button.setOnClickListener { h.dispatch(CockpitCommand.SwitchScene(sceneId)) }
        }
        v.scenePickerPanel.findViewById<Button>(R.id.btnSceneRetry).setOnClickListener {
            h.state().sceneRetry?.let(h::dispatch)
        }
        v.scenePickerPanel.findViewById<Button>(R.id.btnSceneRestore).setOnClickListener {
            h.dispatch(CockpitCommand.SwitchScene(h.state().appliedSceneId))
        }
        for ((zoneId, buttonId) in h.sceneZoneButtons()) {
            v.scenePickerPanel.findViewById<Button>(buttonId).setOnClickListener {
                h.openNestedPanel(it, CockpitCommand.OpenZoneActions(zoneId))
            }
        }
        v.zoneActionsPanel.findViewById<View>(R.id.btnCloseZoneActions).setOnClickListener { h.onBackPressed() }
        v.zoneActionsPanel.findViewById<View>(R.id.btnZonePresentation).setOnClickListener {
            val state = h.state()
            val zone = state.zoneActionsTargetId ?: return@setOnClickListener
            val command = if (state.maximizedZoneId == zone) CockpitCommand.RestoreZone(zone)
                else CockpitCommand.MaximizeZone(zone)
            h.dispatch(command)
        }
        v.zoneActionsPanel.findViewById<View>(R.id.btnZoneChooseApp).setOnClickListener {
            val command = if (h.state().zoneActionsTargetId == "vehicle") {
                CockpitCommand.OpenVehicleCenter
            } else {
                CockpitCommand.ChooseZoneApp
            }
            h.openNestedPanel(it, command)
        }
        v.btnRestartZoneApp.setOnClickListener {
            val zone = h.state().zoneActionsTargetId ?: return@setOnClickListener
            val ok = h.restartZoneApp(zone)
            h.toast(if (ok) "Перезапуск зоны $zone..." else "Нечего перезапускать")
            h.dispatch(CockpitCommand.ClosePanels)
        }
        v.scenePickerPanel.findViewById<Button>(R.id.btnOpenSceneEditorFromPicker).setOnClickListener {
            h.openNestedPanel(it, CockpitCommand.OpenSceneEditor)
        }
    }

    private fun setupSettingsV3Listeners(v: SettingsViews, h: SettingsHost) {
        val panel = v.settingsV3Panel
        val autoWifi = panel.findViewById<Switch>(R.id.switchPreferredWifiAuto)
        autoWifi.isChecked = h.settings().preferredWifiAutoConnect
        autoWifi.setOnCheckedChangeListener { _, enabled ->
            h.mutateSettings { it.copy(preferredWifiAutoConnect = enabled) }
            h.saveSettings()
            if (enabled) h.startPreferredWifi() else h.stopPreferredWifi()
        }
        val windowSmart = panel.findViewById<Switch>(R.id.switchWindowSmartLogic)
        windowSmart.isChecked = h.settings().windowSmartLogic
        windowSmart.setOnCheckedChangeListener { _, enabled ->
            h.mutateSettings { it.copy(windowSmartLogic = enabled) }
            h.saveSettings()
            h.updateWindowSmartLogic(enabled)
        }
        panel.findViewById<ImageButton>(R.id.btnCloseSettingsV3).setOnClickListener {
            h.dispatch(CockpitCommand.ClosePanels)
        }
        panel.findViewById<Button>(R.id.btnToggleStartup).setOnClickListener {
            val next = if (h.settings().startupMode == StartupMode.DASHBOARD) StartupMode.DRIVING_7030 else StartupMode.DASHBOARD
            h.mutateSettings { it.copy(startupMode = next) }
            h.saveSettings()
            h.applyThemeAndLabels()
        }
        panel.findViewById<Button>(R.id.btnToggleSpeedSource).setOnClickListener {
            val values = SpeedSource.values()
            val next = values[(values.indexOf(h.settings().speedSource) + 1) % values.size]
            h.mutateSettings { it.copy(speedSource = next) }
            h.saveSettings()
            h.updateSpeedSource(next)
            h.applyThemeAndLabels()
        }
        panel.findViewById<Button>(R.id.btnToggleWheelArtwork).setOnClickListener {
            h.mutateSettings { it.copy(showSteeringArtwork = !it.showSteeringArtwork) }
            h.saveSettings()
            h.applyThemeAndLabels()
        }
        panel.findViewById<Button>(R.id.btnSteeringThreshold).setOnClickListener {
            val next = SteeringThresholdSteps.next(h.settings().steeringThresholdDeg)
            h.mutateSettings { it.copy(steeringThresholdDeg = next) }
            h.saveSettings()
            h.applyThemeAndLabels()
        }
        panel.findViewById<Button>(R.id.btnBlinkerSpeed).setOnClickListener {
            val steps = listOf(500, 333, 250, 200, 700)
            val cur = steps.indexOf(h.settings().blinkerHalfPeriodMs)
            val next = steps[(cur + 1) % steps.size]
            h.mutateSettings { it.copy(blinkerHalfPeriodMs = next) }
            h.saveSettings()
            h.applyThemeAndLabels()
        }
        panel.findViewById<Button>(R.id.btnChooseHomeApp).setOnClickListener { h.onOpenHomeApp() }
        panel.findViewById<Button>(R.id.btnQuickAndroidSettings).setOnClickListener { h.openZxwSettings() }
        panel.findViewById<Button>(R.id.btnOpenSceneEditorFromSettings).setOnClickListener {
            h.openNestedPanel(it, CockpitCommand.OpenSceneEditor)
        }
        panel.findViewById<Button>(R.id.btnQuickCanLab).setOnClickListener {
            h.openNestedPanel(it, CockpitCommand.OpenDiagnostics)
        }
        panel.findViewById<Button>(R.id.btnToggleVdDpi).setOnClickListener {
            val nextDpi = if (h.settings().vdDpi == 240) 300 else 240
            h.mutateSettings { it.copy(vdDpi = nextDpi) }
            h.saveSettings()
            h.setVdDpi(nextDpi)
            h.applyThemeAndLabels()
        }
        panel.findViewById<Button>(R.id.btnToggleWifiAdbAuto).setOnClickListener {
            val next = !h.settings().wifiAdbAutoStart
            h.mutateSettings { it.copy(wifiAdbAutoStart = next) }
            h.saveSettings()
            h.applyThemeAndLabels()
        }
        panel.findViewById<Button>(R.id.btnSyncCarTime).setOnClickListener { button -> h.syncCarTime(button as Button) }
        panel.findViewById<Button>(R.id.btnToggleAccRestore).setOnClickListener {
            h.mutateSettings { it.copy(autoRestoreAfterAcc = !it.autoRestoreAfterAcc) }
            h.saveSettings()
            h.applyThemeAndLabels()
        }
        panel.findViewById<Button>(R.id.btnBackupSettings).setOnClickListener { h.backupSettings() }
        panel.findViewById<Button>(R.id.btnRestoreSettings).setOnClickListener { h.restoreSettings() }
        panel.findViewById<Button>(R.id.btnCheckLocalApk).setOnClickListener { h.pickLocalApk() }
        panel.findViewById<ImageButton>(R.id.btnCloseDiagnostics).setOnClickListener { h.onBackPressed() }
    }

    private fun setupAppearanceControls(v: SettingsViews, h: SettingsHost) {
        h.onAppearanceBound(v.settingsV3Panel)
    }

    private fun setupWorkspaceStudioListeners(v: SettingsViews, h: SettingsHost) {
        v.workspaceStudioPanel.findViewById<ImageButton>(R.id.btnCloseWorkspaceStudio).setOnClickListener { h.onBackPressed() }
        v.workspaceStudioPanel.findViewById<Button>(R.id.btnStudioCancel).setOnClickListener { h.onBackPressed() }
        for ((sceneId, buttonId) in h.studioPresets()) {
            v.workspaceStudioPanel.findViewById<Button>(buttonId).setOnClickListener { h.onStudioPreset(sceneId) }
        }
        v.workspaceStudioPanel.findViewById<Button>(R.id.btnRatioMinus).setOnClickListener { h.adjustStudioRatio(-5) }
        v.workspaceStudioPanel.findViewById<Button>(R.id.btnRatioPlus).setOnClickListener { h.adjustStudioRatio(+5) }
        v.seekZoneRatio.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) { if (fromUser) h.setStudioRatioFromSeek(50 + progress) }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })
        v.workspaceStudioPanel.findViewById<Button>(R.id.btnStudioNavApp).setOnClickListener { h.showStudioAppChoices(it, "nav") }
        v.workspaceStudioPanel.findViewById<Button>(R.id.btnStudioMediaApp).setOnClickListener { h.showStudioAppChoices(it, "media") }
        v.workspaceStudioPanel.findViewById<Button>(R.id.btnStudioReset).setOnClickListener { h.resetStudioDraft() }
        v.workspaceStudioPanel.findViewById<Button>(R.id.btnStudioApply).setOnClickListener { h.applyStudioDraft() }
    }

    private fun setupAppTargetPickerListeners(v: SettingsViews, h: SettingsHost) {
        v.appTargetPickerPanel.findViewById<ImageButton>(R.id.btnCloseAppTarget).setOnClickListener { h.onBackPressed() }
        v.appTargetPickerPanel.findViewById<Button>(R.id.btnTargetLeftZone).setOnClickListener {
            val pkg = h.state().pendingTargetPackage ?: return@setOnClickListener
            h.dispatch(CockpitCommand.OpenApp(pkg, com.c207.drive.shell.v3.Destination.Zone("nav")))
        }
        v.appTargetPickerPanel.findViewById<Button>(R.id.btnTargetRightZone).setOnClickListener {
            val pkg = h.state().pendingTargetPackage ?: return@setOnClickListener
            h.dispatch(CockpitCommand.OpenApp(pkg, com.c207.drive.shell.v3.Destination.Zone("media")))
        }
        v.appTargetPickerPanel.findViewById<Button>(R.id.btnTargetFullscreen).setOnClickListener {
            val pkg = h.state().pendingTargetPackage ?: return@setOnClickListener
            h.openCatalogAppFullscreen(pkg)
        }
    }
}












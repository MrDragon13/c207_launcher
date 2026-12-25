package com.c207.drive.ui.shell

import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import com.c207.drive.R
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.WorkspaceProfile

/**
 * Owns:
 * - `overlay_scene_picker.xml` (5 scene presets + Workspace Studio + recovery retry/restore)
 * - `overlay_workspace_studio.xml` (6 presets, `-5%`/SeekBar/`+5%`, live px/% preview, apply/reset/cancel)
 * - `overlay_zone_actions.xml` (maximize/restore, choose app, restart, swap zones)
 */
class SceneMenuController(
    root: View,
    private val layoutProvider: () -> DisplayLayoutSnapshot,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onSelectScene(profileId: String)
        fun onOpenWorkspaceStudio()
        fun onCloseSceneMenu()
        fun onRetryScene()
        fun onRestoreScene()
        fun onApplyCustomSplit(profileId: String, leftPercent: Int)
        fun onChooseNavApp()
        fun onChooseMediaApp()
        fun onZoneMaximizeToggle(zoneId: String)
        fun onZoneChooseApp(zoneId: String)
        fun onZoneRestartApp(zoneId: String)
        fun onZoneSwap(zoneId: String, otherZoneId: String)
        fun onOpenZoneActions(zoneId: String)
    }

    val scenePickerPanel: View = root.findViewById(R.id.scenePickerPanel)
    private val btnSceneMedia: View = root.findViewById(R.id.btnSceneMedia)
    private val btnSceneFocus: View = root.findViewById(R.id.btnSceneFocus)
    private val btnSceneCity: View = root.findViewById(R.id.btnSceneCity)
    private val btnScene5050: View = root.findViewById(R.id.btnScene5050)
    private val btnSceneInfo: View = root.findViewById(R.id.btnSceneInfo)
    private val btnOpenSceneEditorFromPicker: View = root.findViewById(R.id.btnOpenSceneEditorFromPicker)
    private val btnCloseScenePicker: View = root.findViewById(R.id.btnCloseScenePicker)
    private val sceneRecoveryActions: View = root.findViewById(R.id.sceneRecoveryActions)
    private val btnSceneRetry: View = root.findViewById(R.id.btnSceneRetry)
    private val btnSceneRestore: View = root.findViewById(R.id.btnSceneRestore)
    private val btnSceneNavActions: View = root.findViewById(R.id.btnSceneNavActions)
    private val btnSceneMediaActions: View = root.findViewById(R.id.btnSceneMediaActions)
    private val btnSceneVehicleActions: View = root.findViewById(R.id.btnSceneVehicleActions)

    val workspaceStudioPanel: View = root.findViewById(R.id.workspaceStudioPanel)
    private val tvStudioTitle: TextView = root.findViewById(R.id.tvStudioTitle)
    private val btnCloseWorkspaceStudio: View = root.findViewById(R.id.btnCloseWorkspaceStudio)
    private val btnPreset7030: View = root.findViewById(R.id.btnPreset7030)
    private val btnPresetBalance: View = root.findViewById(R.id.btnPresetBalance)
    private val btnPreset502525: View = root.findViewById(R.id.btnPreset502525)
    private val btnPresetFocus: View = root.findViewById(R.id.btnPresetFocus)
    private val btnPresetMedia: View = root.findViewById(R.id.btnPresetMedia)
    private val btnPresetCustom: View = root.findViewById(R.id.btnPresetCustom)
    private val previewZone1: View = root.findViewById(R.id.previewZone1)
    private val previewZone2: View = root.findViewById(R.id.previewZone2)
    private val previewZone3: View = root.findViewById(R.id.previewZone3)
    private val tvPreviewZone1Title: TextView = root.findViewById(R.id.tvPreviewZone1Title)
    private val tvPreviewZone1Dims: TextView = root.findViewById(R.id.tvPreviewZone1Dims)
    private val tvPreviewZone2Title: TextView = root.findViewById(R.id.tvPreviewZone2Title)
    private val tvPreviewZone2Dims: TextView = root.findViewById(R.id.tvPreviewZone2Dims)
    private val tvPreviewZone3Title: TextView = root.findViewById(R.id.tvPreviewZone3Title)
    private val tvPreviewZone3Dims: TextView = root.findViewById(R.id.tvPreviewZone3Dims)
    private val btnRatioMinus: View = root.findViewById(R.id.btnRatioMinus)
    private val seekZoneRatio: SeekBar = root.findViewById(R.id.seekZoneRatio)
    private val btnRatioPlus: View = root.findViewById(R.id.btnRatioPlus)
    private val btnStudioNavApp: Button = root.findViewById(R.id.btnStudioNavApp)
    private val btnStudioMediaApp: Button = root.findViewById(R.id.btnStudioMediaApp)
    private val tvStudioValidation: TextView = root.findViewById(R.id.tvStudioValidation)
    private val btnStudioCancel: View = root.findViewById(R.id.btnStudioCancel)
    private val btnStudioReset: View = root.findViewById(R.id.btnStudioReset)
    private val btnStudioApply: View = root.findViewById(R.id.btnStudioApply)

    val zoneActionsPanel: View = root.findViewById(R.id.zoneActionsPanel)
    private val tvZoneActionTitle: TextView = root.findViewById(R.id.tvZoneActionTitle)
    private val tvZoneActionDetails: TextView = root.findViewById(R.id.tvZoneActionDetails)
    private val btnCloseZoneActions: View = root.findViewById(R.id.btnCloseZoneActions)
    private val btnZonePresentation: Button = root.findViewById(R.id.btnZonePresentation)
    private val btnZoneChooseApp: View = root.findViewById(R.id.btnZoneChooseApp)
    private val btnRestartZoneApp: View = root.findViewById(R.id.btnRestartZoneApp)
    private val btnZoneSwapFirst: Button = root.findViewById(R.id.btnZoneSwapFirst)
    private val btnZoneSwapSecond: Button = root.findViewById(R.id.btnZoneSwapSecond)

    private var draftProfileId: String = "city_70_30"
    private var draftLeftPercent: Int = 70
    private var activeZoneActionId: String = "nav"

    init {
        btnSceneMedia.setOnClickListener { callbacks.onSelectScene("media_100") }
        btnSceneFocus.setOnClickListener { callbacks.onSelectScene("focus_100") }
        btnSceneCity.setOnClickListener { callbacks.onSelectScene("city_70_30") }
        btnScene5050.setOnClickListener { callbacks.onSelectScene("split_50_50") }
        btnSceneInfo.setOnClickListener { callbacks.onSelectScene("info_50_25_25") }
        btnOpenSceneEditorFromPicker.setOnClickListener { callbacks.onOpenWorkspaceStudio() }
        btnCloseScenePicker.setOnClickListener { callbacks.onCloseSceneMenu() }
        btnSceneRetry.setOnClickListener { callbacks.onRetryScene() }
        btnSceneRestore.setOnClickListener { callbacks.onRestoreScene() }
        btnSceneNavActions.setOnClickListener { callbacks.onOpenZoneActions("nav") }
        btnSceneMediaActions.setOnClickListener { callbacks.onOpenZoneActions("media") }
        btnSceneVehicleActions.setOnClickListener { callbacks.onOpenZoneActions("info") }

        btnCloseWorkspaceStudio.setOnClickListener { callbacks.onCloseSceneMenu() }
        btnPreset7030.setOnClickListener { updateStudioDraft("city_70_30", 70) }
        btnPresetBalance.setOnClickListener { updateStudioDraft("split_50_50", 50) }
        btnPreset502525.setOnClickListener { updateStudioDraft("info_50_25_25", 50) }
        btnPresetFocus.setOnClickListener { updateStudioDraft("focus_100", 100) }
        btnPresetMedia.setOnClickListener { updateStudioDraft("media_100", 100) }
        btnPresetCustom.setOnClickListener { updateStudioDraft("custom", draftLeftPercent) }
        btnRatioMinus.setOnClickListener { updateStudioDraft("custom", (draftLeftPercent - 5).coerceIn(30, 80)) }
        btnRatioPlus.setOnClickListener { updateStudioDraft("custom", (draftLeftPercent + 5).coerceIn(30, 80)) }
        seekZoneRatio.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) updateStudioDraft("custom", progress.coerceIn(30, 80))
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        btnStudioNavApp.setOnClickListener { callbacks.onChooseNavApp() }
        btnStudioMediaApp.setOnClickListener { callbacks.onChooseMediaApp() }
        btnStudioCancel.setOnClickListener { callbacks.onCloseSceneMenu() }
        btnStudioReset.setOnClickListener { updateStudioDraft("city_70_30", 70) }
        btnStudioApply.setOnClickListener { callbacks.onApplyCustomSplit(draftProfileId, draftLeftPercent) }

        previewZone1.setOnLongClickListener { callbacks.onOpenZoneActions("nav"); true }
        previewZone2.setOnLongClickListener { callbacks.onOpenZoneActions("media"); true }
        previewZone3.setOnLongClickListener { callbacks.onOpenZoneActions("info"); true }

        btnCloseZoneActions.setOnClickListener { callbacks.onCloseSceneMenu() }
        btnZonePresentation.setOnClickListener { callbacks.onZoneMaximizeToggle(activeZoneActionId) }
        btnZoneChooseApp.setOnClickListener { callbacks.onZoneChooseApp(activeZoneActionId) }
        btnRestartZoneApp.setOnClickListener { callbacks.onZoneRestartApp(activeZoneActionId) }
    }

    fun setRecoveryVisible(visible: Boolean) {
        sceneRecoveryActions.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun bindActiveScene(profile: WorkspaceProfile, navLabel: String, mediaLabel: String) {
        btnSceneCity.isSelected = profile.id == "city_70_30"
        btnScene5050.isSelected = profile.id == "split_50_50"
        btnSceneInfo.isSelected = profile.id == "info_50_25_25"
        btnSceneFocus.isSelected = profile.id == "focus_100"
        btnSceneMedia.isSelected = profile.id == "media_100"
        draftProfileId = profile.id
        draftLeftPercent = profile.zones.firstOrNull()?.fractionPercent ?: 70
        btnStudioNavApp.text = tvStudioTitle.context.getString(R.string.scene_nav_app, navLabel)
        btnStudioMediaApp.text = tvStudioTitle.context.getString(R.string.scene_media_app, mediaLabel)
        tvStudioTitle.text = tvStudioTitle.context.getString(R.string.scene_editor_title, profile.title)
        renderStudioPreview(profile)
    }

    fun updateStudioDraft(profileId: String, leftPercent: Int) {
        draftProfileId = profileId
        draftLeftPercent = leftPercent.coerceIn(30, 100)
        seekZoneRatio.progress = draftLeftPercent.coerceIn(30, 80)
        val profile = BuiltInProfiles.byId(if (profileId == "custom") "city_70_30" else profileId)
        tvStudioTitle.text = tvStudioTitle.context.getString(R.string.scene_editor_title, profile.title)
        renderStudioPreview(profile)
    }

    private fun renderStudioPreview(profile: WorkspaceProfile) {
        val rects = layoutProvider().zoneRects(profile)
        val titles = listOf(tvPreviewZone1Title, tvPreviewZone2Title, tvPreviewZone3Title)
        val dims = listOf(tvPreviewZone1Dims, tvPreviewZone2Dims, tvPreviewZone3Dims)
        val views = listOf(previewZone1, previewZone2, previewZone3)
        views.forEachIndexed { idx, view ->
            val r = rects.getOrNull(idx)
            val z = profile.zones.getOrNull(idx)
            if (r != null && z != null) {
                view.visibility = View.VISIBLE
                titles[idx].text = z.id.uppercase()
                dims[idx].text = view.context.getString(R.string.scene_preview_dimensions, z.fractionPercent, r.widthPx, r.heightPx)
            } else {
                view.visibility = View.GONE
            }
        }
        tvStudioValidation.setText(R.string.scene_layout_valid)
    }

    fun bindZoneActions(zoneId: String, title: String, details: String, maximized: Boolean, swapTargets: List<Pair<String, String>>) {
        activeZoneActionId = zoneId
        tvZoneActionTitle.text = tvZoneActionTitle.context.getString(R.string.zone_action_title, title)
        tvZoneActionDetails.text = details
        btnZonePresentation.setText(if (maximized) R.string.zone_action_restore else R.string.zone_action_maximize)
        val firstSwap = swapTargets.getOrNull(0)
        val secondSwap = swapTargets.getOrNull(1)
        btnZoneSwapFirst.visibility = if (firstSwap != null) View.VISIBLE else View.GONE
        if (firstSwap != null) {
            btnZoneSwapFirst.text = btnZoneSwapFirst.context.getString(R.string.zone_action_swap, firstSwap.second)
            btnZoneSwapFirst.setOnClickListener { callbacks.onZoneSwap(zoneId, firstSwap.first) }
        }
        btnZoneSwapSecond.visibility = if (secondSwap != null) View.VISIBLE else View.GONE
        if (secondSwap != null) {
            btnZoneSwapSecond.text = btnZoneSwapSecond.context.getString(R.string.zone_action_swap, secondSwap.second)
            btnZoneSwapSecond.setOnClickListener { callbacks.onZoneSwap(zoneId, secondSwap.first) }
        }
    }
}

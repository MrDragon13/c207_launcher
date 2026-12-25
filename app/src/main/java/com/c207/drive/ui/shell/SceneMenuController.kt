package com.c207.drive.ui.shell

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListPopupWindow
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.c207.drive.R
import com.c207.drive.catalog.AppCategory
import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.catalog.CuratedAppEntry
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.core.model.ZoneSpec
import com.c207.drive.shell.v3.MotionChoreographer
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.shell.v3.SceneLayoutDrawable
import com.c207.drive.ui.theme.CockpitThemeEngine

/**
 * 1:1 port of `main` (`8b17617`) Scene Picker, Workspace Studio, and Zone Actions:
 * - `overlay_scene_picker.xml`: all 6 presets (`media_100`, `focus_100`, `city_70_30`, `split_50_50`, `info_50_25_25`, `custom_split`) with dynamic `SceneLayoutDrawable` icons
 * - `overlay_workspace_studio.xml`: active preset highlight, `studioRatioControls` visible ONLY for `Своя` (`50 + progress`), friendly app labels, `animateEditorPreview`, `styleControl("selectedCard"/"tile")`
 * - `overlay_zone_actions.xml`: maximize/restore, choose app, restart, swap zones
 */
class SceneMenuController(
    root: View,
    private val layoutProvider: () -> DisplayLayoutSnapshot,
    private val callbacks: Callbacks,
    private val themeEngine: CockpitThemeEngine? = null,
    private val appLabelProvider: (String) -> String = { pkg ->
        when (pkg) {
            "ru.yandex.yandexnavi" -> "Yandex Navi"
            "ru.yandex.music" -> "Яндекс Музыка"
            "ru.dublgis.dgismobile" -> "2ГИС"
            else -> pkg.substringAfterLast('.')
        }
    },
    private val motion: MotionChoreographer? = null,
    private val sceneContent: ((String) -> com.c207.drive.core.model.SceneContent)? = null,
    private val appChoicesProvider: () -> List<CuratedAppEntry> = { emptyList() },
) {
    interface Callbacks {
        fun onSelectScene(profileId: String)
        fun onOpenWorkspaceStudio()
        fun onCloseSceneMenu()
        fun onRetryScene()
        fun onRestoreScene()
        fun onApplyCustomSplit(profileId: String, leftPercent: Int)
        fun onApplyCustomSplitWithApps(profileId: String, leftPercent: Int, navPackage: String, mediaPackage: String?) {
            onApplyCustomSplit(profileId, leftPercent)
        }
        fun onChooseNavApp()
        fun onChooseMediaApp()
        fun onZoneMaximizeToggle(zoneId: String)
        fun onZoneChooseApp(zoneId: String)
        fun onZoneRestartApp(zoneId: String)
        fun onZoneSwap(zoneId: String, otherZoneId: String)
        fun onOpenZoneActions(zoneId: String)
    }

    val scenePickerPanel: View = root.findViewById(R.id.scenePickerPanel)
    private val btnSceneMedia: Button = root.findViewById(R.id.btnSceneMedia)
    private val btnSceneFocus: Button = root.findViewById(R.id.btnSceneFocus)
    private val btnSceneCity: Button = root.findViewById(R.id.btnSceneCity)
    private val btnScene5050: Button = root.findViewById(R.id.btnScene5050)
    private val btnSceneInfo: Button = root.findViewById(R.id.btnSceneInfo)
    private val btnSceneCustom: Button? = root.findViewById(R.id.btnSceneCustom)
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
    private val studioPresets: Map<String, Button> = mapOf(
        BuiltInProfiles.ID_CITY_70_30 to root.findViewById(R.id.btnPreset7030),
        BuiltInProfiles.ID_SPLIT_50_50 to root.findViewById(R.id.btnPresetBalance),
        BuiltInProfiles.ID_INFO_50_25_25 to root.findViewById(R.id.btnPreset502525),
        BuiltInProfiles.ID_FOCUS_100 to root.findViewById(R.id.btnPresetFocus),
        BuiltInProfiles.ID_MEDIA_100 to root.findViewById(R.id.btnPresetMedia),
        BuiltInProfiles.ID_CUSTOM to root.findViewById(R.id.btnPresetCustom)
    )
    private val studioPreviewBar: ViewGroup? = root.findViewById(R.id.studioPreviewBar)
    private val previewZone1: View = root.findViewById(R.id.previewZone1)
    private val previewZone2: View = root.findViewById(R.id.previewZone2)
    private val previewZone3: View = root.findViewById(R.id.previewZone3)
    private val tvPreviewZone1Title: TextView = root.findViewById(R.id.tvPreviewZone1Title)
    private val tvPreviewZone1Dims: TextView = root.findViewById(R.id.tvPreviewZone1Dims)
    private val tvPreviewZone2Title: TextView = root.findViewById(R.id.tvPreviewZone2Title)
    private val tvPreviewZone2Dims: TextView = root.findViewById(R.id.tvPreviewZone2Dims)
    private val tvPreviewZone3Title: TextView = root.findViewById(R.id.tvPreviewZone3Title)
    private val tvPreviewZone3Dims: TextView = root.findViewById(R.id.tvPreviewZone3Dims)
    private val studioRatioControls: View? = root.findViewById(R.id.studioRatioControls)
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

    private var draftProfileId: String = BuiltInProfiles.ID_CITY_70_30
    private var draftLeftPercent: Int = 70
    private var customLeftPercent: Int = 70
    private var draftNavPackage: String = "ru.yandex.yandexnavi"
    private var draftMediaPackage: String? = null
    private var studioAppsPopup: ListPopupWindow? = null
    private var activeZoneActionId: String = "nav"
    private var activeAccent: Int = Color.parseColor("#E0BD87")
    private var activeMotionMode: MotionMode = MotionMode.FULL

    init {
        btnSceneMedia.setOnClickListener { callbacks.onSelectScene(BuiltInProfiles.ID_MEDIA_100) }
        btnSceneFocus.setOnClickListener { callbacks.onSelectScene(BuiltInProfiles.ID_FOCUS_100) }
        btnSceneCity.setOnClickListener { callbacks.onSelectScene(BuiltInProfiles.ID_CITY_70_30) }
        btnScene5050.setOnClickListener { callbacks.onSelectScene(BuiltInProfiles.ID_SPLIT_50_50) }
        btnSceneInfo.setOnClickListener { callbacks.onSelectScene(BuiltInProfiles.ID_INFO_50_25_25) }
        btnSceneCustom?.setOnClickListener { callbacks.onSelectScene(BuiltInProfiles.ID_CUSTOM) }
        btnOpenSceneEditorFromPicker.setOnClickListener { callbacks.onOpenWorkspaceStudio() }
        btnCloseScenePicker.setOnClickListener { callbacks.onCloseSceneMenu() }
        btnSceneRetry.setOnClickListener { callbacks.onRetryScene() }
        btnSceneRestore.setOnClickListener { callbacks.onRestoreScene() }
        btnSceneNavActions.setOnClickListener { callbacks.onOpenZoneActions("nav") }
        btnSceneMediaActions.setOnClickListener { callbacks.onOpenZoneActions("media") }
        btnSceneVehicleActions.setOnClickListener { callbacks.onOpenZoneActions("vehicle") }

        btnCloseWorkspaceStudio.setOnClickListener { callbacks.onCloseSceneMenu() }
        studioPresets.forEach { (sceneId, button) ->
            button.setOnClickListener {
                val pct = if (sceneId == BuiltInProfiles.ID_CUSTOM) customLeftPercent.coerceIn(50, 80) else defaultPercent(sceneId)
                if (sceneId != draftProfileId) sceneContent?.invoke(sceneId)?.let {
                    draftNavPackage = it.navPackage
                    draftMediaPackage = it.mediaPackage
                    updateStudioAppButtons()
                }
                updateStudioDraft(sceneId, pct, animateLayout = true)
            }
        }
        btnRatioMinus.setOnClickListener { updateStudioDraft(BuiltInProfiles.ID_CUSTOM, (draftLeftPercent - 5).coerceIn(50, 80), animateLayout = true) }
        btnRatioPlus.setOnClickListener { updateStudioDraft(BuiltInProfiles.ID_CUSTOM, (draftLeftPercent + 5).coerceIn(50, 80), animateLayout = true) }
        seekZoneRatio.max = 30
        seekZoneRatio.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) updateStudioDraft(BuiltInProfiles.ID_CUSTOM, (50 + progress).coerceIn(50, 80), animateLayout = false)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
        btnStudioNavApp.setOnClickListener { showStudioAppChoices(it, "nav") }
        btnStudioMediaApp.setOnClickListener { showStudioAppChoices(it, "media") }
        btnStudioCancel.setOnClickListener { callbacks.onCloseSceneMenu() }
        btnStudioReset.setOnClickListener {
            draftNavPackage = "ru.yandex.yandexnavi"
            draftMediaPackage = null
            updateStudioDraft(BuiltInProfiles.ID_CITY_70_30, 70, animateLayout = true)
        }
        btnStudioApply.setOnClickListener {
            callbacks.onApplyCustomSplitWithApps(draftProfileId, draftLeftPercent, draftNavPackage, draftMediaPackage)
        }

        btnCloseZoneActions.setOnClickListener { callbacks.onCloseSceneMenu() }
        btnZonePresentation.setOnClickListener { callbacks.onZoneMaximizeToggle(activeZoneActionId) }
        btnZoneChooseApp.setOnClickListener { callbacks.onZoneChooseApp(activeZoneActionId) }
        btnRestartZoneApp.setOnClickListener { callbacks.onZoneRestartApp(activeZoneActionId) }
        tintRatioSlider(activeAccent)
        applySceneButtonIcons(BuiltInProfiles.ID_CITY_70_30)
    }

    private fun defaultPercent(sceneId: String): Int = when (sceneId) {
        BuiltInProfiles.ID_CITY_70_30 -> 70
        BuiltInProfiles.ID_SPLIT_50_50 -> 50
        BuiltInProfiles.ID_INFO_50_25_25 -> 50
        BuiltInProfiles.ID_FOCUS_100, BuiltInProfiles.ID_MEDIA_100 -> 100
        else -> draftLeftPercent
    }

    private fun tintRatioSlider(color: Int) {
        val csl = ColorStateList.valueOf(color)
        seekZoneRatio.progressTintList = csl
        seekZoneRatio.thumbTintList = csl
    }

    fun setAccentColor(color: Int, motionMode: MotionMode = activeMotionMode) {
        activeAccent = color
        activeMotionMode = motionMode
        tintRatioSlider(color)
        applySceneButtonIcons(draftProfileId)
        renderStudioPreview(buildDraftProfile(draftProfileId, draftLeftPercent), animateLayout = false)
    }

    fun setRecoveryVisible(visible: Boolean, showRetry: Boolean = visible) {
        sceneRecoveryActions.visibility = if (visible) View.VISIBLE else View.GONE
        btnSceneRetry.visibility = if (visible && showRetry) View.VISIBLE else View.GONE
    }

    private fun showStudioAppChoices(anchor: View, zoneId: String) {
        studioAppsPopup?.dismiss()
        val ctx = anchor.context
        val nav = zoneId == "nav"
        val current = if (nav) draftNavPackage else draftMediaPackage
        val other = if (nav) draftMediaPackage else draftNavPackage
        val pool = appChoicesProvider()
        val candidates = pool.filter {
            it.packageName != other && !AppDrawerCatalog.isOemApp(it.packageName) &&
                (it.category == (if (nav) AppCategory.NAVI else AppCategory.MEDIA) || it.packageName == current)
        }.map { it.packageName }.ifEmpty {
            pool.filter { it.packageName != other && !AppDrawerCatalog.isOemApp(it.packageName) }.map { it.packageName }
        }
        val choices: List<String?> = if (nav) candidates else listOf(null) + candidates
        if (choices.isEmpty()) {
            Toast.makeText(ctx, R.string.catalog_no_results, Toast.LENGTH_SHORT).show()
            if (nav) callbacks.onChooseNavApp() else callbacks.onChooseMediaApp()
            return
        }
        val labels = choices.map { if (it == null) ctx.getString(R.string.scene_mini_media) else appLabelProvider(it) }
        val adapter = object : ArrayAdapter<String>(ctx, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                return (super.getView(position, convertView, parent) as TextView).apply {
                    val selected = choices[position] == current
                    val fallback = ctx.getColor(if (selected) R.color.accent_amber else R.color.text_primary)
                    setTextColor(themeEngine?.styledColor(if (selected) "accent" else "primary", fallback) ?: fallback)
                    textSize = 13f
                    layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 68)
                }
            }
        }
        studioAppsPopup = ListPopupWindow(ctx).apply {
            anchorView = anchor
            setAdapter(adapter)
            setBackgroundDrawable(themeEngine?.styledSurface("panel", ctx.getDrawable(R.drawable.bg_dock_item_v3)) ?: ctx.getDrawable(R.drawable.bg_dock_item_v3))
            width = minOf(anchor.width.coerceAtLeast(320), 560)
            height = ViewGroup.LayoutParams.WRAP_CONTENT
            isModal = true
            setOnItemClickListener { _, _, index, _ ->
                val pkg = choices[index]
                if (nav && pkg != null) draftNavPackage = pkg else if (!nav) draftMediaPackage = pkg
                dismiss()
                updateStudioAppButtons()
                renderStudioPreview(buildDraftProfile(draftProfileId, draftLeftPercent), animateLayout = false)
            }
            show()
        }
    }

    private fun updateStudioAppButtons() {
        val ctx = tvStudioTitle.context
        btnStudioNavApp.text = ctx.getString(R.string.scene_nav_app, appLabelProvider(draftNavPackage))
        val mediaLabel = draftMediaPackage?.let(appLabelProvider) ?: ctx.getString(R.string.scene_mini_media)
        btnStudioMediaApp.text = ctx.getString(R.string.scene_media_app, mediaLabel)
    }

    fun bindActiveScene(profile: WorkspaceProfile, navPackageOrLabel: String, mediaLabel: String, savedCustomLeftPercent: Int = 70) {
        draftProfileId = profile.id
        customLeftPercent = savedCustomLeftPercent.coerceIn(50, 80)
        draftLeftPercent = if (profile.id == BuiltInProfiles.ID_CUSTOM) customLeftPercent else (profile.zones.firstOrNull()?.fractionPercent ?: 70)
        if ('.' in navPackageOrLabel) draftNavPackage = navPackageOrLabel
        draftMediaPackage = mediaLabel.takeIf { '.' in it }
        applySceneButtonIcons(profile.id)
        val navLabel = if ('.' in navPackageOrLabel) appLabelProvider(navPackageOrLabel) else navPackageOrLabel
        val resolvedMediaLabel = if ('.' in mediaLabel) appLabelProvider(mediaLabel) else mediaLabel
        btnStudioNavApp.text = tvStudioTitle.context.getString(R.string.scene_nav_app, navLabel)
        btnStudioMediaApp.text = tvStudioTitle.context.getString(R.string.scene_media_app, resolvedMediaLabel)
        tvStudioTitle.text = tvStudioTitle.context.getString(R.string.scene_editor_title, profile.title)
        renderStudioPreview(buildDraftProfile(draftProfileId, draftLeftPercent), animateLayout = false)
    }

    private fun applySceneButtonIcons(activeProfileId: String) {
        val muted = themeEngine?.styledColor("secondary", Color.parseColor("#B5B0A6")) ?: Color.parseColor("#B5B0A6")
        val primary = themeEngine?.styledColor("primary", Color.parseColor("#F1EFEB")) ?: Color.parseColor("#F1EFEB")
        val items = buildList {
            add(Triple(btnSceneMedia, BuiltInProfiles.ID_MEDIA_100, listOf(100)))
            add(Triple(btnSceneFocus, BuiltInProfiles.ID_FOCUS_100, listOf(100)))
            add(Triple(btnSceneCity, BuiltInProfiles.ID_CITY_70_30, listOf(70, 30)))
            add(Triple(btnScene5050, BuiltInProfiles.ID_SPLIT_50_50, listOf(50, 50)))
            add(Triple(btnSceneInfo, BuiltInProfiles.ID_INFO_50_25_25, listOf(50, 25, 25)))
            btnSceneCustom?.let { add(Triple(it, BuiltInProfiles.ID_CUSTOM, listOf(customLeftPercent, 100 - customLeftPercent))) }
        }
        for ((btn, id, fractions) in items) {
            val selected = id == activeProfileId
            btn.isSelected = selected
            val iconColor = if (selected) activeAccent else muted
            val drawable = SceneLayoutDrawable(fractions, iconColor).apply {
                setBounds(0, 0, intrinsicWidth, intrinsicHeight)
            }
            btn.setCompoundDrawablesRelative(drawable, null, null, null)
            btn.compoundDrawablePadding = 16
            btn.setTextColor(if (selected) activeAccent else primary)
        }
    }

    fun updateStudioDraft(profileId: String, leftPercent: Int, animateLayout: Boolean = false) {
        draftProfileId = profileId
        draftLeftPercent = if (profileId == BuiltInProfiles.ID_CUSTOM) leftPercent.coerceIn(50, 80) else leftPercent
        if (profileId == BuiltInProfiles.ID_CUSTOM) {
            customLeftPercent = leftPercent.coerceIn(50, 80)
        }
        val profile = buildDraftProfile(profileId, draftLeftPercent)
        tvStudioTitle.text = tvStudioTitle.context.getString(R.string.scene_editor_title, profile.title)
        renderStudioPreview(profile, animateLayout)
    }

    private fun buildDraftProfile(profileId: String, leftPercent: Int): WorkspaceProfile {
        val base = if (profileId != BuiltInProfiles.ID_CUSTOM) BuiltInProfiles.byId(profileId) else {
            val left = leftPercent.coerceIn(50, 80)
            val right = (100 - left).coerceAtLeast(15)
            WorkspaceProfile(
                id = BuiltInProfiles.ID_CUSTOM,
                title = "Своя $left/$right",
                zones = listOf(
                    ZoneSpec("nav", left, ContentSpec.AndroidApp(draftNavPackage)),
                    ZoneSpec("media", right, draftMediaPackage?.let { ContentSpec.AndroidApp(it) } ?: ContentSpec.MiniMedia("ru.yandex.music"))
                )
            )
        }
        val order = sceneContent?.invoke(profileId)?.zoneOrder.orEmpty()
        val zones = base.zones.associateBy { it.id }
        val ordered = if (order.size == zones.size && order.toSet() == zones.keys) order.map(zones::getValue) else base.zones
        return base.copy(
            zones = ordered.map { z ->
                when (z.id) {
                    "nav" -> if (z.content is ContentSpec.AndroidApp) z.copy(content = ContentSpec.AndroidApp(draftNavPackage)) else z
                    "media" -> if (draftMediaPackage != null && base.supportsMediaApp) z.copy(content = ContentSpec.AndroidApp(draftMediaPackage ?: "ru.yandex.music")) else z
                    else -> z
                }
            }
        )
    }

    private fun renderStudioPreview(profile: WorkspaceProfile, animateLayout: Boolean) {
        val custom = profile.id == BuiltInProfiles.ID_CUSTOM
        studioPresets.forEach { (sceneId, btn) -> btn.isSelected = sceneId == profile.id }
        val mode = if (animateLayout) activeMotionMode else MotionMode.OFF
        studioRatioControls?.let { controls ->
            if (motion != null) {
                motion.toggleNative(controls, custom, mode, 220L)
            } else {
                controls.visibility = if (custom) View.VISIBLE else View.GONE
            }
        }
        if (custom) seekZoneRatio.progress = (draftLeftPercent - 50).coerceIn(0, 30)

        val previews = listOf(previewZone1, previewZone2, previewZone3)
        if (studioPreviewBar != null && motion != null && animateLayout) {
            motion.animateEditorPreview(studioPreviewBar, previews, mode)
        }
        val rects = layoutProvider().zoneRects(profile)
        val titles = listOf(tvPreviewZone1Title, tvPreviewZone2Title, tvPreviewZone3Title)
        val dims = listOf(tvPreviewZone1Dims, tvPreviewZone2Dims, tvPreviewZone3Dims)
        var tooSmall = false
        previews.forEachIndexed { idx, view ->
            val r = rects.getOrNull(idx)
            val z = profile.zones.getOrNull(idx)
            if (r != null && z != null) {
                view.visibility = View.VISIBLE
                view.setOnLongClickListener { callbacks.onOpenZoneActions(z.id); true }
                (view.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                    lp.weight = z.fractionPercent.toFloat()
                    view.layoutParams = lp
                }
                val primary = z.id == "nav" || profile.zones.size == 1
                if (themeEngine != null) {
                    themeEngine.styleControl(
                        view,
                        if (primary) "selectedCard" else "tile",
                        if (primary) R.drawable.bg_pill_amber else R.drawable.bg_tile_oem
                    )
                    dims[idx].setTextColor(
                        themeEngine.styledColor(
                            if (primary) "accent" else "secondary",
                            view.context.getColor(if (primary) R.color.accent_amber else R.color.text_secondary)
                        )
                    )
                }
                titles[idx].text = when (val content = z.content) {
                    is ContentSpec.AndroidApp -> appLabelProvider(content.packageName)
                    is ContentSpec.MiniMedia -> view.context.getString(R.string.scene_mini_media)
                    else -> view.context.getString(R.string.scene_vehicle_widget)
                }
                dims[idx].text = "${z.fractionPercent} %"
                if (z.content is ContentSpec.AndroidApp && r.widthPx < 480) tooSmall = true
                view.requestLayout()
            } else {
                view.visibility = View.GONE
            }
        }
        if (tooSmall) {
            tvStudioValidation.setText(R.string.scene_layout_too_small)
            tvStudioValidation.setTextColor(Color.parseColor("#E6AD58"))
        } else {
            tvStudioValidation.text = "Удерживайте зону для действий"
            tvStudioValidation.setTextColor(
                themeEngine?.styledColor("secondary", tvStudioValidation.context.getColor(R.color.text_secondary))
                    ?: tvStudioValidation.context.getColor(R.color.text_secondary)
            )
        }
        btnStudioApply.isEnabled = !tooSmall
    }

    fun bindZoneActions(zoneId: String, title: String, details: String, maximized: Boolean, swapTargets: List<Pair<String, String>>, canRestart: Boolean = false) {
        activeZoneActionId = zoneId
        tvZoneActionTitle.text = tvZoneActionTitle.context.getString(R.string.zone_action_title, title)
        tvZoneActionDetails.text = details
        btnZoneChooseApp.visibility = if (zoneId == "vehicle") View.GONE else View.VISIBLE
        btnRestartZoneApp.visibility = if (canRestart && zoneId != "vehicle") View.VISIBLE else View.GONE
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

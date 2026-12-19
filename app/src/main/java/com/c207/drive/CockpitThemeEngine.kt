package com.c207.drive

import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.util.TypedValue
import android.widget.TextView
import android.widget.Switch
import androidx.core.graphics.ColorUtils

enum class CockpitTheme { CLASSIC, MODERN }
enum class CockpitAppearance { AUTO, DAY, NIGHT }

private data class CockpitPalette(
    val canvas: Int, val surface: Int, val raised: Int, val panel: Int,
    val primary: Int, val secondary: Int, val muted: Int, val accent: Int, val border: Int
)

private fun rgb(value: Int): Int = value or Color.BLACK

/** Binds presentation once, before the dock and panels move to their own windows. */
class CockpitThemeEngine(root: View) {
    private data class Binding(
        val view: View, val surface: String, val textRole: String,
        val background: Drawable?, val colors: ColorStateList?,
        val padding: IntArray, val originalIconTint: ColorStateList?,
        val originalTypeface: Typeface?, val foreground: Drawable?,
        val dockLayout: DockActionLayout?, val viewHeight: Int, val viewWidth: Int
    )

    private class DockActionLayout(private val button: LinearLayout) {
        private val icon = button.getChildAt(0)
        private val label = button.getChildAt(1) as TextView
        private val buttonWidth = button.layoutParams.width
        private val labelParams = LinearLayout.LayoutParams(label.layoutParams as LinearLayout.LayoutParams)
        private val classicTextSize = label.textSize
        private val iconWidth = icon.layoutParams.width
        private val iconHeight = icon.layoutParams.height
        private val classicOrientation = button.orientation
        private val classicMaxLines = label.maxLines

        fun apply(modern: Boolean) {
            button.orientation = if (modern) LinearLayout.HORIZONTAL else classicOrientation
            button.layoutParams = button.layoutParams.apply {
                width = if (modern) 228 else buttonWidth
            }
            icon.layoutParams = icon.layoutParams.apply {
                width = if (modern) maxOf(34, iconWidth) else iconWidth
                height = if (modern) 34 else iconHeight
            }
            label.layoutParams = LinearLayout.LayoutParams(labelParams).apply {
                if (modern) {
                    topMargin = 0
                    marginStart = 12
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
            }
            label.maxLines = if (modern) 1 else classicMaxLines
            if (modern) label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            else label.setTextSize(TypedValue.COMPLEX_UNIT_PX, classicTextSize)
        }
    }

    private val catalog = root.findViewById<View>(R.id.startMenuPanel)?.let(::CatalogPresentation)
    private val secondaryPanels = SecondaryPanels(root)
    private val musicSwitchTints = listOf(
        R.id.switchMusicArtworkBackground, R.id.switchMusicArtworkBlur,
        R.id.switchMusicArtworkCenter, R.id.switchMusicBackgroundTexture
    ).mapNotNull { id -> root.findViewById<Switch>(id) }
        .associateWith { it.thumbTintList to it.trackTintList }
    private val bindings = mutableListOf<Binding>()
    private var lastTheme = CockpitTheme.CLASSIC
    private var lastDay = false
    private var lastAccent = 0
    private var activePalette: CockpitPalette? = null
    private val graphiteTexture by lazy {
        BitmapFactory.decodeResource(root.resources, R.drawable.modern_graphite_floor)
    }
    private val surfaceAtlas by lazy {
        BitmapFactory.decodeResource(root.resources, R.drawable.modern_material_atlas)
    }
    private val carStage by lazy {
        BitmapFactory.decodeResource(root.resources, R.drawable.modern_car_stage)
    }
    private val catalogTexture by lazy {
        BitmapFactory.decodeResource(root.resources, R.drawable.modern_catalog_satin)
    }
    private val controlMaterial by lazy {
        BitmapFactory.decodeResource(root.resources, R.drawable.modern_control_glass,
            BitmapFactory.Options().apply { inSampleSize = 2 })
    }
    private val commandGlass by lazy {
        BitmapFactory.decodeResource(root.resources, R.drawable.modern_command_glass)
    }
    private val clock = root.findViewById<TextView>(R.id.tvDockClock)
    private val classicClockSize = clock?.textSize
    private val classicClockFeatures = clock?.fontFeatureSettings
    private val modernBody = Typeface.create("sans-serif", Typeface.NORMAL)
    private val modernSemibold = Typeface.create(modernBody, 600, false)

    init {
        bind(root)
    }

    private fun bind(view: View) {
        val roles = (view.tag as? String)?.takeIf { it.startsWith("cockpit:") }
            ?.removePrefix("cockpit:")?.split('|')
        if (roles != null && roles.size == 2) {
            bindings += Binding(
                view, roles[0], roles[1], view.background, (view as? TextView)?.textColors,
                intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom),
                (view as? ImageView)?.imageTintList, (view as? TextView)?.typeface, view.foreground,
                if (view is LinearLayout && roles[0] in setOf("dockBrand", "dockAction", "dockComand", "dockSide") && view.childCount >= 2 && view.getChildAt(1) is TextView) {
                    DockActionLayout(view)
                } else null, view.layoutParams?.height ?: 0, view.layoutParams?.width ?: 0
            )
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) bind(view.getChildAt(index))
        }
    }

    fun apply(theme: CockpitTheme, appearance: CockpitAppearance, accent: AccentTheme): Int {
        val configuration = bindings.firstOrNull()?.view?.resources?.configuration
        val day = appearance == CockpitAppearance.DAY || (
            appearance == CockpitAppearance.AUTO &&
                configuration?.uiMode?.and(Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_NO
        )
        val palette = if (day) {
            CockpitPalette(rgb(0xDBE0E2), rgb(0xE4E8E8), Color.WHITE, rgb(0xF0F2F1),
                rgb(0x27303A), rgb(0x4F5B66), rgb(0x626F79), rgb(0x765B34), rgb(0xADB6BE))
        } else {
            CockpitPalette(rgb(0x090A0C), rgb(0x171719), rgb(0x2A2928), rgb(0x141416),
                rgb(0xF1EFEB), rgb(0xCBC7C0), rgb(0x9A9690), rgb(0xE0BD87), rgb(0x48433C))
        }
        val activeAccent = if (theme == CockpitTheme.CLASSIC || accent != AccentTheme.NTG_AMBER) {
            accent.hexColor
        } else palette.accent
        val modern = theme == CockpitTheme.MODERN
        if (theme == lastTheme && (!modern || (day == lastDay && activeAccent == lastAccent))) {
            return activeAccent
        }
        lastTheme = theme
        lastDay = day
        lastAccent = activeAccent
        activePalette = palette.takeIf { modern }
        for (binding in bindings) {
            val view = binding.view
            binding.dockLayout?.apply(modern)
            if (view is NavigationStandbyLayout) view.layeredArtwork = modern
            if (view is ScenePickerLayout) view.useGrid = modern
            if (view is AdaptivePaneLayout) view.update(modern, binding.surface == "diagPair")
            val menuWidth = when (binding.surface) {
                "sceneMenu" -> 1400
                "quickMenu" -> 1320
                "studioMenu" -> 1680
                "settingsMenu" -> 1640
                "diagnosticsMenu" -> 1640
                "targetMenu" -> 760
                "zoneMenu" -> 750
                else -> 0
            }
            if (menuWidth != 0) {
                view.layoutParams = view.layoutParams.apply {
                    width = if (modern) menuWidth else binding.viewWidth
                }
            }
            if (view is CarRenderView) {
                val artwork = when (binding.surface) {
                    "car", "carWidget" -> R.drawable.modern_e_coupe_floor
                    "carProfile" -> R.drawable.modern_e_coupe_profile_floor
                    else -> null
                }
                view.setModernArtwork(artwork.takeIf { modern })
                if (binding.surface == "carWidget") {
                    // Preserve layout_weight/height so car floor reflection aligns with carStage light pool.
                    view.requestLayout()
                }
            } else if (binding.surface.isNotEmpty()) {
                // The root padding follows display insets independently of the theme.
                val (left, top, right, bottom) = if (view.id == R.id.rootLayout) {
                    intArrayOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
                } else binding.padding
                view.background = if (modern) surface(binding.surface, palette, activeAccent)
                    else binding.background
                val dividerSpacing = if (modern && binding.surface == "vehicleDivider") 24 else 0
                val menuSpacing = if (modern && menuWidth != 0) 8 else 0
                view.setPadding(left + dividerSpacing + menuSpacing, top + menuSpacing, right + menuSpacing, bottom + menuSpacing)
            }
            if (binding.surface == "albumFace") {
                view.foreground = if (modern) {
                    rim(19f, ColorUtils.blendARGB(palette.border, activeAccent, 0.55f))
                } else binding.foreground
                view.elevation = if (modern) 14f else 0f
            }
            if (binding.surface == "media" || binding.surface == "widget" || binding.surface == "widgetGlass") {
                view.foreground = when {
                    !modern -> binding.foreground
                    binding.surface == "media" || binding.surface == "widgetGlass" -> MediaGlassTrim(activeAccent, 24f, frame = true)
                    else -> rim(24f, palette.border)
                }
            }
            if (view is ImageView && binding.textRole == "icon") {
                view.imageTintList = if (modern) ColorStateList.valueOf(
                    when (binding.surface) {
                        "play", "mediaPlay" -> rgb(0x21180F)
                        "mediaAction", "mediaReaction" -> rgb(0xF4E8D5)
                        else -> palette.primary
                    }
                )
                    else binding.originalIconTint
            }
            val text = view as? TextView
            if (text != null && binding.textRole.isNotEmpty() && binding.colors != null) {
                if (modern) {
                    text.typeface = if (binding.originalTypeface?.isBold == true) modernSemibold else modernBody
                    text.setTextColor(when (binding.textRole) {
                        "accent" -> activeAccent
                        "muted" -> palette.muted
                        "secondary" -> palette.secondary
                        "mediaPrimary" -> rgb(0xF1EFEB)
                        "mediaSecondary" -> rgb(0xCBC7C0)
                        else -> palette.primary
                    })
                    if (binding.textRole == "dockLabel") {
                        text.setTextColor(ColorStateList(
                            arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
                            intArrayOf(activeAccent, palette.primary)
                        ))
                    }
                } else {
                    text.typeface = binding.originalTypeface
                    text.setTextColor(binding.colors)
                }
            }
        }
        catalog?.apply(modern, activeAccent, palette.secondary)
        secondaryPanels.apply(modern, activeAccent)
        if (musicSwitchTints.isNotEmpty()) {
            val states = arrayOf(intArrayOf(-android.R.attr.state_enabled),
                intArrayOf(android.R.attr.state_checked), intArrayOf())
            val thumb = ColorStateList(states, intArrayOf(palette.border,
                ColorUtils.blendARGB(activeAccent, Color.WHITE, 0.22f), palette.muted))
            val track = ColorStateList(states, intArrayOf(ColorUtils.setAlphaComponent(palette.border, 90),
                ColorUtils.setAlphaComponent(activeAccent, 120), ColorUtils.setAlphaComponent(palette.muted, 100)))
            for ((view, original) in musicSwitchTints) {
                view.thumbTintList = if (modern) thumb else original.first
                view.trackTintList = if (modern) track else original.second
            }
        }
        if (clock != null && classicClockSize != null) {
            clock.setTextSize(TypedValue.COMPLEX_UNIT_PX, if (modern) 43f else classicClockSize)
            clock.fontFeatureSettings = if (modern) "tnum" else classicClockFeatures
            if (modern && !day) clock.setShadowLayer(8f, 0f, 1f, ColorUtils.setAlphaComponent(activeAccent, 68))
            else clock.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }
        return activeAccent
    }

    fun styledSurface(role: String, fallback: Drawable?): Drawable? =
        activePalette?.let { surface(role, it, lastAccent) } ?: fallback

    fun styledColor(role: String, fallback: Int): Int {
        val palette = activePalette ?: return fallback
        return when (role) {
            "accent" -> lastAccent
            "secondary" -> palette.secondary
            else -> palette.primary
        }
    }

    fun styleControl(view: View, role: String, classicBackground: Int) {
        val left = view.paddingLeft
        val top = view.paddingTop
        val right = view.paddingRight
        val bottom = view.paddingBottom
        view.background = styledSurface(role, view.context.getDrawable(classicBackground))
        view.setPadding(left, top, right, bottom)
    }

    private fun surface(role: String, p: CockpitPalette, accent: Int): Drawable = when (role) {
        "canvas" -> CockpitBackdrop(p.canvas, p.surface, accent, texture = nightTexture())
        "visor" -> gradient(p.raised, p.canvas, 0f, 0)
        "dock" -> if (lastDay) metal(p, 24f, p.border)
            else CommandBarGlass(commandGlass, accent)
        "dockLine" -> ColorDrawable(Color.TRANSPARENT)
        "dockMedia" -> catalogFace(p, accent, 21f, 0.23f)
        "capsuleCover" -> gradient(p.raised, p.canvas, 9f, p.border)
        "actionPair", "diagPair" -> ColorDrawable(Color.TRANSPARENT)
        "editorPreview" -> metal(p, 20f, p.border)
        "diagnosticCard" -> gradient(p.panel, p.canvas, 17f, p.border)
        "alertSignal" -> jewel(accent, 0.9f)
        "dockAlert" -> gradient(ColorUtils.blendARGB(p.raised, accent, 0.20f), p.panel, 15f,
            ColorUtils.blendARGB(p.border, accent, 0.35f))
        "dockAction" -> quietControl(p, accent, 14f, dock = true)
        "dockBrand" -> dockControl(p, accent, android.view.Gravity.RIGHT)
        "dockComand" -> dockControl(p, accent, android.view.Gravity.LEFT)
        "dockSide" -> dockControl(p, accent, android.view.Gravity.LEFT, opacity = 57)
        "media" -> gradient(rgb(0x202124), rgb(0x090A0C), 24f, 0)
        "widget", "widgetGlass" -> if (lastDay) gradient(p.canvas, p.surface, 24f, 0)
            else CockpitMaterial(carStage, 24f, p.border)
        "catalogDivider" -> catalogDivider(p)
        "catalogRow" -> quietControl(p, accent, 12f)
        "catalogAction", "catalogClose" -> catalogButton(p, accent, 17f, 0.48f)
        "catalogFooter" -> catalogButton(p, accent, 21f, 0.80f)
        "catalogSearch" -> StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focusSurface(p, accent, 16f))
            addState(intArrayOf(), gradient(p.panel, p.canvas, 16f, p.border))
        }
        "catalogTabsRule" -> LayerDrawable(arrayOf(GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.TRANSPARENT, ColorUtils.setAlphaComponent(p.primary, 62), Color.TRANSPARENT)
        ))).apply {
            setLayerHeight(0, 1)
            setLayerGravity(0, android.view.Gravity.CENTER_VERTICAL)
            setLayerInset(0, 385, 0, 8, 0)
        }
        "catalogTab" -> StateListDrawable().apply {
            // Pill radius must fit inside the 48px tab row; 100f exceeded half the
            // height, so the corners were clipped flat at the row edges.
            addState(intArrayOf(android.R.attr.state_focused), catalogFocus(p, accent, 24f))
            addState(intArrayOf(android.R.attr.state_selected), catalogFace(p, accent, 24f, 0.92f))
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }
        // Large driver-facing app tiles: clear focused frame for knob/joystick,
        // readable resting outline, warm accent for the selected card.
        "catalogCard" -> StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), catalogFocus(p, accent, 20f))
            addState(intArrayOf(android.R.attr.state_pressed), catalogFace(p, accent, 20f, 1.0f))
            addState(intArrayOf(android.R.attr.state_selected), catalogFace(p, accent, 20f, 0.85f))
            addState(intArrayOf(), catalogFace(p, accent, 20f, 0.30f))
        }
        "sceneChoice" -> StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), catalogFace(p, accent, 16f, 1f))
            addState(intArrayOf(android.R.attr.state_focused), catalogFocus(p, accent, 16f))
            addState(intArrayOf(android.R.attr.state_selected), catalogFace(p, accent, 16f, 0.85f))
            addState(intArrayOf(), catalogFace(p, accent, 16f, 0.18f))
        }
        "quickAction" -> catalogButton(p, accent, 18f, 0.30f)
        "catalogPanel", "sceneMenu", "quickMenu", "studioMenu", "settingsMenu", "diagnosticsMenu", "targetMenu", "zoneMenu" -> if (lastDay) metal(p, 33f, p.border)
            else CockpitMaterial(catalogTexture, 33f, p.border, edgeHighlight = accent)
        "selectedCard" -> metal(p, 16f, accent)
        "standbyPrimary" -> catalogButton(p, accent, 22f, 0.65f)
        "widgetSecondary" -> quietControl(p, accent, 17f)
        "albumFace" -> metal(p, 19f, accent)
        "mediaShade" -> GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, null).apply {
            setColors(intArrayOf(0x0808090B, 0x2908090B, 0x6908090B, 0xD108090B.toInt(), 0xF508090B.toInt()),
                floatArrayOf(0f, 0.23f, 0.43f, 0.76f, 1f))
        }
        "mediaConsole" -> MediaGlassTrim(accent, 28f, frame = false)
        "mediaReaction" -> catalogButton(p, accent, 17f, 0.38f)
        "vehicleStatus" -> gradient(ColorUtils.blendARGB(p.surface, p.canvas, 0.38f), p.canvas, 12f,
            ColorUtils.setAlphaComponent(p.border, 113))
        "filter" -> quietControl(p, accent, 15f)
        "mediaAction" -> quietControl(p, accent, 28f)
        "play" -> StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), jewel(accent, 0.68f))
            addState(intArrayOf(android.R.attr.state_focused), jewel(accent, 1f))
            addState(intArrayOf(), jewel(accent, 0.85f))
        }
        "mediaPlay" -> StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled), MediaMetalDial(accent, 0.38f))
            addState(intArrayOf(android.R.attr.state_pressed), MediaMetalDial(accent, 0.68f))
            addState(intArrayOf(android.R.attr.state_focused), MediaMetalDial(accent, 1f, focused = true))
            addState(intArrayOf(), MediaMetalDial(accent, 0.85f))
        }
        "clockLight" -> GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(Color.TRANSPARENT, accent, Color.TRANSPARENT)
        )
        "line" -> ColorDrawable(p.border)
        "scrim" -> ColorDrawable(0xA006080C.toInt())
        "panel" -> if (lastDay) metal(p, 24f, p.border)
            else CockpitMaterial(surfaceAtlas, 24f, p.border, CockpitMaterial.Band.BOTTOM, shade = 0x42000000)
        "vehicle" -> if (lastDay) CockpitBackdrop(p.canvas, p.raised, accent, p.border)
            else CockpitMaterial(graphiteTexture, 24f, p.border)
        "vehicleDivider" -> LayerDrawable(arrayOf(GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.TRANSPARENT, ColorUtils.setAlphaComponent(accent, 120), Color.TRANSPARENT)
        ))).apply {
            setLayerSize(0, 1, 270)
            setLayerGravity(0, android.view.Gravity.LEFT or android.view.Gravity.CENTER_VERTICAL)
            setLayerInsetLeft(0, 0)
        }
        "zone" -> metal(p, 23f, p.border)
        "primary" -> control(p, accent, 18f, true)
        "capsule" -> control(p, accent, 28f)
        else -> control(p, accent, 16f)
    }

    private fun metal(p: CockpitPalette, radius: Float, trim: Int): Drawable {
        val finish = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(p.raised, p.surface, p.panel)
        ).apply { cornerRadius = radius - 1f }
        val edge = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(ColorUtils.blendARGB(trim, p.primary, 0.28f), trim, p.surface)
        ).apply { cornerRadius = radius }
        return LayerDrawable(arrayOf(edge, finish)).apply { setLayerInset(1, 1, 1, 1, 1) }
    }

    private fun dockControl(p: CockpitPalette, accent: Int, edge: Int, opacity: Int = 115): Drawable {
        val divider = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.TRANSPARENT, ColorUtils.setAlphaComponent(p.primary, opacity), Color.TRANSPARENT)
        )
        return LayerDrawable(arrayOf(quietControl(p, accent, 14f, dock = true), divider)).apply {
            setLayerSize(1, 1, 55)
            setLayerGravity(1, edge or android.view.Gravity.CENTER_VERTICAL)
        }
    }

    private fun quietControl(p: CockpitPalette, accent: Int, radius: Float, dock: Boolean = false): Drawable =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), metal(p, radius, accent))
            addState(intArrayOf(android.R.attr.state_focused), focusSurface(p, accent, radius))
            addState(intArrayOf(android.R.attr.state_selected), if (dock) dockMarker(p, accent) else metal(p, radius, accent))
            addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
        }

    private fun focusSurface(p: CockpitPalette, accent: Int, radius: Float): Drawable {
        val glow = GradientDrawable().apply {
            cornerRadius = radius
            setColor(ColorUtils.setAlphaComponent(accent, 85))
        }
        val face = gradient(ColorUtils.blendARGB(p.raised, accent, 0.2f), p.panel, radius - 2f, accent)
        return LayerDrawable(arrayOf(glow, face)).apply { setLayerInset(1, 2, 2, 2, 2) }
    }

    private fun catalogDivider(p: CockpitPalette): Drawable = LayerDrawable(arrayOf(ColorDrawable(
        ColorUtils.setAlphaComponent(p.primary, 36)
    ))).apply {
        setLayerHeight(0, 1)
        setLayerGravity(0, android.view.Gravity.BOTTOM)
        setLayerInset(0, 8, 0, 8, 0)
    }

    private fun catalogButton(p: CockpitPalette, accent: Int, radius: Float, strength: Float): Drawable =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), catalogFace(p, accent, radius, strength + 0.16f))
            addState(intArrayOf(android.R.attr.state_focused), catalogFocus(p, accent, radius))
            addState(intArrayOf(), catalogFace(p, accent, radius, strength))
        }

    private fun catalogFocus(p: CockpitPalette, accent: Int, radius: Float): Drawable =
        if (lastDay) focusSurface(p, accent, radius) else ControlGlass(controlMaterial, accent, radius, 1.24f)

    private fun catalogFace(p: CockpitPalette, accent: Int, radius: Float, strength: Float): Drawable {
        if (!lastDay) return ControlGlass(controlMaterial, accent, radius, strength)
        val trim = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(
            ColorUtils.blendARGB(p.border, accent, strength),
            ColorUtils.blendARGB(accent, p.primary, 0.38f),
            ColorUtils.blendARGB(p.border, accent, strength * 0.40f)
        )).apply { cornerRadius = radius }
        val surface = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
            ColorUtils.blendARGB(p.raised, accent, 0.28f * strength),
            p.raised,
            p.canvas,
            ColorUtils.blendARGB(p.surface, accent, 0.23f * strength)
        )).apply { cornerRadius = radius - 1f }
        return LayerDrawable(arrayOf(trim, surface)).apply { setLayerInset(1, 1, 1, 1, 1) }
    }

    private fun dockMarker(p: CockpitPalette, accent: Int): Drawable {
        val fill = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(
            ColorUtils.setAlphaComponent(accent, 29), ColorUtils.setAlphaComponent(accent, 3)
        )).apply { cornerRadius = 14f }
        val glow = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(
            Color.TRANSPARENT, ColorUtils.setAlphaComponent(accent, 112), Color.TRANSPARENT
        ))
        val line = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(
            Color.TRANSPARENT, ColorUtils.blendARGB(accent, p.primary, 0.48f), Color.TRANSPARENT
        ))
        return LayerDrawable(arrayOf(fill, glow, line)).apply {
            for (index in 1..2) {
                setLayerSize(index, if (index == 1) 166 else 138, if (index == 1) 6 else 2)
                setLayerGravity(index, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL)
                setLayerInsetBottom(index, if (index == 1) 1 else 3)
            }
        }
    }

    private fun rim(radius: Float, accent: Int): Drawable = GradientDrawable().apply {
        cornerRadius = radius
        setColor(Color.TRANSPARENT)
        setStroke(2, accent)
    }

    private fun jewel(accent: Int, light: Float): Drawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(
            ColorUtils.blendARGB(accent, Color.WHITE, 0.46f * light),
            accent,
            ColorUtils.blendARGB(accent, rgb(0x523F2C), 0.32f)
        )
    ).apply {
        shape = GradientDrawable.OVAL
        setStroke(2, ColorUtils.blendARGB(accent, Color.WHITE, 0.42f))
    }

    private fun nightTexture() = if (lastDay) null else graphiteTexture

    private fun control(p: CockpitPalette, accent: Int, radius: Float, primary: Boolean = false): Drawable =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), gradient(p.panel, p.raised, radius, accent))
            addState(intArrayOf(android.R.attr.state_focused), focusSurface(p, accent, radius))
            val selection = ColorUtils.blendARGB(p.border, accent, 0.52f)
            addState(intArrayOf(android.R.attr.state_selected), gradient(p.raised, p.panel, radius, selection))
            addState(intArrayOf(android.R.attr.state_activated), gradient(p.raised, p.panel, radius, selection))
            addState(intArrayOf(), metal(p, radius, if (primary) accent else p.border))
        }

    private fun gradient(
        top: Int, bottom: Int, radius: Float, stroke: Int,
        orientation: GradientDrawable.Orientation = GradientDrawable.Orientation.TOP_BOTTOM
    ) = GradientDrawable(orientation, intArrayOf(top, bottom)).apply {
        cornerRadius = radius
        if (stroke != 0) setStroke(2, stroke)
    }
}

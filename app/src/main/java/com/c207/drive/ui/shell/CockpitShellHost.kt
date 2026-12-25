package com.c207.drive.ui.shell

import android.app.Activity
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.c207.drive.R
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.settings.AccentTheme
import com.c207.drive.shell.v3.MotionChoreographer
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.shell.v3.SceneLayoutDrawable
import com.c207.drive.ui.panels.DockSelectionIndicator
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import com.c207.drive.ui.theme.CockpitThemeEngine

/**
 * Owns the exact main shell chrome (`activity_main.xml` + `view_shell_dock.xml`):
 * top command bar, mutually exclusive `dockContextSlot`, dynamic scene icon,
 * animated `DockSelectionIndicator`, `overlayScrim`, floating close/search islands,
 * `CockpitThemeEngine`, and `MotionChoreographer`.
 */
class CockpitShellHost(
    activity: Activity,
    private val callbacks: Callbacks,
    existingRoot: View? = null,
) {
    enum class ContextSlotMode { CLOCK, MEDIA_PILL, STATUS_CAPSULE }

    interface Callbacks {
        fun onBack()
        fun onBackLongPress()
        fun onApps()
        fun onScene()
        fun onComand()
        fun onQuickControls()
        fun onVehicleCenter()
        fun onSystemShade()
        fun onScrimDismiss()
        fun onCatalogSearchToggle()
        fun onMediaPrev()
        fun onMediaPlayPause()
        fun onMediaNext()
        fun onMediaOpen()
        fun onStatusCapsuleClick()
        fun onClockToggleSpeed()
    }

    val root: View = existingRoot ?: LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
    val workspaceLayer: FrameLayout = root.findViewById(R.id.workspaceLayer)
    val overlayPanels: FrameLayout = root.findViewById(R.id.overlayPanels)
    val overlayScrim: View = root.findViewById(R.id.overlayScrim)
    val shellDock: ViewGroup = root.findViewById(R.id.shellDock)

    val dockBack: View = root.findViewById(R.id.dockBack)
    val dockApps: View = root.findViewById(R.id.dockApps)
    val dockScene: View = root.findViewById(R.id.dockScene)
    val dockSceneIcon: ImageView = root.findViewById(R.id.dockSceneIcon)
    val dockComand: View = root.findViewById(R.id.dockComand)
    val dockQuickControls: View = root.findViewById(R.id.dockQuickControls)
    val dockVehicle: View = root.findViewById(R.id.dockVehicle)
    val dockSystemShade: View = root.findViewById(R.id.dockSystemShade)
    private val dockSystemShadeIcon: ImageView = root.findViewById(R.id.dockSystemShadeIcon)
    private val dockSystemShadeLabel: TextView = root.findViewById(R.id.dockSystemShadeLabel)

    private val dockIdleClockBar: View = root.findViewById(R.id.dockIdleClockBar)
    val tvDockClock: TextView = root.findViewById(R.id.tvDockClock)
    private val dockMediaPill: View = root.findViewById(R.id.dockMediaPill)
    private val ivDockCover: ImageView = root.findViewById(R.id.ivDockCover)
    private val tvDockTrack: TextView = root.findViewById(R.id.tvDockTrack)
    private val tvDockArtist: TextView = root.findViewById(R.id.tvDockArtist)
    private val dockMediaDivider: View = root.findViewById(R.id.dockMediaDivider)
    private val btnDockPrev: ImageButton = root.findViewById(R.id.btnDockPrev)
    private val btnDockPlayPause: ImageButton = root.findViewById(R.id.btnDockPlayPause)
    private val btnDockNext: ImageButton = root.findViewById(R.id.btnDockNext)
    private val dockMediaInfo: View = root.findViewById(R.id.dockMediaInfo)

    private val dockStatusCapsule: View = root.findViewById(R.id.dockStatusCapsule)
    private val viewContextDot: View = root.findViewById(R.id.viewContextDot)
    private val tvContextTitle: TextView = root.findViewById(R.id.tvContextTitle)
    private val tvContextSubtitle: TextView = root.findViewById(R.id.tvContextSubtitle)
    private val dockStatusChevron: View = root.findViewById(R.id.dockStatusChevron)

    private val catalogFloatingControls: View = root.findViewById(R.id.catalogFloatingControls)
    private val btnCatalogFloatingClose: ImageButton = root.findViewById(R.id.btnCatalogFloatingClose)
    private val btnCatalogSearchToggle: ImageButton = root.findViewById(R.id.btnCatalogSearchToggle)
    private val btnPanelFloatingClose: ImageButton = root.findViewById(R.id.btnPanelFloatingClose)

    val themeEngine = CockpitThemeEngine(root)
    val motion = MotionChoreographer()
    private val selectionIndicator = DockSelectionIndicator(shellDock)

    var activeAccentColor: Int = ContextCompat.getColor(activity, R.color.accent_amber)
        private set
    var activeMotionMode: MotionMode = MotionMode.FULL
        private set
    var currentContextSlot: ContextSlotMode = ContextSlotMode.CLOCK
        private set
    var activeOverlay: View? = null
        private set
    private var lastIsModern: Boolean = true

    init {
        moveDockToTop()
        dockBack.setOnClickListener { callbacks.onBack() }
        dockBack.setOnLongClickListener {
            callbacks.onBackLongPress()
            true
        }
        dockApps.setOnClickListener { callbacks.onApps() }
        dockScene.setOnClickListener { callbacks.onScene() }
        dockComand.setOnClickListener { callbacks.onComand() }
        dockQuickControls.setOnClickListener { callbacks.onQuickControls() }
        dockVehicle.setOnClickListener { callbacks.onVehicleCenter() }
        dockSystemShade.setOnClickListener { callbacks.onSystemShade() }
        overlayScrim.setOnClickListener { callbacks.onScrimDismiss() }
        btnPanelFloatingClose.setOnClickListener { callbacks.onScrimDismiss() }
        btnCatalogFloatingClose.setOnClickListener { callbacks.onScrimDismiss() }
        btnCatalogSearchToggle.setOnClickListener { callbacks.onCatalogSearchToggle() }
        btnDockPrev.setOnClickListener { callbacks.onMediaPrev() }
        btnDockPlayPause.setOnClickListener { callbacks.onMediaPlayPause() }
        btnDockNext.setOnClickListener { callbacks.onMediaNext() }
        dockMediaInfo.setOnClickListener { callbacks.onMediaOpen() }
        dockStatusCapsule.setOnClickListener { callbacks.onStatusCapsuleClick() }
        tvDockClock.setOnClickListener { callbacks.onClockToggleSpeed() }
        setContextSlot(ContextSlotMode.CLOCK)
    }

    private fun moveDockToTop() {
        val parent = shellDock.parent as? ViewGroup ?: return
        val index = parent.indexOfChild(shellDock)
        if (index > 0) {
            val divider = parent.getChildAt(index - 1)
            parent.removeView(shellDock)
            parent.addView(shellDock, 0)
            if (divider != null && divider.layoutParams?.height == 1) {
                parent.removeView(divider)
                parent.addView(divider, 1)
            }
        }
    }

    fun applyTheme(
        theme: CockpitTheme,
        appearance: CockpitAppearance,
        accent: AccentTheme,
        motionMode: MotionMode,
    ): Int {
        activeMotionMode = motionMode
        lastIsModern = theme == CockpitTheme.MODERN
        motion.modernTheme = lastIsModern
        activeAccentColor = themeEngine.apply(theme, appearance, accent)
        selectionIndicator.configure(lastIsModern, activeAccentColor, motionMode)
        return activeAccentColor
    }

    fun setContextSlot(mode: ContextSlotMode) {
        currentContextSlot = mode
        dockIdleClockBar.visibility = if (mode == ContextSlotMode.CLOCK) View.VISIBLE else View.INVISIBLE
        dockMediaPill.visibility = if (mode == ContextSlotMode.MEDIA_PILL) View.VISIBLE else View.INVISIBLE
        dockStatusCapsule.visibility = if (mode == ContextSlotMode.STATUS_CAPSULE) View.VISIBLE else View.INVISIBLE
    }

    fun updateClock(text: String) {
        tvDockClock.text = text
    }

    fun updateMediaPill(
        title: String,
        artist: String,
        isPlaying: Boolean,
        cover: Bitmap? = null,
        showDivider: Boolean = false,
    ) {
        tvDockTrack.text = title
        tvDockArtist.text = artist
        btnDockPlayPause.setImageResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play)
        dockMediaDivider.visibility = if (showDivider) View.VISIBLE else View.GONE
        if (cover != null) {
            ivDockCover.setImageBitmap(cover)
        } else {
            ivDockCover.setImageResource(R.drawable.ic_music_note)
        }
    }

    fun updateStatusCapsule(title: String, subtitle: String, showChevron: Boolean, dotColor: Int? = null) {
        tvContextTitle.text = title
        tvContextSubtitle.text = subtitle
        dockStatusChevron.visibility = if (showChevron) View.VISIBLE else View.GONE
        dotColor?.let { viewContextDot.background?.setTint(it) }
    }

    fun updateNetworkBadge(visible: Boolean, iconRes: Int, label: String, alpha: Float = 1f) {
        dockSystemShade.visibility = if (visible) View.VISIBLE else View.GONE
        dockSystemShadeIcon.setImageResource(iconRes)
        dockSystemShadeLabel.text = label
        dockSystemShade.alpha = alpha
    }

    fun updateSceneIcon(profile: WorkspaceProfile, color: Int = activeAccentColor) {
        val zones = profile.zones
        if (zones.size == 1) {
            val iconRes = when (zones.first().content) {
                is ContentSpec.MiniMedia -> R.drawable.ic_music_note
                is ContentSpec.AndroidApp -> {
                    if (zones.first().id == "media") R.drawable.ic_music_note else R.drawable.ic_map
                }
                else -> R.drawable.ic_profiles
            }
            dockSceneIcon.setImageResource(iconRes)
        } else {
            val fractions = zones.map { it.fractionPercent }.ifEmpty { listOf(70, 30) }
            dockSceneIcon.setImageDrawable(SceneLayoutDrawable(fractions, color))
        }
    }

    fun setSelectedDockButton(anchor: View?) {
        listOf(dockBack, dockApps, dockScene, dockComand, dockQuickControls, dockVehicle, dockSystemShade).forEach {
            it.isSelected = (it === anchor)
        }
        selectionIndicator.select(anchor, activeMotionMode)
    }

    fun showOverlay(
        panel: View,
        selectedDockAnchor: View? = null,
        floatingCloseFromLeft: Boolean? = null,
        showCatalogControls: Boolean = false,
    ) {
        val previous = activeOverlay
        if (previous != null && previous !== panel) {
            previous.visibility = View.GONE
        }
        activeOverlay = panel
        overlayScrim.visibility = View.VISIBLE
        overlayScrim.alpha = 1f
        panel.visibility = View.VISIBLE
        panel.alpha = 1f
        panel.bringToFront()
        setSelectedDockButton(selectedDockAnchor)
        updateFloatingControls(panel, floatingCloseFromLeft, showCatalogControls)
        if (activeMotionMode != MotionMode.OFF) {
            motion.showPanel(panel, overlayScrim, selectedDockAnchor ?: panel, activeMotionMode)
        }
    }

    fun dismissOverlays() {
        activeOverlay?.visibility = View.GONE
        activeOverlay = null
        overlayScrim.visibility = View.GONE
        btnPanelFloatingClose.visibility = View.GONE
        catalogFloatingControls.visibility = View.GONE
        setSelectedDockButton(null)
    }

    fun updateFloatingControls(
        panel: View,
        floatingCloseFromLeft: Boolean?,
        showCatalogControls: Boolean,
    ) {
        btnPanelFloatingClose.visibility = if (floatingCloseFromLeft != null && !showCatalogControls) View.VISIBLE else View.GONE
        catalogFloatingControls.visibility = if (showCatalogControls) View.VISIBLE else View.GONE
        if (floatingCloseFromLeft != null && !showCatalogControls) {
            positionFloatingNextTo(btnPanelFloatingClose, panel, floatingCloseFromLeft)
            btnPanelFloatingClose.bringToFront()
        } else if (showCatalogControls) {
            positionFloatingNextTo(catalogFloatingControls, panel, fromLeft = false)
            catalogFloatingControls.bringToFront()
        }
    }

    private fun positionFloatingNextTo(floating: View, panel: View, fromLeft: Boolean) {
        val gap = 14f
        panel.post {
            if (panel.visibility != View.VISIBLE || panel.width == 0) return@post
            val targetX = if (fromLeft) {
                (panel.x - floating.width.coerceAtLeast(56) - gap).coerceAtLeast(12f)
            } else {
                panel.x + panel.width + gap
            }
            floating.x = targetX
            floating.y = panel.y.coerceAtLeast(8f)
        }
    }

    fun isOverlayVisible(): Boolean = activeOverlay != null && activeOverlay?.visibility == View.VISIBLE
}

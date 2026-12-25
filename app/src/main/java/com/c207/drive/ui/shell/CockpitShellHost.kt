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
    val container = FrameLayout(activity).apply {
        if (root.parent == null) addView(root, FrameLayout.LayoutParams(-1, -1))
    }
    var onOverlayChanged: ((View?) -> Unit)? = null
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
    private val dockUnderlay = android.graphics.drawable.GradientDrawable(
        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(0xFF111214.toInt(), 0xFF090A0C.toInt())
    )
    private var bootVeil: View? = null
    private var bootVeilDismissed = false
    private var bootSafetyRunnable: Runnable? = null
    private var bootSettleRunnable: Runnable? = null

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
        dockBack.setOnClickListener { motion.pulseAnchorTap(dockBack, activeMotionMode); callbacks.onBack() }
        dockBack.setOnLongClickListener {
            callbacks.onBackLongPress()
            true
        }
        dockApps.setOnClickListener { motion.pulseAnchorTap(dockApps, activeMotionMode); callbacks.onApps() }
        dockScene.setOnClickListener { motion.pulseAnchorTap(dockScene, activeMotionMode); callbacks.onScene() }
        dockComand.setOnClickListener { motion.pulseAnchorTap(dockComand, activeMotionMode); callbacks.onComand() }
        dockQuickControls.setOnClickListener { motion.pulseAnchorTap(dockQuickControls, activeMotionMode); callbacks.onQuickControls() }
        dockVehicle.setOnClickListener { motion.pulseAnchorTap(dockVehicle, activeMotionMode); callbacks.onVehicleCenter() }
        dockSystemShade.setOnClickListener { motion.pulseAnchorTap(dockSystemShade, activeMotionMode); callbacks.onSystemShade() }
        overlayScrim.setOnClickListener { callbacks.onScrimDismiss() }
        btnPanelFloatingClose.setOnClickListener { callbacks.onScrimDismiss() }
        btnCatalogFloatingClose.setOnClickListener { callbacks.onBack() }
        btnCatalogSearchToggle.setOnClickListener { callbacks.onCatalogSearchToggle() }
        btnDockPrev.setOnClickListener { callbacks.onMediaPrev() }
        btnDockPlayPause.setOnClickListener { callbacks.onMediaPlayPause() }
        btnDockNext.setOnClickListener { callbacks.onMediaNext() }
        dockMediaInfo.setOnClickListener { callbacks.onMediaOpen() }
        dockStatusCapsule.setOnClickListener { callbacks.onStatusCapsuleClick() }
        dockIdleClockBar.setOnClickListener { callbacks.onClockToggleSpeed() }
        tvDockClock.isClickable = false
        tvDockClock.isFocusable = false
        var clockShadeTriggered = false
        val clockDetector = android.view.GestureDetector(
            activity,
            object : android.view.GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: android.view.MotionEvent): Boolean {
                    clockShadeTriggered = false
                    return true
                }
                override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                    if (clockShadeTriggered) return false
                    return dockIdleClockBar.performClick()
                }
                override fun onScroll(
                    e1: android.view.MotionEvent?,
                    e2: android.view.MotionEvent,
                    dx: Float,
                    dy: Float
                ): Boolean {
                    val totalY = if (e1 != null) e2.y - e1.y else 0f
                    val totalX = if (e1 != null) e2.x - e1.x else 0f
                    if (!clockShadeTriggered && totalY > 30f && kotlin.math.abs(totalY) > kotlin.math.abs(totalX) * 1.15f) {
                        clockShadeTriggered = true
                        callbacks.onSystemShade()
                        return true
                    }
                    return false
                }
                override fun onFling(
                    e1: android.view.MotionEvent?,
                    e2: android.view.MotionEvent,
                    vx: Float,
                    vy: Float
                ): Boolean {
                    val totalY = if (e1 != null) e2.y - e1.y else 0f
                    val totalX = if (e1 != null) e2.x - e1.x else 0f
                    if (!clockShadeTriggered && totalY > 24f && kotlin.math.abs(totalY) > kotlin.math.abs(totalX) * 1.15f) {
                        clockShadeTriggered = true
                        callbacks.onSystemShade()
                        return true
                    }
                    return false
                }
            }
        )
        dockIdleClockBar.setOnTouchListener { _, ev -> clockDetector.onTouchEvent(ev) }
        motion.attachTactilePress(
            views = listOf(dockBack, dockApps, dockScene, dockComand, dockQuickControls, dockVehicle, dockSystemShade, btnDockPrev, btnDockPlayPause, btnDockNext),
            modeProvider = { activeMotionMode }
        )
        listOf(
            R.id.startMenuPanel to true,
            R.id.scenePickerPanel to false,
            R.id.settingsV3Panel to false,
            R.id.diagnosticsPanel to false
        ).forEach { (id, isCatalog) ->
            root.findViewById<View>(id)?.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (activeOverlay === v && v.visibility == View.VISIBLE) {
                    val floating = if (isCatalog) catalogFloatingControls else btnPanelFloatingClose
                    positionFloatingNextTo(floating, v, fromLeft = false)
                }
            }
        }
        root.findViewById<View>(R.id.quickControlsPanel)?.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            if (activeOverlay === v && v.visibility == View.VISIBLE) {
                positionFloatingNextTo(btnPanelFloatingClose, v, fromLeft = true)
            }
        }
        setContextSlot(ContextSlotMode.CLOCK)
        installCenterClockAlignment()
        installBootVeil(activity)
    }

    /**
     * Keeps `dockContextSlot` (clock / speed / media pill / status capsule) locked
     * to the exact horizontal center of `shellDock` (`x = width / 2`), matching the
     * symmetric champagne silk arc even when left/right button labels have different widths.
     */
    private fun installCenterClockAlignment() {
        val slot = root.findViewById<View>(R.id.dockContextSlot) ?: return
        val row = slot.parent as? View ?: return
        val align = {
            if (row.width > 0 && slot.width > 0) {
                val targetTx = (row.width / 2f) - (slot.left + slot.width / 2f)
                if (kotlin.math.abs(slot.translationX - targetTx) > 0.5f) {
                    slot.translationX = targetTx
                }
            }
        }
        row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> align() }
        slot.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> align() }
    }

    /**
     * Reuses `activity_boot_home.xml` seamlessly on top of the root shell so
     * Frame 1 never exposes raw XML before DataStore emits theme & active scene.
     */
    private fun installBootVeil(activity: Activity) {
        val rootFrame = container
        val veil = LayoutInflater.from(activity).inflate(R.layout.activity_boot_home, rootFrame, false).apply {
            isClickable = true
            isFocusable = true
            elevation = 64f
        }
        rootFrame.addView(
            veil,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        bootVeil = veil
        // Safety fallback so a stalled coroutine can never strand the splash forever.
        val safety = Runnable { dismissBootVeil(MotionMode.REDUCED) }
        bootSafetyRunnable = safety
        veil.postDelayed(safety, 2500L)
    }

    fun dismissBootVeil(mode: MotionMode = activeMotionMode) {
        if (bootVeilDismissed) return
        bootVeilDismissed = true
        val veil = bootVeil ?: return
        bootSafetyRunnable?.let(veil::removeCallbacks)
        bootSafetyRunnable = null
        val fadeMs = when (mode) {
            MotionMode.FULL -> 280L
            MotionMode.REDUCED -> 140L
            MotionMode.OFF -> 0L
        }
        val settleMs = if (fadeMs > 0L) 650L else 0L
        val parent = veil.parent as? ViewGroup
        val settle = Runnable {
            bootSettleRunnable = null
            if (fadeMs <= 0L) {
                veil.visibility = View.GONE
                parent?.removeView(veil)
                bootVeil = null
            } else {
                veil.animate().alpha(0f).setDuration(fadeMs).withEndAction {
                    veil.visibility = View.GONE
                    parent?.removeView(veil)
                    bootVeil = null
                }.start()
            }
        }
        bootSettleRunnable = settle
        veil.postDelayed(settle, settleMs)
    }

    fun release() {
        motion.cancelAll()
        bootVeil?.let { v ->
            bootSafetyRunnable?.let(v::removeCallbacks)
            bootSettleRunnable?.let(v::removeCallbacks)
            v.animate().cancel()
            (v.parent as? ViewGroup)?.removeView(v)
        }
        bootSafetyRunnable = null
        bootSettleRunnable = null
        bootVeil = null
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
        applyDockAlignment(lastIsModern)
    }

    private fun applyDockAlignment(modern: Boolean) {
        val lp = shellDock.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val hInset = if (modern) 14 else 0
        val tInset = if (modern) 14 else 0
        val targetH = if (modern) 98 else 112
        if (lp.leftMargin != hInset || lp.rightMargin != hInset || lp.topMargin != tInset || lp.height != targetH) {
            lp.setMargins(hInset, tInset, hInset, 0)
            lp.height = targetH
            shellDock.layoutParams = lp
        }
        val parent = shellDock.parent as? View ?: return
        if (modern) {
            parent.background = dockUnderlay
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
        applyDockAlignment(lastIsModern)
        selectionIndicator.configure(lastIsModern, activeAccentColor, motionMode)
        return activeAccentColor
    }

    fun setContextSlot(mode: ContextSlotMode) {
        currentContextSlot = mode
        dockIdleClockBar.visibility = if (mode == ContextSlotMode.CLOCK) View.VISIBLE else View.INVISIBLE
        dockMediaPill.visibility = if (mode == ContextSlotMode.MEDIA_PILL) View.VISIBLE else View.INVISIBLE
        dockStatusCapsule.visibility = if (mode == ContextSlotMode.STATUS_CAPSULE) View.VISIBLE else View.INVISIBLE
    }

    fun updateClock(text: String, stale: Boolean = false) {
        if (tvDockClock.text != text) tvDockClock.text = text
        tvDockClock.alpha = if (stale) 0.55f else 1f
    }

    private var renderedNetworkLabel: Int = 0

    fun updateNetworkBadgeFromContext(context: android.content.Context) {
        val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val (icon, label) = when {
            caps == null -> R.drawable.ic_dock_network to R.string.network_offline
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ->
                R.drawable.ic_dock_wifi to R.string.network_wifi
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ->
                R.drawable.ic_dock_cellular to R.string.network_cellular
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) ->
                R.drawable.ic_dock_network to R.string.network_ethernet
            else -> R.drawable.ic_dock_network to R.string.network_generic
        }
        if (renderedNetworkLabel == label) return
        renderedNetworkLabel = label
        dockSystemShadeIcon.setImageResource(icon)
        dockSystemShadeIcon.imageAlpha = if (caps == null) 128 else 255
        dockSystemShadeLabel.setText(label)
        dockSystemShade.contentDescription = context.getString(R.string.open_system_shade_with_network, context.getString(label))
    }

    private var lastDockPlaying: Boolean? = null
    private var lastDockCover: Bitmap? = null
    private var lastDockTitle: String? = null
    private var lastDockArtist: String? = null
    private var lastDockPackage: String? = null

    fun updateMediaPill(
        title: String,
        artist: String,
        isPlaying: Boolean,
        cover: Bitmap? = null,
        showDivider: Boolean = false,
        activePackage: String? = null,
        textDurationMs: Long = 1400L,
    ) {
        val prevCover = lastDockCover
        val prevPlaying = lastDockPlaying
        val prevPkg = lastDockPackage
        lastDockPackage = activePackage
        val mode = if (prevPlaying != null && currentContextSlot == ContextSlotMode.MEDIA_PILL) activeMotionMode else MotionMode.OFF
        if (lastDockTitle != title) motion.transitionMediaText(tvDockTrack, title, mode, textDurationMs)
        if (lastDockArtist != artist) motion.transitionMediaText(tvDockArtist, artist, mode, textDurationMs)
        lastDockTitle = title
        lastDockArtist = artist
        dockMediaDivider.visibility = if (showDivider && lastIsModern) View.VISIBLE else View.GONE

        if (prevPlaying != isPlaying) {
            lastDockPlaying = isPlaying
            val iconRes = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
            val flipMode = if (prevPlaying == null) MotionMode.OFF else activeMotionMode
            motion.flipIcon(btnDockPlayPause, ContextCompat.getDrawable(btnDockPlayPause.context, iconRes), flipMode)
            btnDockPlayPause.contentDescription = if (isPlaying) "Пауза" else "Воспроизвести"
        }

        // Hold old dock cover while metadata arrives without artwork for the same player.
        val artworkPending = prevCover != null && cover == null &&
            activePackage != null && activePackage == prevPkg
        if (!artworkPending && (prevCover !== cover || (prevCover == null && cover == null && prevPlaying == null))) {
            val oldDockCover = motion.artworkTarget(ivDockCover)
            lastDockCover = cover
            if (cover != null) {
                ivDockCover.setImageBitmap(cover)
            } else {
                ivDockCover.setImageResource(R.drawable.ic_music_note)
            }
            val dockMode = if (currentContextSlot == ContextSlotMode.MEDIA_PILL && prevCover != null && cover != null) {
                activeMotionMode
            } else MotionMode.OFF
            motion.transitionArtwork(ivDockCover, oldDockCover, dockMode, move = false)
        }
    }

    fun updateStatusCapsule(title: String, subtitle: String, showChevron: Boolean, dotColor: Int? = null) {
        tvContextTitle.text = title
        tvContextSubtitle.text = subtitle
        dockStatusChevron.visibility = if (showChevron) View.VISIBLE else View.GONE
        dotColor?.let { viewContextDot.background?.setTint(it) }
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
        showCatalogSearch: Boolean = showCatalogControls,
    ) {
        val previous = activeOverlay
        if (previous != null && previous !== panel) {
            previous.visibility = View.GONE
        }
        activeOverlay = panel
        onOverlayChanged?.invoke(panel)
        overlayScrim.visibility = View.VISIBLE
        overlayScrim.alpha = 1f
        panel.visibility = View.VISIBLE
        panel.alpha = 1f
        panel.bringToFront()
        setSelectedDockButton(selectedDockAnchor)
        updateFloatingControls(panel, floatingCloseFromLeft, showCatalogControls, showCatalogSearch)
        if (activeMotionMode != MotionMode.OFF) {
            motion.showPanel(panel, overlayScrim, selectedDockAnchor ?: panel, activeMotionMode)
        }
    }

    fun dismissOverlays() {
        activeOverlay?.visibility = View.GONE
        activeOverlay = null
        onOverlayChanged?.invoke(null)
        overlayScrim.visibility = View.GONE
        btnPanelFloatingClose.visibility = View.GONE
        catalogFloatingControls.visibility = View.GONE
        setSelectedDockButton(null)
    }

    fun updateFloatingControls(
        panel: View,
        floatingCloseFromLeft: Boolean?,
        showCatalogControls: Boolean,
        showCatalogSearch: Boolean = showCatalogControls,
    ) {
        btnPanelFloatingClose.visibility = if (floatingCloseFromLeft != null && !showCatalogControls) View.VISIBLE else View.GONE
        catalogFloatingControls.visibility = if (showCatalogControls) View.VISIBLE else View.GONE
        btnCatalogSearchToggle.visibility = if (showCatalogControls && showCatalogSearch) View.VISIBLE else View.GONE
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

package com.c207.drive.ui.shell

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.c207.drive.R
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.media.MediaUiState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.MotionChoreographer
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.MiniCockpitWidgetView
import com.c207.drive.ui.art.CarRenderView
import com.c207.drive.ui.climate.ClimateComposer
import com.c207.drive.ui.art.blurAlbumBackdrop
import com.c207.drive.ui.panels.GrandTouringMedia
import com.c207.drive.vehicle.VehicleStatus
import com.c207.drive.vehicle.domain.VehicleSignalSemantics
import kotlin.math.abs

/**
 * Owns the native workspace panels inside `workspaceLayer`:
 * - Navigation Standby (`view_navigation_standby.xml`)
 * - Media Companion (`view_media_companion.xml`)
 * - Zone 3 Mini Cockpit Card (`vehicleZoneCard` + `MiniCockpitWidgetView` + climate + C207 stage)
 */
class WorkspaceStageController(
    root: View,
    private val callbacks: Callbacks,
    private val motion: MotionChoreographer? = null,
) {
    interface Callbacks {
        fun onLaunchNavigatorInZone()
        fun onOpenNavigationZoneActions()
        fun onOpenMediaPlayer()
        fun onMediaPrev()
        fun onMediaPlayPause()
        fun onMediaNext()
        fun onMediaLike()
        fun onMediaDislike()
        fun onMediaSeekTo(progressFraction: Float)
        fun onOpenVehicleCenter()
        fun onOpenBoardJournalCurrent()
        fun onToggleFuelUnit() = Unit
    }

    val leftZonePlaceholder: View = root.findViewById(R.id.leftZonePlaceholder)
    private val btnLaunchNavigator: Button = root.findViewById(R.id.btnLaunchNavigator)
    private val btnNavigationZoneActions: Button = root.findViewById(R.id.btnNavigationZoneActions)

    val musicCompanionPanel: View = root.findViewById(R.id.musicCompanionPanel)
    private val coverFrame: View = root.findViewById(R.id.coverFrame)
    private val ivCover: ImageView = root.findViewById(R.id.ivCover)
    private val ivModernAlbum: ImageView = root.findViewById(R.id.ivModernAlbum)
    private val ivMediaPlaceholder: ImageView = root.findViewById(R.id.ivMediaPlaceholder)
    private val ivMediaBackgroundTexture: ImageView = root.findViewById(R.id.ivMediaBackgroundTexture)
    private val tvTitle: TextView = root.findViewById(R.id.tvTitle)
    private val tvArtist: TextView = root.findViewById(R.id.tvArtist)
    private val seekTrack: SeekBar = root.findViewById(R.id.seekTrack)
    private val tvElapsed: TextView = root.findViewById(R.id.tvElapsed)
    private val tvDuration: TextView = root.findViewById(R.id.tvDuration)
    private val btnPrev: ImageButton = root.findViewById(R.id.btnPrev)
    private val btnPlayPause: ImageButton = root.findViewById(R.id.btnPlayPause)
    private val btnNext: ImageButton = root.findViewById(R.id.btnNext)
    private val btnLike: ImageButton = root.findViewById(R.id.btnLike)
    private val btnDislike: ImageButton = root.findViewById(R.id.btnDislike)

    val vehicleZoneCard: View = root.findViewById(R.id.vehicleZoneCard)
    val miniCockpitWidget: MiniCockpitWidgetView = root.findViewById(R.id.miniCockpitWidget)
    private val tvZone3EmptyStatus: TextView = root.findViewById(R.id.tvZone3EmptyStatus)
    private val tvZone3Gear: TextView? = root.findViewById(R.id.tvZone3Gear)
    private val tvZone3Speed: TextView? = root.findViewById(R.id.tvZone3Speed)
    private val tvZone3Rpm: TextView? = root.findViewById(R.id.tvZone3Rpm)
    private val tvZone3Temps: TextView? = root.findViewById(R.id.tvZone3Temps)
    private val tvZone3Power: TextView? = root.findViewById(R.id.tvZone3Power)
    private val zone3ClimateContainer: View = root.findViewById(R.id.zone3ClimateContainer)
    private val tvZone3ClimL: TextView = root.findViewById(R.id.tvZone3ClimL)
    private val tvZone3ClimR: TextView = root.findViewById(R.id.tvZone3ClimR)
    private val tvZone3ClimStatus: TextView = root.findViewById(R.id.tvZone3ClimStatus)
    private val pbZone3ClimFan: ProgressBar = root.findViewById(R.id.pbZone3ClimFan)
    private val ivZone3Car: CarRenderView = root.findViewById(R.id.ivZone3Car)
    private val tvZone3TripFooter: TextView = root.findViewById(R.id.tvZone3TripFooter)

    private var userSeeking = false
    private val grandTouringMedia = GrandTouringMedia(root)
    private val mediaHandler = Handler(Looper.getMainLooper())
    private var activeAccentColor: Int = Color.parseColor("#E0BD87")
    private var renderedMedia: MediaUiState? = null
    private var deferredMedia: MediaUiState? = null
    private var lastLiveMedia: MediaUiState? = null
    private var lastLiveSettings: DriveSettings? = null
    private var backdropSource: Bitmap? = null
    private var backdropBlurred: Boolean = false
    private var softArtworkCache: Pair<Bitmap, Bitmap>? = null
    private var demoGeneration: Long = 0L
    private var demoActive: Boolean = false

    private val mediaCoverTimeout = Runnable {
        val pending = deferredMedia ?: return@Runnable
        deferredMedia = null
        val settings = lastLiveSettings ?: return@Runnable
        renderMediaInternal(pending, settings, pending.cover, instant = true)
    }

    init {
        btnLaunchNavigator.setOnClickListener { callbacks.onLaunchNavigatorInZone() }
        grandTouringMedia.applyTheme(modern = true, color = activeAccentColor)
        btnNavigationZoneActions.setOnClickListener { callbacks.onOpenNavigationZoneActions() }
        coverFrame.setOnClickListener { callbacks.onOpenMediaPlayer() }
        installMediaArtworkGestures()
        btnPrev.setOnClickListener { callbacks.onMediaPrev() }
        btnPlayPause.setOnClickListener { callbacks.onMediaPlayPause() }
        btnNext.setOnClickListener { callbacks.onMediaNext() }
        btnLike.setOnClickListener { callbacks.onMediaLike() }
        btnDislike.setOnClickListener { callbacks.onMediaDislike() }
        installMediaControlFocusRing()
        vehicleZoneCard.setOnClickListener { callbacks.onOpenVehicleCenter() }
        tvZone3TripFooter.setOnClickListener { callbacks.onOpenBoardJournalCurrent() }
        val toggleFuel = View.OnClickListener { callbacks.onToggleFuelUnit() }
        miniCockpitWidget.setOnClickListener(toggleFuel)
        root.findViewById<View>(R.id.tvZone3Power)?.apply {
            setOnClickListener(toggleFuel)
            (parent as? View)?.setOnClickListener(toggleFuel)
        }
        seekTrack.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) = Unit
            override fun onStartTrackingTouch(seekBar: SeekBar?) { userSeeking = true }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                userSeeking = false
                val bar = seekBar ?: return
                callbacks.onMediaSeekTo(bar.progress.toFloat() / bar.max.coerceAtLeast(1))
            }
        })
    }

    private fun installMediaControlFocusRing() {
        for (control in listOf(btnLike, btnPrev, btnPlayPause, btnNext, btnDislike)) {
            control.isFocusable = true
            control.isFocusableInTouchMode = false
            control.foreground = StateListDrawable().apply {
                addState(
                    intArrayOf(android.R.attr.state_focused, android.R.attr.state_window_focused),
                    GradientDrawable().apply {
                        setColor(Color.TRANSPARENT)
                        cornerRadius = 24f
                        setStroke(3, 0xFFD8B47A.toInt())
                    }
                )
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
        }
    }

    /**
     * Exact port of `8b17617` `musicArtworkGestures`:
     * - Double-tap opens Yandex Music (`coverFrame.performClick()`)
     * - Horizontal swipe (>= 48dp, dx >= 1.4*dy) skips Next/Prev track
     */
    private fun installMediaArtworkGestures() {
        val ctx = coverFrame.context
        val vc = ViewConfiguration.get(ctx)
        val touchSlop = vc.scaledTouchSlop
        val swipeDistance = 48f * ctx.resources.displayMetrics.density
        val doubleTapSlop = vc.scaledDoubleTapSlop
        val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var downX = 0f
        var downY = 0f
        var moved = false
        var multiplePointers = false
        var lastTapAt = -1L
        var tapX = 0f
        var tapY = 0f
        coverFrame.setOnTouchListener { view, event ->
            val dx = event.x - downX
            val dy = event.y - downY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    moved = false
                    multiplePointers = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    multiplePointers = true
                    lastTapAt = -1L
                }
                MotionEvent.ACTION_CANCEL -> lastTapAt = -1L
                MotionEvent.ACTION_MOVE -> moved = moved || abs(dx) > touchSlop || abs(dy) > touchSlop
                MotionEvent.ACTION_UP -> if (!multiplePointers) {
                    if (abs(dx) >= swipeDistance && abs(dx) >= abs(dy) * 1.4f) {
                        lastTapAt = -1L
                        if (dx < 0f) callbacks.onMediaNext() else callbacks.onMediaPrev()
                    } else if (!moved && abs(dx) <= touchSlop && abs(dy) <= touchSlop) {
                        val now = event.eventTime
                        if (now - event.downTime <= longPressTimeout) {
                            if (lastTapAt >= 0L && now - lastTapAt <= doubleTapTimeout &&
                                abs(event.x - tapX) <= doubleTapSlop && abs(event.y - tapY) <= doubleTapSlop
                            ) {
                                lastTapAt = -1L
                                view.performClick()
                            } else {
                                lastTapAt = now
                                tapX = event.x
                                tapY = event.y
                            }
                        } else {
                            lastTapAt = -1L
                        }
                    }
                }
            }
            true
        }
    }

    fun layoutForProfile(
        profile: WorkspaceProfile,
        layout: DisplayLayoutSnapshot,
        showNavStandby: Boolean,
        navAppLabel: String = "Yandex Navi",
        showMediaWidget: Boolean = true,
        mode: MotionMode = MotionMode.OFF,
    ) {
        val rects = layout.zoneRects(profile)
        val zonesById = profile.zones.associateBy { it.id }
        val topOffset = layout.effectiveInsetTop

        val panels = listOf(leftZonePlaceholder, musicCompanionPanel, vehicleZoneCard)
        val layoutMotion = motion?.layoutMotion
        val before = panels.associateWith { layoutMotion?.bounds(it) }
        val visible = mutableSetOf<View>()

        for (r in rects) {
            val spec = zonesById[r.zoneId] ?: continue
            val localTop = (r.top - topOffset).coerceAtLeast(0)
            when (spec.content) {
                is ContentSpec.AndroidApp -> {
                    if (spec.id == "media" && showMediaWidget) {
                        placeView(musicCompanionPanel, r.left, localTop, r.widthPx, r.heightPx)
                        grandTouringMedia.resize(r.widthPx)
                        visible += musicCompanionPanel
                    }
                    if (showNavStandby && spec.id == "nav") {
                        placeView(leftZonePlaceholder, r.left, localTop, r.widthPx, r.heightPx)
                        visible += leftZonePlaceholder
                        btnLaunchNavigator.text = btnLaunchNavigator.context.getString(
                            R.string.navigation_standby_open_app,
                            navAppLabel
                        )
                    }
                }
                is ContentSpec.MiniMedia -> {
                    if (showMediaWidget) {
                        placeView(musicCompanionPanel, r.left, localTop, r.widthPx, r.heightPx)
                        grandTouringMedia.resize(r.widthPx)
                        visible += musicCompanionPanel
                    }
                }
                is ContentSpec.VehicleWidget -> {
                    placeView(vehicleZoneCard, r.left, localTop, r.widthPx, r.heightPx)
                    visible += vehicleZoneCard
                }
                else -> Unit
            }
        }
        for (panel in panels) {
            if (panel in visible) {
                panel.visibility = View.VISIBLE
                layoutMotion?.move(panel, before[panel], mode, maxTranslationPx = 180f)
            } else if (motion != null) {
                motion.toggleNative(panel, false, mode)
            } else {
                panel.visibility = View.GONE
            }
        }
    }

    private fun placeView(view: View, left: Int, top: Int, width: Int, height: Int) {
        val lp = (view.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(width, height)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.leftMargin = left
        lp.topMargin = top
        lp.width = width.coerceAtLeast(1)
        lp.height = height.coerceAtLeast(1)
        view.layoutParams = lp
    }

    fun applyMediaTheme(modern: Boolean, accentColor: Int) {
        activeAccentColor = accentColor
        pbZone3ClimFan.progressTintList = ColorStateList.valueOf(accentColor)
        grandTouringMedia.applyTheme(modern, accentColor)
        renderedMedia?.let { st ->
            updateReactionButton(btnLike, st.likeSelected, "Нравится", "Уже нравится")
            updateReactionButton(btnDislike, st.dislikeSelected, "Не нравится", "Уже не нравится")
        }
    }

    fun renderMedia(state: MediaUiState, settings: DriveSettings, artwork: Bitmap? = state.cover) {
        val prevLive = lastLiveMedia
        lastLiveMedia = state
        lastLiveSettings = settings
        if (demoActive && (prevLive == null || prevLive.cover !== state.cover || prevLive.title != state.title ||
                prevLive.subtitle != state.subtitle || prevLive.activePackage != state.activePackage)
        ) {
            stopArtworkDemo()
        }
        if (demoActive) return
        renderMediaInternal(state, settings, artwork, instant = false)
    }

    private fun renderMediaInternal(state: MediaUiState, settings: DriveSettings, artwork: Bitmap?, instant: Boolean) {
        val previous = renderedMedia
        val effective = if (artwork !== state.cover) state.copy(cover = artwork) else state
        if (previous == effective) return
        if (!instant && artwork == null && previous?.cover != null &&
            effective.activePackage != null && effective.activePackage == previous.activePackage
        ) {
            val firstPending = deferredMedia == null
            deferredMedia = effective
            if (firstPending) mediaHandler.postDelayed(mediaCoverTimeout, 1600L)
            return
        }
        deferredMedia = null
        mediaHandler.removeCallbacks(mediaCoverTimeout)
        renderedMedia = effective

        val mode = settings.motionMode
        val artworkMode = if (instant) MotionMode.OFF else mode
        val textMode = if (previous == null) MotionMode.OFF else artworkMode
        val textDuration = settings.artworkTransitionMs.toLong().coerceIn(500L, 5000L)
        val nextTitle = effective.title.ifBlank { "Нет активного трека" }
        val nextSubtitle = effective.subtitle.ifBlank { "Откройте Яндекс Музыку" }
        if (previous == null || previous.title != effective.title) {
            if (motion != null) motion.transitionMediaText(tvTitle, nextTitle, textMode, textDuration)
            else tvTitle.text = nextTitle
        }
        if (previous == null || previous.subtitle != effective.subtitle) {
            if (motion != null) motion.transitionMediaText(tvArtist, nextSubtitle, textMode, textDuration)
            else tvArtist.text = nextSubtitle
        }

        if (previous == null || previous.cover !== artwork) {
            motion?.layoutMotion?.cancel(ivModernAlbum)
            val oldAlbum = motion?.artworkTarget(ivModernAlbum)
            val oldBackground = motion?.artworkTarget(ivCover)
            val interruptedBackdrop = if (motion != null && artworkMode == MotionMode.FULL &&
                !settings.blurMusicArtwork && !settings.showCenteredMusicArtwork && ivCover.isShown
            ) motion.backdropSnapshot(ivCover) else null
            val oldBackgroundBitmap = interruptedBackdrop ?: (oldBackground as? BitmapDrawable)?.bitmap

            ivModernAlbum.setImageBitmap(artwork)
            updateMediaArtworkPresentation(artwork, settings)

            val centered = ivModernAlbum.isShown
            if (artwork == null) softArtworkCache = null
            if (motion != null) {
                if (!centered && artworkMode == MotionMode.FULL && !settings.blurMusicArtwork &&
                    ivCover.isShown && oldBackgroundBitmap != null && artwork != null
                ) {
                    val oldSoft = softArtworkCache?.takeIf { it.first === oldBackgroundBitmap }?.second
                        ?: blurAlbumBackdrop(oldBackgroundBitmap)
                    val newSoft = blurAlbumBackdrop(artwork)
                    softArtworkCache = artwork to newSoft
                    motion.transitionBackdropArtwork(
                        ivCover, oldBackgroundBitmap, oldSoft, artwork, newSoft, artworkMode,
                        durationMs = textDuration
                    )
                } else {
                    val softFocus = if (artworkMode == MotionMode.FULL &&
                        ((centered && oldAlbum != null) ||
                            (!centered && ivCover.isShown && oldBackground != null && !settings.blurMusicArtwork))
                    ) artwork?.let(::blurAlbumBackdrop) else null
                    motion.transitionArtwork(ivModernAlbum, oldAlbum, artworkMode, move = true, softFocus = softFocus.takeIf { centered }, totalMs = textDuration)
                    motion.transitionArtwork(ivCover, oldBackground, artworkMode, move = false, softFocus = softFocus.takeUnless { centered }, totalMs = textDuration)
                }
            }
        }

        if (previous == null || previous.activePackage != effective.activePackage) {
            val enabled = effective.activePackage != null
            btnPlayPause.isEnabled = true
            btnPrev.isEnabled = enabled
            btnPrev.alpha = if (enabled) 1f else 0.38f
            btnNext.isEnabled = enabled
            btnNext.alpha = if (enabled) 1f else 0.38f
        }
        if (previous == null || previous.durationMs != effective.durationMs) {
            grandTouringMedia.updateDuration(effective.durationMs)
        }
        if (!userSeeking && (previous == null || previous.progressPermille != effective.progressPermille)) {
            seekTrack.progress = effective.progressPermille.coerceIn(0, 1000)
        }
        if (previous == null || previous.elapsedLabel != effective.elapsedLabel) tvElapsed.text = effective.elapsedLabel
        if (previous == null || previous.durationLabel != effective.durationLabel) tvDuration.text = effective.durationLabel
        if (previous == null || previous.isPlaying != effective.isPlaying) {
            val iconRes = if (effective.isPlaying) R.drawable.ic_pause else R.drawable.ic_play
            val flipMode = if (previous == null || instant) MotionMode.OFF else mode
            if (motion != null) {
                motion.flipIcon(btnPlayPause, ContextCompat.getDrawable(btnPlayPause.context, iconRes), flipMode)
            } else {
                btnPlayPause.setImageResource(iconRes)
            }
            btnPlayPause.contentDescription = if (effective.isPlaying) "Пауза" else "Воспроизвести"
        }
        if (previous == null || previous.hasLike != effective.hasLike) {
            if (motion != null && previous != null && !instant) {
                motion.animateVisibility(btnLike, effective.hasLike, mode)
            } else {
                btnLike.visibility = if (effective.hasLike) View.VISIBLE else View.GONE
            }
        }
        if (previous == null || previous.hasDislike != effective.hasDislike) {
            if (motion != null && previous != null && !instant) {
                motion.animateVisibility(btnDislike, effective.hasDislike, mode)
            } else {
                btnDislike.visibility = if (effective.hasDislike) View.VISIBLE else View.GONE
            }
        }
        if (previous == null || previous.likeSelected != effective.likeSelected || previous.hasLike != effective.hasLike) {
            updateReactionButton(btnLike, effective.likeSelected, "Нравится", "Уже нравится")
        }
        if (previous == null || previous.dislikeSelected != effective.dislikeSelected || previous.hasDislike != effective.hasDislike) {
            updateReactionButton(btnDislike, effective.dislikeSelected, "Не нравится", "Уже не нравится")
        }
    }

    private fun updateMediaArtworkPresentation(cover: Bitmap?, settings: DriveSettings) {
        val background = cover.takeIf { settings.musicArtworkBackground }
        val blurred = background != null && settings.blurMusicArtwork
        ivMediaBackgroundTexture.visibility = if (settings.musicBackgroundTexture) View.VISIBLE else View.GONE
        if (settings.musicBackgroundTexture) ivMediaBackgroundTexture.alpha = if (background != null) 0.32f else 1f
        if (backdropSource !== background || backdropBlurred != blurred) {
            backdropSource = background
            backdropBlurred = blurred
            motion?.forgetArtworkTransition(ivCover)
            ivCover.setImageBitmap(if (blurred && background != null) blurAlbumBackdrop(background) else background)
        }
        val showCenter = cover != null && settings.showCenteredMusicArtwork
        ivModernAlbum.visibility = if (showCenter) View.VISIBLE else View.GONE
        ivCover.visibility = if (background != null) View.VISIBLE else View.INVISIBLE
        ivMediaPlaceholder.visibility = if (background != null || showCenter) View.INVISIBLE else View.VISIBLE
        grandTouringMedia.centerArtwork(showCenter || ivMediaPlaceholder.visibility == View.VISIBLE)
        val backdropAlpha = if (showCenter) 0.38f else 1f
        if (abs(ivCover.alpha - backdropAlpha) > 0.01f) {
            ivCover.animate().cancel()
            ivCover.alpha = backdropAlpha
        }
    }

    private fun updateReactionButton(view: ImageButton, selected: Boolean, idleLabel: String, selectedLabel: String) {
        view.isSelected = selected
        view.alpha = if (selected) 1f else 0.62f
        view.imageTintList = if (selected) ColorStateList.valueOf(activeAccentColor) else null
        view.contentDescription = if (selected) selectedLabel else idleLabel
    }

    fun runArtworkMotionDemo(settings: DriveSettings) {
        stopArtworkDemo()
        val generation = ++demoGeneration
        mediaHandler.postDelayed({
            if (generation != demoGeneration) return@postDelayed
            if (!musicCompanionPanel.isShown) {
                Toast.makeText(musicCompanionPanel.context, "Откройте сцену с музыкальным виджетом", Toast.LENGTH_SHORT).show()
                return@postDelayed
            }
            fun demoCover(hue: Float): Bitmap {
                val size = 800
                val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                paint.shader = LinearGradient(
                    0f, 0f, size.toFloat(), size.toFloat(),
                    Color.HSVToColor(floatArrayOf(hue, 0.65f, 0.85f)),
                    Color.HSVToColor(floatArrayOf((hue + 70f) % 360f, 0.75f, 0.30f)),
                    Shader.TileMode.CLAMP
                )
                canvas.drawColor(Color.BLACK)
                canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
                paint.shader = null
                paint.color = 0xFFE9D9B6.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3f
                for (radius in 60..360 step 30) canvas.drawCircle(400f, 400f, radius.toFloat(), paint)
                paint.style = Paint.Style.FILL
                paint.textSize = 82f
                canvas.drawText("E COUPÉ", 190f, 420f, paint)
                return bitmap
            }
            demoActive = true
            val base = lastLiveMedia ?: MediaUiState()
            val first = base.copy(cover = demoCover(25f), title = "Демо · Amber", subtitle = "E Coupé", activePackage = base.activePackage ?: "ru.yandex.music")
            val second = base.copy(cover = demoCover(205f), title = "Демо · Blue", subtitle = "E Coupé", activePackage = base.activePackage ?: "ru.yandex.music")
            renderMediaInternal(first, settings, first.cover, instant = true)
            mediaHandler.postDelayed({
                if (generation == demoGeneration && demoActive && musicCompanionPanel.isShown) {
                    renderMediaInternal(second, settings, second.cover, instant = false)
                } else if (generation == demoGeneration) stopArtworkDemo()
            }, 350L)
            mediaHandler.postDelayed({
                if (generation == demoGeneration) stopArtworkDemo()
            }, 350L + settings.artworkTransitionMs + 900L)
        }, 380L)
    }

    fun stopArtworkDemo() {
        demoGeneration++
        if (!demoActive) return
        demoActive = false
        val settings = lastLiveSettings ?: return
        val live = lastLiveMedia ?: MediaUiState()
        renderMediaInternal(live, settings, live.cover, instant = true)
    }

    fun release() {
        demoGeneration++
        mediaHandler.removeCallbacksAndMessages(null)
    }

    fun renderVehicle(status: VehicleStatus, settings: DriveSettings) {
        val hasAny = status.speed != null || status.hasCarReadings || status.fuelLiters != null
        tvZone3EmptyStatus.visibility = if (hasAny) View.GONE else View.VISIBLE
        val fuelLiters = status.fuelLiters
        val fuelPct = status.fuelPercent ?: fuelLiters?.let { VehicleSignalSemantics.fuelPercentFromLiters(it) }
        tvZone3Gear?.text = status.gearLabel ?: "—"
        tvZone3Speed?.text = status.speed?.toString() ?: "—"
        tvZone3Rpm?.text = status.rpm?.toString() ?: "—"
        val temps = com.c207.drive.ui.TemperatureStripFormatter.values(
            status.coolantTempC, status.oilTempC, status.outsideTempC
        )
        tvZone3Temps?.apply {
            text = temps.joinToString("  /  ")
            alpha = if (status.outsideMuted && status.coolantTempC == null && status.oilTempC == null) 0.55f else 1f
            ((parent as? android.widget.LinearLayout)?.getChildAt(0) as? TextView)?.text =
                com.c207.drive.ui.TemperatureStripFormatter.header(
                    status.coolantTempC, status.oilTempC, status.outsideTempC
                )
        }
        val fuelText = if (settings.showFuelLiters) {
            fuelLiters?.let { "${it} л" } ?: fuelPct?.let { "$it%" }
        } else {
            fuelPct?.let { "$it%" } ?: fuelLiters?.let { "${it} л" }
        }
        val power = listOfNotNull(
            status.batteryVoltage?.let { "%.1f В".format(it) },
            fuelText,
            status.rangeKm?.let { com.c207.drive.ui.RangeFormatter.label(it, status.rangeKmIsEstimate) }
        )
        tvZone3Power?.apply {
            text = power.joinToString("  /  ")
            ((parent as? android.widget.LinearLayout)?.getChildAt(0) as? TextView)?.text = listOfNotNull(
                "АКБ".takeIf { status.batteryVoltage != null },
                (if (settings.showFuelLiters) "БАК (л)" else "БАК").takeIf { fuelPct != null || fuelLiters != null },
                "ЗАПАС".takeIf { status.rangeKm != null }
            ).joinToString(" / ")
        }
        miniCockpitWidget.updateState(
            MiniCockpitWidgetView.State(
                speedKmh = status.speed,
                rpm = status.rpm,
                gear = status.gearLabel ?: "—",
                coolantC = status.coolantTempC,
                outsideTempC = status.outsideTempC,
                batteryV = status.batteryVoltage,
                fuelPct = fuelPct,
                fuelLiters = fuelLiters,
                showFuelLiters = settings.showFuelLiters,
                rangeKm = status.rangeKm,
                rangeEstimated = status.rangeKmIsEstimate,
                isParked = status.gearLabel == "P" || status.parkGear == true,
                isFrost = (status.outsideTempC ?: 10f) <= 3f
            )
        )
        val climate = status.combinedClimate()
        zone3ClimateContainer.visibility = if (climate.available) View.VISIBLE else View.GONE
        if (climate.available) {
            tvZone3ClimL.text = ClimateComposer.tempLabel(climate.driverTemp)
            tvZone3ClimR.text = ClimateComposer.tempLabel(climate.passengerTemp)
            pbZone3ClimFan.progress = climate.fanLevel ?: 0
            tvZone3ClimStatus.text = listOf(climate.airflow(), climate.modes()).filter(String::isNotEmpty).joinToString(" · ")
        }
    }

    fun getZone3CarView(): CarRenderView = ivZone3Car
}

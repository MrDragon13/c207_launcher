package com.c207.drive.shell.v3

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import androidx.core.view.doOnPreDraw

/** Clones a drawable via its constant state, or returns null when it cannot be copied safely. */
internal fun cloneDrawable(drawable: android.graphics.drawable.Drawable): android.graphics.drawable.Drawable? =
    drawable.constantState?.newDrawable()?.mutate()

/**
 * 55Hz-aware semantic motion choreographer implementing docs/08_DESIGN_SYSTEM_AND_MOTION.md.
 * Eliminates abrupt pop-in/pop-out across startup, panels, capsules, sub-views, media art, and scene cards.
 */
class MotionChoreographer {
    var modernTheme: Boolean = false
    internal val layoutMotion = NativeLayoutMotion()
    private var editorTransitionRoot: android.view.ViewGroup? = null
    private val enter = PathInterpolator(0.16f, 1f, 0.30f, 1f)
    private val exit = PathInterpolator(0.40f, 0f, 1f, 1f)
    private val fastOutSlowIn = PathInterpolator(0.2f, 0f, 0f, 1f)
    // Symmetric ease-in-out for the play/pause coin flip: one continuous
    // angular velocity through the edge-on swap, no stop-start jerk.
    private val flipCurve = PathInterpolator(0.45f, 0f, 0.55f, 1f)
    private val flipAnimators = HashMap<android.widget.ImageView, android.animation.ValueAnimator>()
    private val trackedViews = LinkedHashSet<View>()
    private val visibilityTargets = HashMap<View, Int>()
    private val artworkViews = LinkedHashSet<View>()
    private val artworkTargets = HashMap<android.widget.ImageView, android.graphics.drawable.Drawable>()
    private val artworkCallbacks = HashMap<android.widget.ImageView, Runnable>()
    private class PendingMediaText(val text: CharSequence) {
        var reveal: Runnable? = null
    }
    private val textTargets = HashMap<android.widget.TextView, PendingMediaText>()
    private val backdropAnimators = HashMap<android.widget.ImageView, android.animation.ValueAnimator>()
    private val backdropTokens = HashMap<android.widget.ImageView, Long>()
    private var backdropToken = 0L

    fun animateCockpitEntrance(cards: List<View>, dock: View, mode: MotionMode) {
        if (mode == MotionMode.OFF) return
        val dur = if (mode == MotionMode.FULL) 260L else 120L
        cards.forEachIndexed { idx, card ->
            if (card.visibility != View.VISIBLE) return@forEachIndexed
            trackedViews.add(card)
            card.animate().cancel()
            card.alpha = 0f
            if (mode == MotionMode.FULL) {
                card.translationY = 18f
                card.scaleX = 0.985f
                card.scaleY = 0.985f
            }
            card.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay((idx * 45L))
                .setDuration(dur)
                .setInterpolator(fastOutSlowIn)
                .start()
        }
        trackedViews.add(dock)
        dock.animate().cancel()
        dock.alpha = 0f
        dock.translationY = if (mode == MotionMode.FULL) -24f else 0f
        dock.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(40L)
            .setDuration(dur)
            .setInterpolator(fastOutSlowIn)
            .start()
    }

    fun showPanel(panel: View, scrim: View, anchor: View, mode: MotionMode) {
        trackedViews.add(panel)
        trackedViews.add(scrim)
        panel.animate().cancel()
        scrim.animate().cancel()

        val dur = when (mode) {
            MotionMode.FULL -> if (modernTheme) 260L else 230L
            MotionMode.REDUCED -> 100L
            MotionMode.OFF -> 0L
        }

        if (scrim.visibility != View.VISIBLE || scrim.alpha < 0.99f) {
            scrim.visibility = View.VISIBLE
            if (dur > 0L) {
                if (scrim.alpha >= 0.99f) scrim.alpha = 0f
                scrim.animate().alpha(1f).setDuration(dur).setInterpolator(fastOutSlowIn).start()
            } else {
                scrim.alpha = 1f
            }
        }

        val entering = panel.visibility != View.VISIBLE
        panel.visibility = View.VISIBLE
        if ((!entering && panel.alpha >= 0.99f) || dur == 0L) {
            panel.alpha = 1f
            panel.scaleX = 1f
            panel.scaleY = 1f
            panel.translationY = 0f
            return
        }

        if (entering) panel.alpha = 0f
        if (mode == MotionMode.FULL) {
            panel.doOnPreDraw {
                val parent = panel.parent as? View ?: return@doOnPreDraw
                val screenPosition = IntArray(2)
                anchor.getLocationOnScreen(screenPosition)
                val anchorCenterX = screenPosition[0] + anchor.width * anchor.scaleX / 2f
                parent.getLocationOnScreen(screenPosition)
                val panelLeft = screenPosition[0] + panel.left - parent.scrollX
                panel.pivotX = (anchorCenterX - panelLeft).coerceIn(0f, panel.width.toFloat())
                panel.pivotY = 0f
            }
            if (entering) {
                panel.scaleX = 0.94f
                panel.scaleY = 0.94f
                panel.translationY = -18f
            }
            panel.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(if (modernTheme) enter else fastOutSlowIn)
                .start()
        } else {
            panel.scaleX = 1f
            panel.scaleY = 1f
            panel.translationY = 0f
            panel.animate()
                .alpha(1f)
                .setDuration(dur)
                .setInterpolator(fastOutSlowIn)
                .start()
        }
    }

    fun transitionOutPanel(panel: View, mode: MotionMode) {
        if (panel.visibility != View.VISIBLE) return
        trackedViews.add(panel)
        panel.animate().cancel()
        val dur = when (mode) {
            MotionMode.FULL -> if (modernTheme) 150L else 160L
            MotionMode.REDUCED -> 80L
            MotionMode.OFF -> 0L
        }
        if (dur == 0L) {
            panel.visibility = View.GONE
            panel.alpha = 1f
            return
        }
        panel.animate()
            .alpha(0f)
            .translationY(if (mode == MotionMode.FULL) -18f else 0f)
            .scaleX(if (mode == MotionMode.FULL) 0.94f else 1f)
            .scaleY(if (mode == MotionMode.FULL) 0.94f else 1f)
            .setDuration(dur)
            .setInterpolator(if (modernTheme) exit else fastOutSlowIn)
            .withEndAction {
                panel.visibility = View.GONE
                panel.alpha = 1f
                panel.scaleX = 1f
                panel.scaleY = 1f
                panel.translationY = 0f
            }
            .start()
    }

    fun hideAllPanels(panels: List<View>, scrim: View, mode: MotionMode, onEnd: (() -> Unit)? = null) {
        val dur = when (mode) {
            MotionMode.FULL -> if (modernTheme) 210L else 205L
            MotionMode.REDUCED -> 90L
            MotionMode.OFF -> 0L
        }

        for (p in panels) {
            if (p.visibility == View.VISIBLE) {
                trackedViews.add(p)
                p.animate().cancel()
                if (dur == 0L) {
                    p.visibility = View.GONE
                    p.alpha = 1f
                    p.translationY = 0f
                } else {
                    p.animate()
                        .alpha(0f)
                        .translationY(if (mode == MotionMode.FULL) -18f else 0f)
                        .scaleX(if (mode == MotionMode.FULL) 0.94f else 1f)
                        .scaleY(if (mode == MotionMode.FULL) 0.94f else 1f)
                        .setDuration(dur)
                        .setInterpolator(fastOutSlowIn)
                        .withEndAction {
                            p.visibility = View.GONE
                            p.alpha = 1f
                            p.translationY = 0f
                            p.scaleX = 1f
                            p.scaleY = 1f
                        }
                        .start()
                }
            }
        }

        if (scrim.visibility == View.VISIBLE) {
            trackedViews.add(scrim)
            scrim.animate().cancel()
            if (dur == 0L) {
                scrim.visibility = View.GONE
                scrim.alpha = 1f
                onEnd?.invoke()
            } else {
                scrim.animate()
                    .alpha(0f)
                    .setDuration(dur)
                    .setInterpolator(fastOutSlowIn)
                    .withEndAction {
                        scrim.visibility = View.GONE
                        scrim.alpha = 1f
                        onEnd?.invoke()
                    }
                    .start()
            }
        } else {
            onEnd?.invoke()
        }
    }

    fun crossFadeViews(hideView: View, showView: View, mode: MotionMode) {
        trackedViews.add(hideView)
        trackedViews.add(showView)
        hideView.animate().cancel()
        showView.animate().cancel()
        val dur = when (mode) {
            MotionMode.FULL -> 180L
            MotionMode.REDUCED -> 90L
            MotionMode.OFF -> 0L
        }
        if (dur == 0L) {
            hideView.visibility = View.GONE
            showView.visibility = View.VISIBLE
            showView.alpha = 1f
            return
        }
        if (hideView.visibility == View.VISIBLE) {
            hideView.animate()
                .alpha(0f)
                .setDuration(dur / 2)
                .setInterpolator(fastOutSlowIn)
                .withEndAction {
                    hideView.visibility = View.GONE
                    hideView.alpha = 1f
                }
                .start()
        } else {
            hideView.visibility = View.GONE
        }
        showView.visibility = View.VISIBLE
        showView.alpha = 0f
        showView.translationY = if (mode == MotionMode.FULL) 10f else 0f
        showView.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(dur / 3)
            .setDuration(dur)
            .setInterpolator(fastOutSlowIn)
            .start()
    }

    /** The small editor preview can animate real bounds; its labels retain their natural size. */
    fun animateEditorPreview(root: android.view.ViewGroup, cards: List<View>, mode: MotionMode) {
        android.transition.TransitionManager.endTransitions(root)
        if (mode == MotionMode.OFF || !root.isShown || !root.isLaidOut) return
        val bounds = android.transition.ChangeBounds().apply {
            duration = if (mode == MotionMode.FULL) 280L else 120L
            interpolator = fastOutSlowIn
        }
        val fade = android.transition.Fade().apply {
            duration = if (mode == MotionMode.FULL) 180L else 90L
        }
        cards.forEach {
            bounds.addTarget(it)
            fade.addTarget(it)
        }
        val transition = android.transition.TransitionSet().apply {
            ordering = android.transition.TransitionSet.ORDERING_TOGETHER
            addTransition(bounds)
            addTransition(fade)
        }
        editorTransitionRoot = root
        android.transition.TransitionManager.beginDelayedTransition(root, transition)
    }
    /** Both settings pages share a FrameLayout. Keep only the incoming page interactive. */
    fun switchPage(pages: List<View>, selected: View, mode: MotionMode) {
        if (selected.visibility == View.VISIBLE && visibilityTargets[selected] == View.VISIBLE) return
        val outgoing = pages.filter { it !== selected && it.visibility == View.VISIBLE }
            .maxByOrNull { it.alpha }
        val duration = when (mode) {
            MotionMode.FULL -> 220L
            MotionMode.REDUCED -> 100L
            MotionMode.OFF -> 0L
        }
        val animate = duration > 0 && outgoing != null && selected.parent is android.widget.FrameLayout && outgoing.isShown
        for (page in pages) {
            trackedViews += page
            val active = page === selected
            visibilityTargets[page] = if (active) View.VISIBLE else View.GONE
            page.animate().cancel()
            page.importantForAccessibility = if (active) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            (page as? android.view.ViewGroup)?.descendantFocusability = if (active)
                android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS else android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
            page.isClickable = active
            if (!active && (!animate || page !== outgoing)) {
                page.visibility = View.GONE
                page.alpha = 1f
                page.translationY = 0f
            }
        }
        val alreadyVisible = selected.visibility == View.VISIBLE
        selected.visibility = View.VISIBLE
        selected.bringToFront()
        if (!animate) {
            selected.alpha = 1f
            selected.translationY = 0f
            return
        }
        if (!alreadyVisible) {
            selected.alpha = 0f
            selected.translationY = if (mode == MotionMode.FULL) 6f else 0f
        }
        outgoing?.let { old ->
            old.animate().alpha(0f).setDuration(duration).setStartDelay(0L)
                .setInterpolator(fastOutSlowIn).withEndAction {
                    if (visibilityTargets[old] == View.GONE) {
                        old.visibility = View.GONE
                        old.alpha = 1f
                        old.translationY = 0f
                    }
                }.start()
        }
        selected.animate().alpha(1f).translationY(0f).setStartDelay(0L).setDuration(duration)
            .setInterpolator(fastOutSlowIn).start()
    }

    /** A lightweight reveal when new native content is already in its final position. */
    fun revealContent(view: View, mode: MotionMode, fullMs: Long = 160L) {
        if (!view.isShown) return
        trackedViews += view
        view.animate().cancel()
        if (mode == MotionMode.OFF) {
            view.alpha = 1f
            view.translationY = 0f
            return
        }
        view.alpha = 0.55f
        view.animate().alpha(1f).setStartDelay(0L)
            .setDuration(if (mode == MotionMode.FULL) fullMs else fullMs / 2)
            .setInterpolator(fastOutSlowIn).start()
    }

    /** Commit visibility immediately, leaving only a noninteractive fading copy on exit. */
    fun toggleNative(view: View, visible: Boolean, mode: MotionMode, fullMs: Long = 180L) {
        val target = if (visible) View.VISIBLE else View.GONE
        if (view.visibility == target) return
        if (visible) {
            view.visibility = target
            layoutMotion.move(view, null, mode, fullMs, resize = false)
        } else {
            layoutMotion.fadeRemoved(view, mode, fullMs)
            layoutMotion.cancel(view)
            view.visibility = target
        }
    }
    /** The new icon is always the authoritative target, including when a second change interrupts the fade. */
    fun transitionIcon(view: android.widget.ImageView, icon: android.graphics.drawable.Drawable?, mode: MotionMode) {
        val old = artworkTarget(view)
        forgetArtworkTransition(view)
        view.setImageDrawable(icon)
        if (icon == null || old == null || mode == MotionMode.OFF || !view.isShown) return
        val duration = if (mode == MotionMode.FULL) 160 else 80
        val oldClone = cloneDrawable(old) ?: return
        val iconClone = cloneDrawable(icon) ?: return
        val transition = android.graphics.drawable.TransitionDrawable(arrayOf(oldClone, iconClone)).apply {
            isCrossFadeEnabled = true
        }
        artworkTargets[view] = icon
        view.setImageDrawable(transition)
        transition.startTransition(duration)
        val completion = Runnable {
            artworkCallbacks.remove(view)
            if (artworkTargets[view] === icon && view.drawable === transition) {
                view.setImageDrawable(icon)
                artworkTargets.remove(view)
            }
        }
        artworkCallbacks[view] = completion
        view.postDelayed(completion, duration.toLong())
    }
    /**
     * Play/pause flip: the icon turns around the horizontal axis, swaps at the
     * edge-on frame and completes the turn - one coin flip instead of a crossfade.
     */
    fun flipIcon(view: android.widget.ImageView, icon: android.graphics.drawable.Drawable?, mode: MotionMode) {
        if (icon == null) {
            view.setImageDrawable(null)
            return
        }
        view.animate().cancel()
        flipAnimators.remove(view)?.cancel()
        view.rotationX = 0f
        forgetArtworkTransition(view)
        if (mode == MotionMode.OFF || !view.isShown) {
            view.setImageDrawable(icon)
            return
        }
        // One continuous 0->180 turn (440 ms in FULL, twice the old pace);
        // the icon swaps at the edge-on frame, where it is invisible.
        val total = if (mode == MotionMode.FULL) 440L else 220L
        var swapped = false
        val animator = android.animation.ValueAnimator.ofFloat(0f, 180f).apply {
            duration = total
            interpolator = flipCurve
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                if (!swapped && v >= 90f) {
                    swapped = true
                    view.setImageDrawable(icon)
                }
                view.rotationX = if (v < 90f) v else v - 180f
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(anim: android.animation.Animator) {
                    flipAnimators.remove(view)
                    view.rotationX = 0f
                }
                override fun onAnimationCancel(anim: android.animation.Animator) {
                    flipAnimators.remove(view)
                }
            })
        }
        flipAnimators[view] = animator
        animator.start()
    }

    fun animateVisibility(view: View, visible: Boolean, mode: MotionMode) {
        val targetVis = if (visible) View.VISIBLE else View.GONE
        val previous = visibilityTargets.put(view, targetVis)
        if (previous == targetVis || (previous == null && view.visibility == targetVis)) return
        trackedViews.add(view)
        view.animate().cancel()
        val dur = when (mode) {
            MotionMode.FULL -> 180L
            MotionMode.REDUCED -> 90L
            MotionMode.OFF -> 0L
        }
        if (dur == 0L) {
            view.visibility = targetVis
            view.alpha = 1f
            return
        }
        if (visible) {
            view.visibility = View.VISIBLE
            view.alpha = 0f
            view.animate().alpha(1f).setDuration(dur).setInterpolator(fastOutSlowIn).start()
        } else {
            view.animate()
                .alpha(0f)
                .setDuration(dur)
                .setInterpolator(fastOutSlowIn)
                .withEndAction {
                    view.visibility = View.GONE
                    view.alpha = 1f
                }
                .start()
        }
    }

    fun forgetArtworkTransition(view: android.widget.ImageView) {
        artworkCallbacks.remove(view)?.let(view::removeCallbacks)
        artworkTargets.remove(view)
        backdropTokens.remove(view)
        backdropAnimators.remove(view)?.cancel()
    }

    fun backdropSnapshot(view: android.widget.ImageView): android.graphics.Bitmap? =
        (view.drawable as? ArtworkTransitionDrawable)?.snapshot()

    fun artworkTarget(view: android.widget.ImageView): android.graphics.drawable.Drawable? =
        artworkTargets[view] ?: (view.drawable as? android.graphics.drawable.TransitionDrawable)?.getDrawable(1) ?: view.drawable

    /** Two pre-rendered artwork layers produce a soft focus transition without per-frame blur. */
    fun transitionArtwork(
        view: android.widget.ImageView,
        previous: android.graphics.drawable.Drawable?,
        mode: MotionMode,
        move: Boolean,
        softFocus: android.graphics.Bitmap? = null,
        totalMs: Long = 1000L
    ) {
        forgetArtworkTransition(view)
        view.animate().cancel()
        trackedViews += view
        artworkViews += view
        view.translationX = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        val current = view.drawable ?: return
        if (mode == MotionMode.OFF || previous == null || view.visibility != View.VISIBLE || !view.isShown) return
        val duration = if (mode == MotionMode.FULL) totalMs.coerceIn(500L, 5000L).toInt() else 140
        artworkTargets[view] = current
        fun fade(from: android.graphics.drawable.Drawable, to: android.graphics.drawable.Drawable, ms: Int, after: () -> Unit) {
            val fromClone = cloneDrawable(from)
            val toClone = cloneDrawable(to)
            if (fromClone == null || toClone == null) {
                view.setImageDrawable(to)
                after()
                return
            }
            val transition = android.graphics.drawable.TransitionDrawable(arrayOf(fromClone, toClone)).apply {
                isCrossFadeEnabled = false
            }
            view.setImageDrawable(transition)
            transition.startTransition(ms)
            val completion = Runnable {
                artworkCallbacks.remove(view)
                if (artworkTargets[view] === current && view.drawable === transition) after()
            }
            artworkCallbacks[view] = completion
            view.postDelayed(completion, ms.toLong())
        }

        fun finish() {
            view.setImageDrawable(current)
            artworkTargets.remove(view)
        }

        if (softFocus != null && mode == MotionMode.FULL) {
            val soft = android.graphics.drawable.BitmapDrawable(view.resources, softFocus)
            val softPhase = (duration * 0.35f).toInt()
            fade(previous, soft, softPhase) { fade(soft, current, duration - softPhase) { finish() } }
        } else {
            fade(previous, current, duration) { finish() }
        }
        if (move && mode == MotionMode.FULL) {
            view.translationX = 24f
            view.scaleX = 1.035f
            view.scaleY = 1.035f
            view.animate().translationX(0f).scaleX(1f).scaleY(1f)
                .setDuration(duration.toLong()).setInterpolator(enter).start()
        }
    }

    /**
     * Full-bleed backdrop choreography: one animator drives a four-layer drawable
     * (old sharp -> old soft -> new soft -> new sharp) instead of chained
     * TransitionDrawables. A newer cover change cancels the previous run.
     */
    fun transitionBackdropArtwork(
        view: android.widget.ImageView,
        oldSharp: android.graphics.Bitmap,
        oldSoft: android.graphics.Bitmap,
        newSharp: android.graphics.Bitmap,
        newSoft: android.graphics.Bitmap,
        mode: MotionMode,
        durationMs: Long = ArtworkTransitionTimeline.DURATION_MS
    ) {
        forgetArtworkTransition(view)
        view.animate().cancel()
        view.translationX = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        if (mode != MotionMode.FULL) {
            // REDUCED must still animate: a short crossfade, not an instant cut.
            transitionArtwork(view, android.graphics.drawable.BitmapDrawable(view.resources, oldSharp), mode, move = false)
            return
        }
        val token = ++backdropToken
        backdropTokens[view] = token
        artworkTargets[view] = android.graphics.drawable.BitmapDrawable(view.resources, newSharp)
        trackedViews += view
        artworkViews += view
        val drawable = ArtworkTransitionDrawable(oldSharp, oldSoft, newSharp, newSoft)
        view.setImageDrawable(drawable)
        val animator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                drawable.progressMs =
                    ((it.animatedValue as Float) * ArtworkTransitionTimeline.DURATION_MS).toLong()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (backdropTokens[view] == token && view.drawable === drawable) {
                        view.setImageBitmap(newSharp)
                        backdropTokens.remove(view)
                        backdropAnimators.remove(view)
                        artworkTargets.remove(view)
                    }
                }
            })
        }
        backdropAnimators[view] = animator
        animator.start()
    }

    /** Keep the labels synchronized with the change of artwork. */
    fun transitionMediaText(
        view: android.widget.TextView,
        text: CharSequence,
        mode: MotionMode,
        totalMs: Long = ArtworkTransitionTimeline.DURATION_MS
    ) {
        textTargets.remove(view)?.reveal?.let(view::removeCallbacks)
        view.animate().cancel()
        trackedViews += view
        if (mode == MotionMode.OFF || !view.isShown || view.text.isEmpty()) {
            view.text = text
            view.alpha = 1f
            return
        }
        val pending = PendingMediaText(text)
        textTargets[view] = pending
        // FULL mirrors the artwork choreography phases: out during A, swap,
        // hold through the middle of B, in during C, scaled to totalMs.
        val ratio = totalMs.toFloat() / ArtworkTransitionTimeline.DURATION_MS
        val fadeOut = if (mode == MotionMode.FULL) (ArtworkTransitionTimeline.PHASE_A_END_MS * ratio).toLong() else 60L
        val fadeIn = if (mode == MotionMode.FULL) ((ArtworkTransitionTimeline.DURATION_MS - ArtworkTransitionTimeline.PHASE_B_END_MS) * ratio).toLong() else 90L
        val holdAfterSwap = if (mode == MotionMode.FULL) ((ArtworkTransitionTimeline.PHASE_B_END_MS - ArtworkTransitionTimeline.PHASE_A_END_MS) * ratio).toLong() else 0L
        view.animate().alpha(0f).setDuration(fadeOut).setInterpolator(exit).withEndAction {
            if (textTargets[view] === pending) {
                view.text = text
                val reveal = Runnable {
                    if (textTargets[view] === pending) {
                        textTargets.remove(view)
                        view.animate().alpha(1f).setDuration(fadeIn).setInterpolator(enter).start()
                    }
                }
                pending.reveal = reveal
                view.postDelayed(reveal, holdAfterSwap)
            }
        }.start()
    }


    fun showMediaCapsule(
        capsule: View,
        backdrop: View,
        artwork: View,
        actions: View,
        mode: MotionMode
    ) {
        val wasHidden = capsule.visibility != View.VISIBLE
        showCapsule(capsule, if (mode == MotionMode.FULL) MotionMode.OFF else mode)
        trackedViews.add(backdrop)
        trackedViews.add(actions)
        backdrop.animate().cancel()
        actions.animate().cancel()
        actions.visibility = View.VISIBLE

        if (mode != MotionMode.FULL || backdrop.width <= 0 || artwork.width <= 0) {
            backdrop.scaleX = 1f
            backdrop.scaleY = 1f
            actions.alpha = 1f
            return
        }
        backdrop.pivotX = artwork.left + artwork.width / 2f
        backdrop.pivotY = artwork.top + artwork.height / 2f
        if (wasHidden) {
            backdrop.scaleX = (artwork.width + 20f) / backdrop.width
            backdrop.scaleY = (artwork.height + 12f) / backdrop.height.coerceAtLeast(1)
        }
        backdrop.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(210L)
            .setInterpolator(fastOutSlowIn)
            .start()
        actions.alpha = 0f
        actions.animate()
            .alpha(1f)
            .setStartDelay(45L)
            .setDuration(165L)
            .setInterpolator(fastOutSlowIn)
            .start()
    }

    fun hideMediaCapsule(
        capsule: View,
        backdrop: View,
        artwork: View,
        actions: View,
        mode: MotionMode,
        musicWindowConfirmed: Boolean
    ) {
        actions.animate().cancel()
        actions.visibility = View.INVISIBLE
        backdrop.animate().cancel()
        if (musicWindowConfirmed && mode == MotionMode.FULL && capsule.visibility == View.VISIBLE &&
            backdrop.width > 0 && artwork.width > 0
        ) {
            backdrop.pivotX = artwork.left + artwork.width / 2f
            backdrop.pivotY = artwork.top + artwork.height / 2f
            backdrop.animate()
                .scaleX((artwork.width + 20f) / backdrop.width)
                .scaleY((artwork.height + 12f) / backdrop.height.coerceAtLeast(1))
                .setDuration(180L)
                .setInterpolator(fastOutSlowIn)
                .start()
        }
        hideCapsule(capsule, mode)
    }

    fun showCapsule(capsule: View, mode: MotionMode) {
        trackedViews.add(capsule)
        capsule.animate().cancel()
        val dur = when (mode) {
            MotionMode.FULL -> 200L
            MotionMode.REDUCED -> 90L
            MotionMode.OFF -> 0L
        }
        val alreadyVisible = capsule.visibility == View.VISIBLE && capsule.alpha >= 0.99f
        capsule.visibility = View.VISIBLE
        if (alreadyVisible || dur == 0L) {
            capsule.alpha = 1f
            capsule.scaleX = 1f
            capsule.scaleY = 1f
            capsule.translationY = 0f
            capsule.translationX = 0f
            return
        }
        capsule.alpha = 0f

        capsule.scaleX = if (mode == MotionMode.FULL) 0.95f else 1f
        capsule.scaleY = if (mode == MotionMode.FULL) 0.95f else 1f
        capsule.animate()
            .alpha(1f)
            .translationX(0f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(dur)
            .setInterpolator(fastOutSlowIn)
            .start()
    }

    fun hideCapsule(capsule: View, mode: MotionMode) {
        if (capsule.visibility != View.VISIBLE) {
            capsule.visibility = View.INVISIBLE
            return
        }
        trackedViews.add(capsule)
        capsule.animate().cancel()
        val dur = when (mode) {
            MotionMode.FULL -> 180L
            MotionMode.REDUCED -> 80L
            MotionMode.OFF -> 0L
        }
        if (dur == 0L) {
            capsule.visibility = View.INVISIBLE
            capsule.alpha = 0f
            return
        }
        capsule.animate()
            .alpha(0f)

            .setDuration(dur)
            .setInterpolator(fastOutSlowIn)
            .withEndAction {
                capsule.visibility = View.INVISIBLE
                capsule.translationX = 0f
                capsule.translationY = 0f
                capsule.scaleX = 1f
                capsule.scaleY = 1f
            }
            .start()
    }

    fun pulseAnchorTap(anchor: View, mode: MotionMode) {
        if (mode != MotionMode.FULL) return
        trackedViews.add(anchor)
        anchor.animate().cancel()
        anchor.animate()
            .scaleX(0.95f)
            .scaleY(0.95f)
            .setDuration(75L)
            .setInterpolator(fastOutSlowIn)
            .withEndAction {
                anchor.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(110L)
                    .setInterpolator(fastOutSlowIn)
                    .start()
            }
            .start()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachTactilePress(views: List<View>, modeProvider: () -> MotionMode) {
        for (v in views) {
            trackedViews.add(v)
            var scaledForPress = false
            v.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (modeProvider() == MotionMode.FULL) {
                        scaledForPress = true
                        view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(70L).start()
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (scaledForPress) {
                        scaledForPress = false
                        if (modeProvider() == MotionMode.FULL) {
                            view.animate().scaleX(1f).scaleY(1f).setDuration(110L).setInterpolator(fastOutSlowIn).start()
                        } else {
                            view.animate().cancel()
                            view.scaleX = 1f
                            view.scaleY = 1f
                        }
                    }
                }
                false
            }
        }
    }

    fun cancelAll() {
        layoutMotion.cancelAll()
        editorTransitionRoot?.let(android.transition.TransitionManager::endTransitions)
        editorTransitionRoot = null
        val running = backdropAnimators.values.toList()
        backdropAnimators.clear()
        backdropTokens.clear()
        running.forEach { it.cancel() }
        artworkCallbacks.forEach { (view, callback) -> view.removeCallbacks(callback) }
        artworkCallbacks.clear()
        artworkTargets.forEach { (view, drawable) -> view.setImageDrawable(drawable) }
        artworkTargets.clear()
        textTargets.forEach { (view, pending) ->
            pending.reveal?.let(view::removeCallbacks)
            view.text = pending.text
        }
        textTargets.clear()
        for (v in trackedViews) {
            v.animate().cancel()
            if (v !in artworkViews) v.alpha = 1f
            v.scaleX = 1f
            v.scaleY = 1f
            v.translationY = 0f
            v.translationX = 0f
            visibilityTargets[v]?.let { v.visibility = it }
        }
    }
}

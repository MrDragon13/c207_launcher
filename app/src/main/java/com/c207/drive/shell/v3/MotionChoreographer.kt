package com.c207.drive.shell.v3

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator

/**
 * 55Hz-aware semantic motion choreographer implementing docs/08_DESIGN_SYSTEM_AND_MOTION.md.
 * Eliminates abrupt pop-in/pop-out across startup, panels, capsules, sub-views, media art, and scene cards.
 */
class MotionChoreographer {
    private val fastOutSlowIn = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val trackedViews = LinkedHashSet<View>()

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
        dock.translationY = if (mode == MotionMode.FULL) 28f else 0f
        dock.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(50L)
            .setDuration(dur)
            .setInterpolator(fastOutSlowIn)
            .start()
    }

    fun showPanel(panel: View, scrim: View, mode: MotionMode, pivotXFraction: Float = 0.5f) {
        trackedViews.add(panel)
        trackedViews.add(scrim)
        panel.animate().cancel()
        scrim.animate().cancel()

        val dur = when (mode) {
            MotionMode.FULL -> 230L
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

        val wasVisible = panel.visibility == View.VISIBLE && panel.alpha >= 0.99f
        panel.visibility = View.VISIBLE
        if (wasVisible || dur == 0L) {
            panel.alpha = 1f
            panel.scaleX = 1f
            panel.scaleY = 1f
            panel.translationY = 0f
            return
        }

        panel.alpha = 0f
        if (mode == MotionMode.FULL) {
            panel.post {
                panel.pivotX = panel.width * pivotXFraction
                panel.pivotY = panel.height.toFloat()
            }
            panel.scaleX = 0.94f
            panel.scaleY = 0.94f
            panel.translationY = 22f
            panel.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(fastOutSlowIn)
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
            MotionMode.FULL -> 160L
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
            .scaleX(if (mode == MotionMode.FULL) 0.96f else 1f)
            .scaleY(if (mode == MotionMode.FULL) 0.96f else 1f)
            .setDuration(dur)
            .setInterpolator(fastOutSlowIn)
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
            MotionMode.FULL -> 185L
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
                        .translationY(if (mode == MotionMode.FULL) 16f else 0f)
                        .scaleX(if (mode == MotionMode.FULL) 0.96f else 1f)
                        .scaleY(if (mode == MotionMode.FULL) 0.96f else 1f)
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

    fun animateVisibility(view: View, visible: Boolean, mode: MotionMode) {
        val targetVis = if (visible) View.VISIBLE else View.GONE
        if (view.visibility == targetVis) return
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

    fun animateMediaArtFade(view: View, mode: MotionMode) {
        if (mode == MotionMode.OFF || view.visibility != View.VISIBLE) return
        trackedViews.add(view)
        view.animate().cancel()
        view.alpha = 0.3f
        view.animate()
            .alpha(1f)
            .setDuration(if (mode == MotionMode.FULL) 220L else 100L)
            .setInterpolator(fastOutSlowIn)
            .start()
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
            return
        }
        capsule.alpha = 0f
        capsule.translationY = if (mode == MotionMode.FULL) 12f else 0f
        capsule.scaleX = if (mode == MotionMode.FULL) 0.95f else 1f
        capsule.scaleY = if (mode == MotionMode.FULL) 0.95f else 1f
        capsule.animate()
            .alpha(1f)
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
            MotionMode.FULL -> 160L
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
            .translationY(if (mode == MotionMode.FULL) 10f else 0f)
            .setDuration(dur)
            .setInterpolator(fastOutSlowIn)
            .withEndAction {
                capsule.visibility = View.INVISIBLE
                capsule.translationY = 0f
                capsule.scaleX = 1f
                capsule.scaleY = 1f
            }
            .start()
    }

    fun animateSceneZoneCards(cards: List<View>, mode: MotionMode) {
        val dur = when (mode) {
            MotionMode.FULL -> 280L
            MotionMode.REDUCED -> 110L
            MotionMode.OFF -> 0L
        }
        if (dur == 0L) return
        for (card in cards) {
            if (card.visibility != View.VISIBLE) continue
            trackedViews.add(card)
            card.animate().cancel()
            card.alpha = 0.45f
            if (mode == MotionMode.FULL) {
                card.scaleX = 0.975f
                card.scaleY = 0.975f
            }
            card.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(dur)
                .setInterpolator(fastOutSlowIn)
                .start()
        }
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
            v.setOnTouchListener { view, event ->
                if (modeProvider() == MotionMode.FULL) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(70L).start()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            view.animate().scaleX(1f).scaleY(1f).setDuration(110L).setInterpolator(fastOutSlowIn).start()
                    }
                }
                false
            }
        }
    }

    fun cancelAll() {
        for (v in trackedViews) {
            v.animate().cancel()
            v.alpha = 1f
            v.scaleX = 1f
            v.scaleY = 1f
            v.translationY = 0f
        }
    }
}

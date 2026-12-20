package com.c207.drive.shell.v3

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import androidx.core.view.OneShotPreDrawListener
import androidx.core.view.doOnPreDraw
import kotlin.math.abs
import kotlin.math.roundToInt

/** Animates only launcher-owned views after their actual layout has been committed. */
internal class NativeLayoutMotion {
    private val easing = PathInterpolator(0.2f, 0f, 0f, 1f)
    private class Run(val alpha: Float) {
        var preDraw: OneShotPreDrawListener? = null
        var animator: ValueAnimator? = null
        var detach: View.OnAttachStateChangeListener? = null
    }
    private data class Ghost(val parent: ViewGroup, val drawable: BitmapDrawable, val animator: ValueAnimator)
    private val runs = HashMap<View, Run>()
    private val ghosts = HashMap<View, Ghost>()

    fun bounds(view: View): RectF? {
        if (!view.isShown || view.width <= 0 || view.height <= 0) return null
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return RectF(location[0].toFloat(), location[1].toFloat(),
            location[0] + view.width * view.scaleX, location[1] + view.height * view.scaleY)
    }

    /** Interpolate the visual rectangle without changing layout or resizing a SurfaceView per frame. */
    fun move(
        view: View, before: RectF?, mode: MotionMode, fullMs: Long = 300L,
        resize: Boolean = true, maxTranslationPx: Float = Float.POSITIVE_INFINITY
    ) {
        val startingAlpha = if (before == null) 0f else view.alpha
        cancel(view)
        clearGhost(view)
        if (mode == MotionMode.OFF || !view.isAttachedToWindow || view.visibility != View.VISIBLE) return
        view.animate().cancel()
        val run = Run(1f)
        runs[view] = run
        val detach = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { cancel(v) }
        }
        run.detach = detach
        view.addOnAttachStateChangeListener(detach)
        run.preDraw = view.doOnPreDraw {
            if (runs[view] !== run) return@doOnPreDraw
            run.preDraw = null
            val after = bounds(view)
            if (after == null) {
                cancel(view)
                return@doOnPreDraw
            }
            val dx = (before?.let { it.left - after.left } ?: 0f).coerceIn(-maxTranslationPx, maxTranslationPx)
            val dy = (before?.let { it.top - after.top } ?: 0f).coerceIn(-maxTranslationPx, maxTranslationPx)
            val sx = if (before != null && resize) (before.width() / after.width()).coerceAtLeast(0.05f) else 1f
            val sy = if (before != null && resize) (before.height() / after.height()).coerceAtLeast(0.05f) else 1f
            if (before != null && abs(dx) < 1f && abs(dy) < 1f && abs(sx - 1f) < 0.005f &&
                abs(sy - 1f) < 0.005f && abs(startingAlpha - run.alpha) < 0.01f
            ) {
                cancel(view)
                return@doOnPreDraw
            }
            view.pivotX = 0f
            view.pivotY = 0f
            fun render(t: Float) {
                view.translationX = dx * (1f - t)
                view.translationY = dy * (1f - t)
                view.scaleX = sx + (1f - sx) * t
                view.scaleY = sy + (1f - sy) * t
                view.alpha = startingAlpha + (run.alpha - startingAlpha) * t
            }
            render(0f)
            run.animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = if (mode == MotionMode.FULL) fullMs else (fullMs / 2).coerceAtLeast(60L)
                interpolator = easing
                addUpdateListener { render(it.animatedValue as Float) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (runs[view] === run) finish(view, run)
                    }
                })
                start()
            }
        }
    }

    /** Keep a bounded, noninteractive image of a disappearing native element until its fade ends. */
    fun fadeRemoved(view: View, mode: MotionMode, fullMs: Long = 180L) {
        clearGhost(view)
        if (mode == MotionMode.OFF || !view.isShown) return
        val parent = view.parent as? ViewGroup ?: return
        val rect = bounds(view) ?: return
        val parentLocation = IntArray(2)
        parent.getLocationOnScreen(parentLocation)
        val factor = minOf(1f, 768f / maxOf(view.width, view.height))
        val bitmap = runCatching {
            Bitmap.createBitmap((view.width * factor).roundToInt().coerceAtLeast(1),
                (view.height * factor).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.scale(factor, factor)
                view.draw(canvas)
            }
        }.getOrNull() ?: return
        val drawable = BitmapDrawable(view.resources, bitmap).apply {
            setBounds((rect.left - parentLocation[0]).roundToInt(), (rect.top - parentLocation[1]).roundToInt(),
                (rect.right - parentLocation[0]).roundToInt(), (rect.bottom - parentLocation[1]).roundToInt())
            alpha = (view.alpha * 255f).roundToInt()
        }
        parent.overlay.add(drawable)
        val animator = ValueAnimator.ofInt(drawable.alpha, 0).apply {
            duration = if (mode == MotionMode.FULL) fullMs else (fullMs / 2).coerceAtLeast(60L)
            interpolator = easing
            addUpdateListener { drawable.alpha = it.animatedValue as Int }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (ghosts[view]?.animator === animation) {
                        ghosts.remove(view)
                        parent.overlay.remove(drawable)
                    }
                }
            })
        }
        ghosts[view] = Ghost(parent, drawable, animator)
        animator.start()
    }

    fun cancel(view: View) {
        val run = runs.remove(view) ?: return
        run.preDraw?.removeListener()
        run.animator?.cancel()
        reset(view, run)
    }

    private fun finish(view: View, run: Run) {
        runs.remove(view)
        reset(view, run)
    }

    private fun reset(view: View, run: Run) {
        run.detach?.let(view::removeOnAttachStateChangeListener)
        view.translationX = 0f
        view.translationY = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        view.resetPivot()
        view.alpha = run.alpha
    }

    fun discardRemovedCopy(view: View) = clearGhost(view)

    private fun clearGhost(view: View) {
        val ghost = ghosts.remove(view) ?: return
        ghost.animator.cancel()
        ghost.parent.overlay.remove(ghost.drawable)
    }

    fun cancelAll() {
        runs.keys.toList().forEach(::cancel)
        ghosts.keys.toList().forEach(::clearGhost)
    }
}

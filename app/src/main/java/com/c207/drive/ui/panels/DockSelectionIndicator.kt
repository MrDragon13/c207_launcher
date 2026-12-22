package com.c207.drive.ui.panels

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils
import com.c207.drive.shell.v3.MotionMode
import kotlin.math.roundToInt

/** A single illuminated underline travels between selected command-bar anchors. */
internal class DockSelectionIndicator(private val dock: ViewGroup) {
    private val marker = Marker()
    private val current = RectF()
    private var target: View? = null
    private var targetBounds: RectF? = null
    private var enabled = false
    private var mode = MotionMode.OFF
    private var opacity = 0f
    private var animation: ValueAnimator? = null
    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        updatePosition()
    }

    init {
        dock.overlay.add(marker)
        dock.addOnLayoutChangeListener(layoutListener)
    }

    fun configure(modern: Boolean, accent: Int, motion: MotionMode) {
        enabled = modern
        mode = motion
        marker.setAccent(accent)
        if (!enabled || mode == MotionMode.OFF) updatePosition(force = true)
        else dock.post { updatePosition() }
    }

    fun select(anchor: View?, motion: MotionMode) {
        mode = motion
        if (target !== anchor) {
            target?.removeOnLayoutChangeListener(layoutListener)
            target = anchor
            target?.addOnLayoutChangeListener(layoutListener)
            targetBounds = null
            updatePosition(force = true)
        } else if (mode == MotionMode.OFF) {
            updatePosition(force = true)
        }
    }

    private fun updatePosition(force: Boolean = false) {
        val anchor = target
        val destination = if (enabled && anchor != null && anchor.width > 0 && dock.width > 0) {
            val rect = Rect(0, 0, anchor.width, anchor.height)
            dock.offsetDescendantRectToMyCoords(anchor, rect)
            val halfWidth = minOf(82f, rect.width() * 0.37f)
            RectF(rect.exactCenterX() - halfWidth, rect.bottom - 10f,
                rect.exactCenterX() + halfWidth, rect.bottom - 1f)
        } else null
        if (!force && destination == targetBounds) return
        targetBounds = destination?.let(::RectF)
        animation?.cancel()
        animation = null
        if (destination != null && opacity < 0.01f) current.set(destination)
        val start = RectF(current)
        val end = destination ?: start
        val startOpacity = opacity
        val endOpacity = if (destination == null) 0f else 1f
        fun render(fraction: Float) {
            current.set(
                start.left + (end.left - start.left) * fraction,
                start.top + (end.top - start.top) * fraction,
                start.right + (end.right - start.right) * fraction,
                start.bottom + (end.bottom - start.bottom) * fraction
            )
            opacity = startOpacity + (endOpacity - startOpacity) * fraction
            marker.setBounds(current.left.roundToInt(), current.top.roundToInt(),
                current.right.roundToInt(), current.bottom.roundToInt())
            marker.alpha = (opacity * 255f).roundToInt()
        }
        if (!enabled || mode == MotionMode.OFF) {
            render(1f)
            return
        }
        animation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (mode == MotionMode.FULL) 200L else 100L
            interpolator = PathInterpolator(0.25f, 0f, 0.15f, 1f)
            addUpdateListener { render(it.animatedValue as Float) }
            start()
        }
    }

    fun release() {
        animation?.cancel()
        target?.removeOnLayoutChangeListener(layoutListener)
        dock.removeOnLayoutChangeListener(layoutListener)
        dock.overlay.remove(marker)
    }

    private class Marker : Drawable() {
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG)
        private var accent = 0

        fun setAccent(color: Int) {
            if (accent == color) return
            accent = color
            glow.shader = RadialGradient(0.5f, 0.5f, 0.5f,
                intArrayOf(ColorUtils.setAlphaComponent(color, 155), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP)
            line.shader = LinearGradient(0f, 0f, 1f, 0f,
                intArrayOf(Color.TRANSPARENT, ColorUtils.blendARGB(color, Color.WHITE, 0.42f), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP)
            invalidateSelf()
        }

        override fun draw(canvas: Canvas) {
            if (bounds.isEmpty || line.alpha == 0) return
            val save = canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width().toFloat(), bounds.height().toFloat())
            canvas.drawRect(0f, 0f, 1f, 1f, glow)
            canvas.drawRect(0f, 0.42f, 1f, 0.65f, line)
            canvas.restoreToCount(save)
        }

        override fun setAlpha(alpha: Int) {
            glow.alpha = alpha
            line.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            glow.colorFilter = colorFilter
            line.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}

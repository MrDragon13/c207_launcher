package com.c207.drive.ui.theme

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
import androidx.core.graphics.ColorUtils

/** Static optical finish for the media well and the raised control surface. */
internal class MediaGlassTrim(
    private val accent: Int,
    private val radius: Float,
    private val frame: Boolean
) : Drawable() {
    private val area = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var face: Shader? = null
    private var edge: Shader? = null
    private var reflection: Shader? = null
    private var opacity = 255

    override fun onBoundsChange(bounds: Rect) {
        area.set(bounds)
        if (bounds.width() < 4 || bounds.height() < 4) return
        area.inset(1f, 1f)
        val light = ColorUtils.blendARGB(accent, Color.WHITE, 0.57f)
        face = if (frame) null else LinearGradient(0f, area.top, 0f, area.bottom,
            intArrayOf(0xBC34302D.toInt(), 0xC61A1A1C.toInt(), 0xE5141416.toInt()),
            floatArrayOf(0f, 0.37f, 1f), Shader.TileMode.CLAMP)
        edge = LinearGradient(area.left, area.top, area.right, area.bottom, intArrayOf(
            ColorUtils.setAlphaComponent(light, if (frame) 237 else 128),
            ColorUtils.setAlphaComponent(accent, if (frame) 102 else 55),
            ColorUtils.setAlphaComponent(light, if (frame) 196 else 105)
        ), floatArrayOf(0f, 0.53f, 1f), Shader.TileMode.CLAMP)
        reflection = RadialGradient(area.left + area.width() * if (frame) 0.10f else 0.22f, area.top,
            minOf(if (frame) 100f else 155f, area.width() / 3f),
            intArrayOf(ColorUtils.setAlphaComponent(light, if (frame) 58 else 49), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        if (area.width() < 4 || area.height() < 4) return
        paint.alpha = opacity
        paint.style = Paint.Style.FILL
        face?.let {
            paint.shader = it
            canvas.drawRoundRect(area, radius, radius, paint)
        }
        paint.shader = reflection
        canvas.drawRoundRect(area, radius, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (frame) 2f else 1.5f
        paint.shader = edge
        canvas.drawRoundRect(area, radius, radius, paint)
        if (frame) {
            paint.shader = null
            paint.color = ColorUtils.setAlphaComponent(Color.BLACK, opacity / 2)
            paint.strokeWidth = 1f
            area.inset(3f, 3f)
            canvas.drawRoundRect(area, radius - 3f, radius - 3f, paint)
            area.inset(-3f, -3f)
        }
    }

    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** The soft halo stays inside the drawable. All gradients are allocated on bounds changes. */
internal class MediaMetalDial(
    private val accent: Int,
    private val strength: Float,
    private val focused: Boolean = false
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var x = 0f
    private var y = 0f
    private var radius = 0f
    private var halo: Shader? = null
    private var face: Shader? = null
    private var trim: Shader? = null
    private var opacity = 255

    override fun onBoundsChange(bounds: Rect) {
        x = bounds.exactCenterX()
        y = bounds.exactCenterY()
        radius = minOf(bounds.width(), bounds.height()) * 0.5f
        if (radius <= 0f) return
        val highlight = ColorUtils.blendARGB(accent, Color.WHITE, 0.62f)
        val base = ColorUtils.blendARGB(accent, Color.BLACK, (1f - strength) * 0.45f)
        val shadow = ColorUtils.blendARGB(base, 0xFF452C1F.toInt(), 0.48f)
        halo = RadialGradient(x, y, radius, intArrayOf(
            ColorUtils.setAlphaComponent(accent, if (focused) 144 else 97), Color.TRANSPARENT
        ), floatArrayOf(0.64f, 1f), Shader.TileMode.CLAMP)
        trim = LinearGradient(x, y - radius, x, y + radius,
            intArrayOf(highlight, shadow, highlight), null, Shader.TileMode.CLAMP)
        face = LinearGradient(x - radius * 0.48f, y - radius, x + radius * 0.64f, y + radius,
            intArrayOf(highlight, base, shadow, base, highlight),
            floatArrayOf(0f, 0.30f, 0.53f, 0.77f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        if (radius <= 0f) return
        paint.alpha = opacity
        paint.shader = halo
        canvas.drawCircle(x, y, radius, paint)
        val rim = radius * 0.87f
        paint.shader = trim
        canvas.drawCircle(x, y, rim, paint)
        paint.shader = face
        canvas.drawCircle(x, y, rim - 3f, paint)
        if (focused) {
            paint.shader = null
            paint.color = ColorUtils.setAlphaComponent(Color.WHITE, (opacity * 0.75f).toInt())
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            canvas.drawCircle(x, y, radius - 2f, paint)
            paint.style = Paint.Style.FILL
        }
    }

    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

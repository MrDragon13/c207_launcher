package com.c207.drive.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/** A translucent button face. Its material lets the panel beneath show through. */
internal class ControlGlass(
    private val material: Bitmap,
    private val accent: Int,
    private val radius: Float,
    private val emphasis: Float
) : Drawable() {
    private val body = RectF()
    private val contour = Path()
    private val source = Rect()
    private val materialOpacity = (0.46f + 0.23f * emphasis).coerceAtMost(0.79f)
    private val texture = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        alpha = (255 * materialOpacity).toInt()
    }
    private val haze = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = if (emphasis >= 1f) 2f else 1.25f
    }
    private var opacity = 255

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.width() < 2 || bounds.height() < 2) return
        body.set(bounds)
        body.inset(1f, 1f)
        val corner = minOf(radius, body.height() / 2f)
        contour.rewind()
        contour.addRoundRect(body, corner, corner, Path.Direction.CW)

        // Crop in source space so round buttons and wide footers share undistorted grain.
        val sampleWidth = (material.height.toFloat() * body.width() / body.height())
            .toInt().coerceIn(1, material.width)
        val sampleHeight = (material.width.toFloat() * body.height() / body.width())
            .toInt().coerceIn(1, material.height)
        val left = (material.width - sampleWidth) / 2
        val top = (material.height - sampleHeight) / 2
        source.set(left, top, left + sampleWidth, top + sampleHeight)

        haze.shader = LinearGradient(body.left, body.top, body.right, body.bottom,
            intArrayOf(ColorUtils.setAlphaComponent(accent, (104 * emphasis).toInt().coerceAtMost(150)),
                0x550B0E13, ColorUtils.setAlphaComponent(accent, (38 * emphasis).toInt())),
            floatArrayOf(0f, 0.56f, 1f), Shader.TileMode.CLAMP)
        val light = ColorUtils.blendARGB(accent, Color.WHITE, 0.38f)
        edge.shader = LinearGradient(body.left, body.top, body.right, body.bottom,
            intArrayOf(
                ColorUtils.setAlphaComponent(light, (116 + 108 * emphasis).toInt().coerceAtMost(255)),
                ColorUtils.setAlphaComponent(accent, (49 + 83 * emphasis).toInt().coerceAtMost(255)),
                ColorUtils.setAlphaComponent(light, (82 + 89 * emphasis).toInt().coerceAtMost(255))
            ), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipPath(contour)
        canvas.drawRect(body, haze)
        canvas.drawBitmap(material, source, body, texture)
        canvas.restoreToCount(save)
        canvas.drawPath(contour, edge)
    }

    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)
    override fun setAlpha(alpha: Int) {
        opacity = alpha
        texture.alpha = (alpha * materialOpacity).toInt()
        haze.alpha = alpha
        edge.alpha = alpha
    }
    override fun getAlpha(): Int = opacity
    override fun setColorFilter(colorFilter: ColorFilter?) { texture.colorFilter = colorFilter }
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

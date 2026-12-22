package com.c207.drive.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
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

/** A static, clipped material behind native content and focus states. */
internal class CockpitMaterial(
    private val texture: Bitmap,
    private val radius: Float,
    border: Int,
    band: Band = Band.FULL,
    private val shade: Int = 0,
    private val edgeHighlight: Int? = null
) : Drawable() {
    enum class Band { FULL, TOP, BOTTOM }

    private val source = when (band) {
        Band.FULL -> Rect(0, 0, texture.width, texture.height)
        Band.TOP -> Rect(0, 0, texture.width, texture.height / 2)
        Band.BOTTOM -> Rect(0, texture.height / 2, texture.width, texture.height)
    }
    private val texturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = border
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val shape = Path()

    override fun onBoundsChange(bounds: Rect) {
        shape.rewind()
        val rim = RectF(bounds)
        rim.inset(1f, 1f)
        shape.addRoundRect(rim, radius, radius, Path.Direction.CW)
        if (edgeHighlight != null && bounds.width() > 0 && bounds.height() > 0) {
            edge.shader = LinearGradient(
                bounds.right.toFloat(), bounds.top.toFloat(), bounds.left.toFloat(), bounds.bottom.toFloat(),
                intArrayOf(edgeHighlight, 0xFFC5C3C4.toInt(), 0xFF585B61.toInt()), null, Shader.TileMode.CLAMP
            )
        }
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.clipPath(shape)
        canvas.drawBitmap(texture, source, bounds, texturePaint)
        if (shade != 0) canvas.drawColor(shade)
        canvas.drawPath(shape, edge)
        canvas.restoreToCount(save)
    }

    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)
    override fun setAlpha(alpha: Int) { texturePaint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { texturePaint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

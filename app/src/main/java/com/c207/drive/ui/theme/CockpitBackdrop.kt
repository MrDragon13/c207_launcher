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

/** Static illumination in cockpit-owned workspace, below freeform windows. */
internal class CockpitBackdrop(
    private val dark: Int,
    private val light: Int,
    private val highlight: Int,
    private val border: Int = 0,
    private val texture: Bitmap? = null,
    private val textureOpacity: Float = 1f
) : Drawable() {
    private val wash = Paint()
    private val texturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ribbon = Path()
    private val outline = Path()
    private val area = RectF()
    private val trim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = border
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val glowWidths = floatArrayOf(0.094f, 0.058f, 0.032f, 0.015f, 0.003f)
    private val glowAlphas = intArrayOf(5, 8, 12, 18, 34)

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        wash.shader = LinearGradient(0f, 0f, w * 0.62f, h,
            intArrayOf(dark, light, dark), floatArrayOf(0f, 0.72f, 1f), Shader.TileMode.CLAMP)
        edge.shader = LinearGradient(0f, 0f, w, 0f,
            intArrayOf(Color.TRANSPARENT, highlight, Color.TRANSPARENT),
            floatArrayOf(0.05f, 0.76f, 1f), Shader.TileMode.CLAMP)
        area.set(0f, 0f, w, h)
        outline.rewind()
        outline.addRoundRect(area, 24f, 24f, Path.Direction.CW)
        ribbon.rewind()
        ribbon.moveTo(-w * 0.08f, h * 0.9f)
        ribbon.cubicTo(w * 0.27f, h * 0.27f, w * 0.56f, h * 0.97f, w * 1.04f, h * 0.25f)
    }

    override fun getOutline(outline: Outline) {
        if (border == 0) outline.setRect(bounds) else outline.setRoundRect(bounds, 24f)
    }

    override fun draw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        if (border != 0) canvas.clipPath(outline)
        if (texture != null) {
            if (textureOpacity < 1f) canvas.drawRect(area, wash)
            texturePaint.alpha = (wash.alpha * textureOpacity).toInt()
            canvas.drawBitmap(texture, null, area, texturePaint)
        } else {
            canvas.drawRect(area, wash)
            for (i in glowWidths.indices) {
                edge.strokeWidth = glowWidths[i] * bounds.height()
                edge.alpha = glowAlphas[i]
                canvas.drawPath(ribbon, edge)
            }
        }
        if (border != 0) canvas.drawPath(outline, trim)
        canvas.restoreToCount(saved)
    }

    override fun setAlpha(alpha: Int) { wash.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) {
        wash.colorFilter = colorFilter
        texturePaint.colorFilter = colorFilter
    }
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

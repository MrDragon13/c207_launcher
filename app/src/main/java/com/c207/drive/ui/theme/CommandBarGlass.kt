package com.c207.drive.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils

/** Decorative glass surface. The navigation and adaptive center remain independent views. */
internal class CommandBarGlass(private val material: Bitmap, private val accent: Int) : Drawable() {
    private val materialCrop = Rect(0, 0, material.width, (material.height * 0.75f).toInt())
    private val shape = Path()
    private val arc = Path()
    private val reflectedArc = Path()
    private val area = RectF()
    private val glass = Paint(Paint.FILTER_BITMAP_FLAG)
    private val illumination = Paint(Paint.ANTI_ALIAS_FLAG)
    private val upperReflection = Paint()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val reflectedEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = ColorUtils.setAlphaComponent(accent, 36)
    }
    private val topEdge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomEdge = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onBoundsChange(bounds: Rect) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0 || h <= 0) return
        area.set(0f, 0f, w, h)
        shape.rewind()
        shape.addRoundRect(1f, 1f, w - 1f, h - 1f, 24f, 24f, Path.Direction.CW)
        bowl(arc, w, h, 0.286f, 0.91f)
        bowl(reflectedArc, w, h, 0.315f, 0.86f)
        val light = ColorUtils.blendARGB(accent, Color.WHITE, 0.46f)
        illumination.shader = RadialGradient(0f, 0f, 1f,
            intArrayOf(ColorUtils.setAlphaComponent(accent, 135),
                ColorUtils.setAlphaComponent(accent, 47), Color.TRANSPARENT),
            floatArrayOf(0f, 0.31f, 1f), Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(w * 0.23f, h * 0.74f)
                postTranslate(w / 2f, h * 1.06f)
            })
        }
        upperReflection.shader = LinearGradient(0f, 0f, 0f, h * 0.56f,
            intArrayOf(0x30D8DFEA, 0x0CC3CAD6, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        edge.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(
            ColorUtils.setAlphaComponent(accent, 96), ColorUtils.setAlphaComponent(light, 55),
            light, ColorUtils.setAlphaComponent(light, 55), ColorUtils.setAlphaComponent(accent, 96)
        ), floatArrayOf(0f, 0.27f, 0.5f, 0.73f, 1f), Shader.TileMode.CLAMP)
        topEdge.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(
            accent, ColorUtils.setAlphaComponent(light, 95), light,
            ColorUtils.setAlphaComponent(light, 95), accent
        ), floatArrayOf(0f, 0.20f, 0.5f, 0.80f, 1f), Shader.TileMode.CLAMP)
        bottomEdge.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(
            Color.TRANSPARENT, ColorUtils.setAlphaComponent(accent, 125), light,
            ColorUtils.setAlphaComponent(accent, 125), Color.TRANSPARENT
        ), floatArrayOf(0f, 0.10f, 0.5f, 0.90f, 1f), Shader.TileMode.CLAMP)
    }

    private fun bowl(path: Path, w: Float, h: Float, start: Float, depth: Float) {
        path.rewind()
        path.moveTo(w * start, h * 0.06f)
        path.cubicTo(w * (start + 0.066f), h * 0.035f, w * 0.335f, h * depth, w * 0.45f, h * depth)
        path.lineTo(w * 0.55f, h * depth)
        path.cubicTo(w * 0.665f, h * depth, w * (0.934f - start), h * 0.035f, w * (1f - start), h * 0.06f)
    }

    override fun draw(canvas: Canvas) {
        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.clipPath(shape)
        canvas.drawBitmap(material, materialCrop, area, glass)
        canvas.drawRect(area, upperReflection)
        canvas.drawRect(area, illumination)
        edge.strokeWidth = 1.65f
        canvas.drawPath(shape, edge)
        canvas.drawPath(reflectedArc, reflectedEdge)
        canvas.drawPath(arc, edge)
        canvas.drawRect(0f, 1f, area.right, 3f, topEdge)
        canvas.drawRect(area.right * 0.015f, area.bottom - 3f, area.right * 0.985f, area.bottom - 1f, bottomEdge)
        canvas.restoreToCount(save)
    }

    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, 24f)
    override fun setAlpha(alpha: Int) { glass.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { glass.colorFilter = colorFilter }
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

package com.c207.drive

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.widget.ImageView

/** Blends the baked backgrounds of the car renders into the panel hosting them. */
class CarRenderView(context: Context, attrs: AttributeSet?) : ImageView(context, attrs) {
    private val imageBounds = RectF()
    private val maskBounds = RectF()
    private val maskPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private var horizontalMask: Shader? = null
    private var verticalMask: Shader? = null
    private val classicArtwork = drawable
    private var modernArtwork: Int? = null

    fun setModernArtwork(resource: Int?) {
        if (modernArtwork == resource) return
        modernArtwork = resource
        if (resource == null) setImageDrawable(classicArtwork) else setImageResource(resource)
    }

    override fun onDraw(canvas: Canvas) {
        if (modernArtwork != null) {
            super.onDraw(canvas)
            return
        }
        val image = drawable ?: return
        imageBounds.set(image.bounds)
        imageMatrix.mapRect(imageBounds)
        imageBounds.offset(paddingLeft.toFloat(), paddingTop.toFloat())
        if (imageBounds.isEmpty) return
        if (imageBounds != maskBounds) {
            maskBounds.set(imageBounds)
            val colors = intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT)
            horizontalMask = LinearGradient(
                imageBounds.left, 0f, imageBounds.right, 0f,
                colors, floatArrayOf(0f, 0.05f, 0.95f, 1f), Shader.TileMode.CLAMP
            )
            verticalMask = LinearGradient(
                0f, imageBounds.top, 0f, imageBounds.bottom,
                colors, floatArrayOf(0f, 0.10f, 0.90f, 1f), Shader.TileMode.CLAMP
            )
        }
        val layer = canvas.saveLayer(imageBounds, null)
        super.onDraw(canvas)
        maskPaint.shader = horizontalMask
        canvas.drawRect(imageBounds, maskPaint)
        maskPaint.shader = verticalMask
        canvas.drawRect(imageBounds, maskPaint)
        canvas.restoreToCount(layer)
    }
}

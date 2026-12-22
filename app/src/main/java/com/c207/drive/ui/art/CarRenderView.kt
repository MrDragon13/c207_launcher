package com.c207.drive.ui.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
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
    private var artwork: Bitmap? = null
    private var previousArtwork: Bitmap? = null
    private var fadeStart = 0L
    private var fadeDuration = 0L
    private val artRect = RectF()
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val addMode = PorterDuffXfermode(PorterDuff.Mode.ADD)

    fun setVehicleArtwork(bitmap: Bitmap, duration: Long = 0) {
        if (artwork === bitmap) return
        previousArtwork = artwork?.takeIf { duration > 0 && isShown && modernArtwork != null }
        artwork = bitmap
        fadeStart = SystemClock.uptimeMillis()
        fadeDuration = duration
        invalidate()
    }

    private fun drawArtwork(canvas: Canvas, image: Bitmap) {
        val availableWidth = width - paddingLeft - paddingRight
        val availableHeight = height - paddingTop - paddingBottom
        if (availableWidth <= 0 || availableHeight <= 0) return
        val scale = minOf(availableWidth.toFloat() / image.width, availableHeight.toFloat() / image.height)
        val left = paddingLeft + (availableWidth - image.width * scale) / 2f
        val top = paddingTop + (availableHeight - image.height * scale) / 2f
        artRect.set(left, top, left + image.width * scale, top + image.height * scale)
        val old = previousArtwork
        val elapsed = SystemClock.uptimeMillis() - fadeStart
        if (old == null || fadeDuration <= 0 || elapsed >= fadeDuration || !isShown) {
            previousArtwork = null
            artPaint.alpha = 255
            canvas.drawBitmap(image, null, artRect, artPaint)
            return
        }
        val fraction = (elapsed.toFloat() / fadeDuration).coerceIn(0f, 1f)
        val alpha = (fraction * 255).toInt()
        val layer = canvas.saveLayer(artRect, null)
        artPaint.alpha = 255 - alpha
        canvas.drawBitmap(old, null, artRect, artPaint)
        artPaint.alpha = alpha
        artPaint.xfermode = addMode
        canvas.drawBitmap(image, null, artRect, artPaint)
        artPaint.xfermode = null
        artPaint.alpha = 255
        canvas.restoreToCount(layer)
        postInvalidateOnAnimation()
    }

    fun setModernArtwork(resource: Int?) {
        if (modernArtwork == resource) return
        modernArtwork = resource
        if (resource == null) setImageDrawable(classicArtwork) else setImageResource(resource)
    }

    override fun onDraw(canvas: Canvas) {
        if (modernArtwork != null) {
            val composed = artwork
            if (composed == null) super.onDraw(canvas) else drawArtwork(canvas, composed)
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

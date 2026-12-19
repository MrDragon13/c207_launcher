package com.c207.drive.shell.v3

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import kotlin.math.max
import kotlin.math.roundToInt

/** One sampled moment of the 1s backdrop artwork transition. */
internal data class ArtworkFrame(
    val scaleOld: Float,
    val alphaOldSharp: Float,
    val alphaOldSoft: Float,
    val alphaNewSoft: Float,
    val alphaNewSharp: Float,
    val scaleNew: Float
)

/**
 * 1000 ms Modern Living Cockpit choreography for the full-bleed backdrop cover:
 * 0-300  old cover scales to 105% and loses sharpness, text fades out;
 * 300-650 blurred old and new crossfade (the colour mood turns over);
 * 650-1000 the new cover regains sharpness and the scale returns to 100%.
 * Pure math so it is unit-testable without Android.
 */
internal object ArtworkTransitionTimeline {
    // 1000 ms read as a blink on the real display; the owner asked for a longer,
    // visible choreography. Phase ratios stay the same.
    const val DURATION_MS = 1400L
    const val PHASE_A_END_MS = 400L
    const val PHASE_B_END_MS = 900L
    private const val SCALE_PEAK = 1.08f

    private fun clamp01(v: Float) = v.coerceIn(0f, 1f)
    private fun smoothstep(t: Float) = t * t * (3f - 2f * t)
    private fun easeOutCubic(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t)
    private fun easeInOutCubic(t: Float) =
        if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f) * (-2f * t + 2f) * (-2f * t + 2f) / 2f

    fun frameAt(tMs: Long): ArtworkFrame {
        val t = tMs.coerceIn(0L, DURATION_MS).toFloat()
        val phaseA = PHASE_A_END_MS.toFloat()
        val phaseB = (PHASE_B_END_MS - PHASE_A_END_MS).toFloat()
        val phaseC = (DURATION_MS - PHASE_B_END_MS).toFloat()
        val a = smoothstep(clamp01(t / phaseA))
        val m = smoothstep(clamp01((t - phaseA) / phaseB))
        val n = smoothstep(clamp01((t - PHASE_B_END_MS) / phaseC))
        val scaleOld = 1f + (SCALE_PEAK - 1f) * easeOutCubic(clamp01(t / phaseA))
        val scaleNew = SCALE_PEAK - (SCALE_PEAK - 1f) * easeInOutCubic(clamp01((t - PHASE_B_END_MS) / phaseC))
        return ArtworkFrame(
            scaleOld = scaleOld,
            // Layer alphas always sum to 1: no dark or flashing frames.
            alphaOldSharp = (1f - a) * (1f - m),
            alphaOldSoft = a * (1f - m),
            alphaNewSoft = m * (1f - n),
            alphaNewSharp = n,
            scaleNew = scaleNew
        )
    }
}

/**
 * Draws four pre-rendered artwork layers according to [ArtworkTransitionTimeline].
 * Replaces chained TransitionDrawables: one drawable, one animator, no nesting.
 */
internal class ArtworkTransitionDrawable(
    private val oldSharp: Bitmap,
    private val oldSoft: Bitmap,
    private val newSharp: Bitmap,
    private val newSoft: Bitmap
) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

    var progressMs: Long = 0L
        set(value) {
            field = value
            invalidateSelf()
        }

    override fun draw(canvas: Canvas) {
        val frame = ArtworkTransitionTimeline.frameAt(progressMs)
        val area = bounds
        if (area.isEmpty) return
        drawLayer(canvas, oldSharp, frame.alphaOldSharp, frame.scaleOld)
        drawLayer(canvas, oldSoft, frame.alphaOldSoft, frame.scaleOld)
        drawLayer(canvas, newSoft, frame.alphaNewSoft, frame.scaleNew)
        drawLayer(canvas, newSharp, frame.alphaNewSharp, frame.scaleNew)
    }

    private fun drawLayer(canvas: Canvas, bitmap: Bitmap, alpha: Float, scale: Float) {
        if (alpha <= 0.004f || bitmap.isRecycled) return
        paint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
        // centerCrop fill, then the choreographed extra scale around the center.
        val base = max(bounds.width().toFloat() / bitmap.width, bounds.height().toFloat() / bitmap.height)
        val total = base * scale
        canvas.save()
        canvas.translate(
            bounds.exactCenterX() - bitmap.width * total / 2f,
            bounds.exactCenterY() - bitmap.height * total / 2f
        )
        canvas.scale(total, total)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

package com.c207.drive.shell.v3

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import kotlin.math.max
import kotlin.math.roundToInt

/** One sampled moment of the backdrop artwork transition. */
internal data class ArtworkFrame(
    val scaleOld: Float,
    val alphaOldSharp: Float,
    val alphaOldSoft: Float,
    val alphaNewSoft: Float,
    val alphaNewSharp: Float,
    val scaleNew: Float
)

/**
 * Modern Living Cockpit choreography for the full-bleed backdrop cover:
 * 0-400  old cover scales to 108% and loses sharpness, text fades out;
 * 400-900 blurred old and new crossfade (the colour mood turns over);
 * 900-1400 the new cover regains sharpness and the scale returns to 100%.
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
            // These are blend weights, not independent source-over paint alphas.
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
        if (bounds.isEmpty) return
        drawFrame(canvas, bounds.left.toFloat(), bounds.top.toFloat(), bounds.width().toFloat(), bounds.height().toFloat())
    }

    /** Freeze only an interrupted transition, at a bounded size, without keeping any nested drawables. */
    fun snapshot(): Bitmap? {
        if (bounds.isEmpty) return null
        return runCatching {
            val factor = minOf(1f, 1024f / max(bounds.width(), bounds.height()))
            val bitmap = Bitmap.createBitmap(
                (bounds.width() * factor).roundToInt().coerceAtLeast(1),
                (bounds.height() * factor).roundToInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            drawFrame(Canvas(bitmap), 0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
            bitmap
        }.getOrNull()
    }

    private fun drawFrame(canvas: Canvas, left: Float, top: Float, width: Float, height: Float) {
        val frame = ArtworkTransitionTimeline.frameAt(progressMs)
        val save = canvas.save()
        canvas.clipRect(left, top, left + width, top + height)
        // Each phase has at most two nonzero weights. Draw the lower image
        // opaque, then source-over the upper one with its interpolation weight.
        // Two independent 50% paint alphas would instead expose 25% of the background.
        when {
            frame.alphaOldSharp > 0f -> {
                drawLayer(canvas, oldSharp, 1f, frame.scaleOld, left, top, width, height)
                drawLayer(canvas, oldSoft, frame.alphaOldSoft, frame.scaleOld, left, top, width, height)
            }
            frame.alphaOldSoft > 0f -> {
                drawLayer(canvas, oldSoft, 1f, frame.scaleOld, left, top, width, height)
                drawLayer(canvas, newSoft, frame.alphaNewSoft, frame.scaleNew, left, top, width, height)
            }
            frame.alphaNewSoft > 0f -> {
                drawLayer(canvas, newSoft, 1f, frame.scaleNew, left, top, width, height)
                drawLayer(canvas, newSharp, frame.alphaNewSharp, frame.scaleNew, left, top, width, height)
            }
            else -> drawLayer(canvas, newSharp, 1f, frame.scaleNew, left, top, width, height)
        }
        canvas.restoreToCount(save)
    }

    private fun drawLayer(
        canvas: Canvas, bitmap: Bitmap, alpha: Float, scale: Float,
        left: Float, top: Float, width: Float, height: Float
    ) {
        if (alpha <= 0f || bitmap.isRecycled) return
        // A software snapshot cannot draw a hardware-backed media bitmap.
        val softwareCopy = if (!canvas.isHardwareAccelerated && bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else null
        val source = softwareCopy ?: bitmap
        paint.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
        val total = max(width / source.width, height / source.height) * scale
        val save = canvas.save()
        canvas.translate(left + (width - source.width * total) / 2f, top + (height - source.height * total) / 2f)
        canvas.scale(total, total)
        canvas.drawBitmap(source, 0f, 0f, paint)
        canvas.restoreToCount(save)
        softwareCopy?.recycle()
    }
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

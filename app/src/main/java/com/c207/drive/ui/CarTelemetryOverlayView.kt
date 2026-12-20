package com.c207.drive.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.c207.drive.vehicle.VehicleStatus

/**
 * Pure, minimal Champagne Glass steering & throttle instrument baseline
 * seated beneath the C207 studio render.
 *
 * No floating dots, no side sticks, no stickers on the car paint.
 */
class CarTelemetryOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var status: VehicleStatus? = null
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcRect = RectF()

    fun update(next: VehicleStatus) {
        val changed = status == null ||
            status?.steeringAngleDeg != next.steeringAngleDeg ||
            status?.gasPedalPercent != next.gasPedalPercent
        status = next
        if (changed) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = status ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Ultra-refined steering arc beneath the glossy floor reflection.
        s.steeringAngleDeg?.let { deg ->
            val clamped = deg.coerceIn(-450f, 450f)
            val cx = w * 0.50f
            val cy = h * 0.875f
            val rx = w * 0.16f
            val ry = h * 0.045f
            arcRect.set(cx - rx, cy - ry, cx + rx, cy + ry)

            linePaint.strokeWidth = 1.5f
            linePaint.color = CHAMPAGNE_HAIRLINE
            canvas.drawArc(arcRect, 20f, 140f, false, linePaint)
            canvas.drawLine(cx, cy + ry - 4f, cx, cy + ry + 4f, linePaint)

            val sweep = (clamped / 450f) * 70f
            linePaint.strokeWidth = 2.5f
            linePaint.color = CHAMPAGNE
            canvas.drawArc(arcRect, 90f, sweep, false, linePaint)
        }

        // Delicate center-out throttle hairline at bottom edge (only when pressing gas).
        s.gasPedalPercent?.takeIf { it > 0 }?.let { pct ->
            val halfMax = w * 0.14f
            val halfActive = halfMax * (pct.coerceIn(0, 100) / 100f)
            val cx = w * 0.50f
            val y = h * 0.965f

            linePaint.strokeWidth = 1.25f
            linePaint.color = CHAMPAGNE_HAIRLINE
            canvas.drawLine(cx - halfMax, y, cx + halfMax, y, linePaint)

            linePaint.strokeWidth = 2.5f
            linePaint.color = CHAMPAGNE
            canvas.drawLine(cx - halfActive, y, cx + halfActive, y, linePaint)
        }
    }

    companion object {
        private const val CHAMPAGNE = 0xFFD8B47A.toInt()
        private const val CHAMPAGNE_HAIRLINE = 0x40D8B47A
    }
}

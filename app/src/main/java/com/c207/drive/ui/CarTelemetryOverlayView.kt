package com.c207.drive.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.c207.drive.vehicle.VehicleStatus

/**
 * Quiet-luxury Champagne Glass telemetry overlay aligned with the C207 render.
 *
 * Intentionally avoids cheap glow blobs or cartoon overlays pasted onto the car body.
 * The photorealistic render remains untouched; telemetry is expressed strictly through
 * razor-thin architectural hairline geometry, edge-anchored door pips, and a whisper-thin
 * steering/throttle baseline. Elements appear only when backed by live data.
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
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val arcRect = RectF()
    private val barRect = RectF()

    fun update(next: VehicleStatus) {
        val changed = status == null ||
            status?.driverDoorOpen != next.driverDoorOpen ||
            status?.passengerDoorOpen != next.passengerDoorOpen ||
            status?.lowBeam != next.lowBeam ||
            status?.highBeam != next.highBeam ||
            status?.frontFogOn != next.frontFogOn ||
            status?.rearFogOn != next.rearFogOn ||
            status?.leftTurn != next.leftTurn ||
            status?.rightTurn != next.rightTurn ||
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

        // Edge-anchored vertical hairline pips for open doors (never on top of the car paint).
        val pipW = 3f
        val pipH = h * 0.085f
        val pipCy = h * 0.50f
        val edgeInset = w * 0.035f
        if (s.driverDoorOpen == true) {
            fillPaint.color = AMBER_ALERT
            barRect.set(edgeInset, pipCy - pipH / 2f, edgeInset + pipW, pipCy + pipH / 2f)
            canvas.drawRoundRect(barRect, pipW, pipW, fillPaint)
        }
        if (s.passengerDoorOpen == true) {
            fillPaint.color = AMBER_ALERT
            barRect.set(w - edgeInset - pipW, pipCy - pipH / 2f, w - edgeInset, pipCy + pipH / 2f)
            canvas.drawRoundRect(barRect, pipW, pipW, fillPaint)
        }

        // Minimal top-corner architectural indicator dots for active exterior lights.
        var dotX = edgeInset + 8f
        val dotY = h * 0.08f
        if (s.lowBeam == true) { drawIndicatorDot(canvas, dotX, dotY, CHAMPAGNE); dotX += 18f }
        if (s.highBeam == true) { drawIndicatorDot(canvas, dotX, dotY, COOL_WHITE); dotX += 18f }
        if (s.frontFogOn == true) { drawIndicatorDot(canvas, dotX, dotY, CHAMPAGNE_DIM); dotX += 18f }
        if (s.rearFogOn == true) { drawIndicatorDot(canvas, dotX, dotY, MUTED_RED) }

        // Crisp hairline directional chevrons at frame edges for active turn signals.
        if (s.leftTurn == true) drawChevron(canvas, edgeInset + 16f, dotY, pointingLeft = true)
        if (s.rightTurn == true) drawChevron(canvas, w - edgeInset - 16f, dotY, pointingLeft = false)

        // Precision steering-angle arc seated cleanly beneath the car's ground plane.
        s.steeringAngleDeg?.let { deg ->
            val clamped = deg.coerceIn(-450f, 450f)
            val cx = w * 0.50f
            val cy = h * 0.805f
            val rx = w * 0.17f
            val ry = h * 0.055f
            arcRect.set(cx - rx, cy - ry, cx + rx, cy + ry)

            linePaint.strokeWidth = 1.5f
            linePaint.color = CHAMPAGNE_HAIRLINE
            canvas.drawArc(arcRect, 20f, 140f, false, linePaint)

            // Center zero tick.
            canvas.drawLine(cx, cy + ry - 5f, cx, cy + ry + 5f, linePaint)

            val sweep = (clamped / 450f) * 70f
            linePaint.strokeWidth = 2.5f
            linePaint.color = CHAMPAGNE
            canvas.drawArc(arcRect, 90f, sweep, false, linePaint)
        }

        // Ultra-thin center-out symmetric throttle line (appears only while pressing gas).
        s.gasPedalPercent?.takeIf { it > 0 }?.let { pct ->
            val halfMax = w * 0.15f
            val halfActive = halfMax * (pct.coerceIn(0, 100) / 100f)
            val cx = w * 0.50f
            val y = h * 0.885f

            linePaint.strokeWidth = 1.25f
            linePaint.color = CHAMPAGNE_HAIRLINE
            canvas.drawLine(cx - halfMax, y, cx + halfMax, y, linePaint)

            linePaint.strokeWidth = 2.5f
            linePaint.color = CHAMPAGNE
            canvas.drawLine(cx - halfActive, y, cx + halfActive, y, linePaint)
        }
    }

    private fun drawIndicatorDot(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        fillPaint.color = color
        canvas.drawCircle(cx, cy, 4f, fillPaint)
    }

    private fun drawChevron(canvas: Canvas, cx: Float, cy: Float, pointingLeft: Boolean) {
        val dir = if (pointingLeft) 1f else -1f
        val size = 8f
        linePaint.strokeWidth = 2.25f
        linePaint.color = AMBER_ALERT
        canvas.drawLine(cx + dir * size, cy - size, cx, cy, linePaint)
        canvas.drawLine(cx, cy, cx + dir * size, cy + size, linePaint)
    }

    companion object {
        private const val CHAMPAGNE = 0xFFD8B47A.toInt()
        private const val CHAMPAGNE_DIM = 0xAAD8B47A.toInt()
        private const val CHAMPAGNE_HAIRLINE = 0x38D8B47A
        private const val COOL_WHITE = 0xFFE6EEF8.toInt()
        private const val AMBER_ALERT = 0xFFE59B4D.toInt()
        private const val MUTED_RED = 0xFFD45C5C.toInt()
    }
}

package com.c207.drive.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import com.c207.drive.vehicle.VehicleStatus

/**
 * Calm OEM+ Champagne Glass telemetry overlay drawn above `CarRenderView`.
 *
 * Every element stays hidden until its corresponding live signal is active or
 * populated — zero fake placeholders, zero visual clutter when parked and calm.
 */
class CarTelemetryOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var status: VehicleStatus? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val arcRect = RectF()
    private val barRect = RectF()

    fun update(next: VehicleStatus) {
        val relevantChanged = status == null ||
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
        if (relevantChanged) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = status ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Soft headlight cone near the front-left of the 3/4 C207 render.
        if (s.lowBeam == true || s.highBeam == true || s.frontFogOn == true) {
            val intensity = when {
                s.highBeam == true -> 0x66DDEEFF
                s.lowBeam == true -> 0x44F5E8D0
                else -> 0x33D8B47A
            }
            val cx = w * 0.28f
            val cy = h * 0.56f
            val radius = w * if (s.highBeam == true) 0.26f else 0.19f
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(intensity, Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, paint)
            paint.shader = null
        }

        // Amber door-open glow on driver (left) or passenger (right) side.
        if (s.driverDoorOpen == true) drawGlow(canvas, w * 0.36f, h * 0.52f, w * 0.12f, 0x88E59B4D.toInt())
        if (s.passengerDoorOpen == true) drawGlow(canvas, w * 0.68f, h * 0.49f, w * 0.12f, 0x88E59B4D.toInt())

        // Turn signal markers near front/rear flanks.
        if (s.leftTurn == true) drawGlow(canvas, w * 0.23f, h * 0.53f, w * 0.065f, 0xCCF5A623.toInt())
        if (s.rightTurn == true) drawGlow(canvas, w * 0.77f, h * 0.48f, w * 0.065f, 0xCCF5A623.toInt())

        // Rear fog soft red hint.
        if (s.rearFogOn == true) drawGlow(canvas, w * 0.78f, h * 0.46f, w * 0.075f, 0x66E05252.toInt())

        // Steering angle arc below the front axle (only when steeringAngleDeg is available).
        s.steeringAngleDeg?.let { deg ->
            val clamped = deg.coerceIn(-450f, 450f)
            val cx = w * 0.50f
            val cy = h * 0.80f
            val rx = w * 0.19f
            val ry = h * 0.075f
            arcRect.set(cx - rx, cy - ry, cx + rx, cy + ry)

            paint.shader = null
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = 0x38D8B47A
            canvas.drawArc(arcRect, 15f, 150f, false, paint)

            val sweep = (clamped / 450f) * 75f
            paint.strokeWidth = 5f
            paint.color = 0xFFD8B47A.toInt()
            canvas.drawArc(arcRect, 90f, sweep, false, paint)
        }

        // Subtle champagne gas pedal bar at bottom edge (only when pressing throttle).
        s.gasPedalPercent?.takeIf { it > 0 }?.let { pct ->
            val barW = w * 0.34f
            val left = (w - barW) / 2f
            val top = h * 0.88f
            val barH = 8f
            paint.shader = null
            paint.style = Paint.Style.FILL
            paint.color = 0x30FFFFFF
            barRect.set(left, top, left + barW, top + barH)
            canvas.drawRoundRect(barRect, barH / 2f, barH / 2f, paint)

            paint.color = 0xFFD8B47A.toInt()
            barRect.set(left, top, left + barW * (pct.coerceIn(0, 100) / 100f), top + barH)
            canvas.drawRoundRect(barRect, barH / 2f, barH / 2f, paint)
        }
    }

    private fun drawGlow(canvas: Canvas, cx: Float, cy: Float, radius: Float, color: Int) {
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(color, Color.TRANSPARENT),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null
    }
}

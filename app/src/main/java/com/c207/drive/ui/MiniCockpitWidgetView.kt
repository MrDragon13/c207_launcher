package com.c207.drive.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import com.c207.drive.shell.v3.MotionMode
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Compact **Mini Performance Cockpit** widget for the Home Screen (Zone 3).
 * Shares the exact visual DNA of `SportCockpitView` & `bg_ecoupe_climate`:
 * - Curved champagne tachometer arc with glowing active sweep.
 * - Italic tabular speed + luminous bronze gear indicator.
 * - Context-adaptive focus (Driving vs Parked vs Semantic Alert pill).
 * - Clean 4-column metric strip (`ОЖ` · `АКБ` · `БАК` · `ЗАПАС`) with angled champagne bars.
 */
class MiniCockpitWidgetView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    data class State(
        val speedKmh: Int? = null,
        val rpm: Int? = null,
        val gear: String = "P",
        val coolantC: Int? = null,
        val outsideTempC: Float? = null,
        val batteryV: Float? = null,
        val fuelPct: Int? = null,
        val fuelLiters: Int? = null,
        val showFuelLiters: Boolean = false,
        val rangeKm: Int? = null,
        val isParked: Boolean = false,
        val isFrost: Boolean = false,
        val alertText: String? = null,
        val alertLevel: Int = 0, // 0=none, 1=bronze, 2=amber, 3=danger
        val rangeEstimated: Boolean = false
    )

    private var state = State()
    private val rpmMotion = InstrumentMotion(12f, 0.5f)
    private var lastFrameNanos = 0L
    var motionMode = MotionMode.FULL
        set(value) {
            if (field == value) return
            field = value
            if (value == MotionMode.OFF) rpmMotion.snap()
            invalidate()
        }

    private val arcTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#2AFFFFFF")
    }
    private val arcRedlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#66D46D66")
    }
    private val arcGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 18f
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(48, 225, 201, 157)
    }
    private val arcActivePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.6f
        color = Color.parseColor("#55FFFFFF")
    }
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F4EFE6")
        textSize = 96f
        typeface = Typeface.create("sans-serif-medium", Typeface.ITALIC)
        fontFeatureSettings = "tnum"
        textAlign = Paint.Align.CENTER
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9C968B")
        textSize = 18f
        letterSpacing = 0.08f
        textAlign = Paint.Align.CENTER
    }
    private val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E1C99D")
        textSize = 62f
        typeface = Typeface.create("sans-serif-medium", Typeface.ITALIC)
        textAlign = Paint.Align.CENTER
    }
    private val outsidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D9D3C7")
        textSize = 21f
        fontFeatureSettings = "tnum"
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val rpmPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B5B0A6")
        textSize = 19f
        fontFeatureSettings = "tnum"
        textAlign = Paint.Align.RIGHT
    }
    private val metricValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1EEE8")
        textSize = 24f
        fontFeatureSettings = "tnum"
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val metricLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8E887D")
        textSize = 13f
        letterSpacing = 0.10f
        textAlign = Paint.Align.CENTER
    }
    private val barTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#24FFFFFF")
    }
    private val barFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f
        color = Color.parseColor("#26C5A675")
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    private val pillTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 16f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }

    private val arcRect = RectF()
    private val pillRect = RectF()

    fun updateState(next: State) {
        if (state == next) return
        state = next
        rpmMotion.retarget(next.rpm?.toFloat(), isShown && motionMode != MotionMode.OFF)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 1f / 60f else (now - lastFrameNanos) / 1_000_000_000f
        lastFrameNanos = now
        if (motionMode != MotionMode.OFF && isShown && rpmMotion.advance(dt, if (motionMode == MotionMode.REDUCED) 1.65f else 1f)) postInvalidateOnAnimation()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 80f || h < 120f) return

        val padX = 22f
        val topY = 14f

        // 1. Subtle context top row: Outside temp on left | Alert pill or mode | RPM on right
        state.outsideTempC?.let { t ->
            outsidePaint.color = if (state.isFrost) Color.parseColor("#9AC5E8") else Color.parseColor("#D9D3C7")
            val icon = if (state.isFrost) "❄ " else ""
            canvas.drawText(String.format(Locale.US, "%s%.1f°", icon, t), padX, topY + 20f, outsidePaint)
        }
        state.rpm?.let { r ->
            canvas.drawText("$r об/м", w - padX, topY + 20f, rpmPaint)
        }

        // Context-adaptive pill in top center
        val badgeText = state.alertText ?: if (state.isParked) "ПАРКОВКА" else null
        if (!badgeText.isNullOrBlank()) {
            val level = if (state.alertText != null) state.alertLevel else 1
            val strokeCol = when (level) {
                3 -> Color.parseColor("#CCD46D66")
                2 -> Color.parseColor("#CCD6A75F")
                else -> Color.parseColor("#66C5A675")
            }
            val bgCol = when (level) {
                3 -> Color.parseColor("#33D46D66")
                2 -> Color.parseColor("#2CD6A75F")
                else -> Color.parseColor("#22C5A675")
            }
            val txtCol = when (level) {
                3 -> Color.parseColor("#F4B2AD")
                2 -> Color.parseColor("#F0CF97")
                else -> Color.parseColor("#C5A675")
            }
            val tw = pillTextPaint.measureText(badgeText)
            val pw = (tw + 32f).coerceAtMost(w * 0.46f)
            val cx = w * 0.5f
            pillRect.set(cx - pw * 0.5f, topY - 2f, cx + pw * 0.5f, topY + 28f)
            pillBgPaint.color = bgCol
            pillStrokePaint.color = strokeCol
            pillTextPaint.color = txtCol
            canvas.drawRoundRect(pillRect, 14f, 14f, pillBgPaint)
            canvas.drawRoundRect(pillRect, 14f, 14f, pillStrokePaint)
            canvas.drawText(badgeText, cx, topY + 19f, pillTextPaint)
        }

        // 2. Curved Performance tach arc
        val arcTop = topY + 46f
        val arcRadiusX = (w - padX * 2f) * 0.48f
        val arcRadiusY = arcRadiusX * 0.62f
        val cx = w * 0.5f
        val cy = arcTop + arcRadiusY + 6f
        arcRect.set(cx - arcRadiusX, cy - arcRadiusY, cx + arcRadiusX, cy + arcRadiusY)

        val startAngle = 200f
        val sweepTotal = 140f
        canvas.drawArc(arcRect, startAngle, sweepTotal * 0.84f, false, arcTrackPaint)
        canvas.drawArc(arcRect, startAngle + sweepTotal * 0.84f, sweepTotal * 0.16f, false, arcRedlinePaint)

        // Small ticks along the arc
        for (i in 0..7) {
            val ang = Math.toRadians((startAngle + (sweepTotal * i / 7f)).toDouble())
            val x1 = cx + (arcRadiusX - 11f) * cos(ang).toFloat()
            val y1 = cy + (arcRadiusY - 11f) * sin(ang).toFloat()
            val x2 = cx + (arcRadiusX + 1f) * cos(ang).toFloat()
            val y2 = cy + (arcRadiusY + 1f) * sin(ang).toFloat()
            canvas.drawLine(x1, y1, x2, y2, tickPaint)
        }

        val rpmFrac = (rpmMotion.value / 7000f).coerceIn(0f, 1f)
        if (rpmFrac > 0.01f) {
            val sweep = sweepTotal * rpmFrac
            arcActivePaint.shader = LinearGradient(
                arcRect.left, cy, arcRect.right, cy,
                intArrayOf(Color.parseColor("#8C734B"), Color.parseColor("#E5CFA2"), Color.parseColor("#D46D66")),
                floatArrayOf(0f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawArc(arcRect, startAngle, sweep, false, arcGlowPaint)
            canvas.drawArc(arcRect, startAngle, sweep, false, arcActivePaint)
        }

        // 3. Hero speed & bronze gear inside the arc
        val speedY = cy - 4f
        val speedStr = state.speedKmh?.toString() ?: "—"
        speedPaint.alpha = if (state.isParked && (state.speedKmh ?: 0) == 0) 205 else 255
        canvas.drawText(speedStr, cx - 56f, speedY, speedPaint)
        canvas.drawText("КМ/Ч", cx - 56f, speedY + 24f, unitPaint)

        // Vertical champagne divider between speed and gear
        canvas.drawLine(cx + 38f, speedY - 58f, cx + 38f, speedY + 14f, dividerPaint)
        canvas.drawText(state.gear, cx + 104f, speedY - 2f, gearPaint)

        // 4. Clean 4-column metric strip (`ОЖ` · `АКБ` · `БАК` · `ЗАПАС`) with mini bars
        val stripY = speedY + 56f
        canvas.drawLine(padX, stripY - 20f, w - padX, stripY - 20f, dividerPaint)

        data class Metric(val label: String, val value: String, val frac: Float, val warn: Boolean = false)
        val fuelValue = if (state.showFuelLiters) {
            state.fuelLiters?.let { "${it} л" } ?: state.fuelPct?.let { "$it%" } ?: "—"
        } else {
            state.fuelPct?.let { "$it%" } ?: state.fuelLiters?.let { "${it} л" } ?: "—"
        }
        val fuelFill = ((state.fuelPct ?: 0) / 100f).coerceIn(0f, 1f)
        val metrics = listOf(
            Metric(
                "ОЖ",
                state.coolantC?.let { "$it°" } ?: "—",
                ((state.coolantC ?: 0) / 120f).coerceIn(0f, 1f),
                false
            ),
            Metric(
                "АКБ",
                state.batteryV?.let { String.format(Locale.US, "%.1f В", it) } ?: "—",
                (((state.batteryV ?: 11f) - 10.5f) / 4.5f).coerceIn(0f, 1f),
                (state.batteryV ?: 14f) < 11.8f
            ),
            Metric(
                "БАК",
                fuelValue,
                fuelFill,
                (state.fuelPct ?: 100) <= 12
            ),
            Metric(
                "ЗАПАС",
                state.rangeKm?.let { RangeFormatter.label(it, state.rangeEstimated) } ?: "—",
                ((state.rangeKm ?: 0) / 700f).coerceIn(0f, 1f),
                (state.rangeKm ?: 999) <= 80
            )
        ).filter { it.value != "—" }

        val colW = (w - padX * 2f) / metrics.size.coerceAtLeast(1)
        metrics.forEachIndexed { i, m ->
            val mx = padX + colW * i + colW * 0.5f
            metricValPaint.color = if (m.warn) Color.parseColor("#E89B8F") else Color.parseColor("#F1EEE8")
            canvas.drawText(m.value, mx, stripY + 12f, metricValPaint)
            canvas.drawText(m.label, mx, stripY + 32f, metricLblPaint)

            val bw = colW - 28f
            val bx = mx - bw * 0.5f
            val by = stripY + 42f
            canvas.drawRoundRect(bx, by, bx + bw, by + 6f, 3f, 3f, barTrackPaint)
            if (m.frac > 0.01f) {
                barFillPaint.color = if (m.warn) Color.parseColor("#D46D66") else Color.parseColor("#C5A675")
                canvas.drawRoundRect(bx, by, bx + bw * m.frac, by + 6f, 3f, 3f, barFillPaint)
            }
        }
    }
}

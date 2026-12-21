package com.c207.drive.journal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.roundToInt

data class ChartPoint(
    val value: Float,
    val label: String,
    val sub: String = "",
    val timestampMs: Long? = null
)

/**
 * Refined Dark Luxury / Champagne Glass sparkline with smooth bezier curve,
 * multi-stop metallic gradient fill, glowing latest-point marker, and optional
 * touch-scrubbing crosshair when placed in the full-screen chart viewer.
 */
class SparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var points: List<ChartPoint> = emptyList()
    private var unit: String = ""
    private var accentColor: Int = Color.parseColor("#E1C99D")
    private var interactive: Boolean = false
    private var selectedIndex: Int = -1
    private var onSelectPoint: ((ChartPoint?) -> Unit)? = null

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = accentColor
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(42, 225, 201, 157)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.argb(28, 197, 166, 117)
    }
    private val crosshairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#99E1C99D")
    }
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F1EEE8")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#9C968B")
        textSize = 18f
        fontFeatureSettings = "tnum"
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#77756E")
        textSize = 19f
        textAlign = Paint.Align.CENTER
    }

    fun setData(values: List<Float>, unitLabel: String = "", colorHex: Int = Color.parseColor("#E1C99D")) {
        setPoints(values.filter { it.isFinite() }.mapIndexed { i, v -> ChartPoint(v, "#${i + 1}") }, unitLabel, colorHex)
    }

    fun setPoints(
        pts: List<ChartPoint>,
        unitLabel: String = "",
        colorHex: Int = Color.parseColor("#E1C99D"),
        enableScrub: Boolean = false,
        listener: ((ChartPoint?) -> Unit)? = null
    ) {
        points = pts.filter { it.value.isFinite() }
        unit = unitLabel
        accentColor = colorHex
        interactive = enableScrub
        onSelectPoint = listener
        selectedIndex = if (enableScrub && points.isNotEmpty()) points.lastIndex else -1
        linePaint.color = colorHex
        glowPaint.color = Color.argb(42, Color.red(colorHex), Color.green(colorHex), Color.blue(colorHex))
        dotHaloPaint.color = Color.argb(78, Color.red(colorHex), Color.green(colorHex), Color.blue(colorHex))
        invalidate()
        if (enableScrub && selectedIndex >= 0) listener?.invoke(points[selectedIndex])
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive || points.size < 2) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val padL = 18f; val padR = 18f
                val plotW = (width - padL - padR).coerceAtLeast(1f)
                val frac = ((event.x - padL) / plotW).coerceIn(0f, 1f)
                val idx = points.indices.minByOrNull { kotlin.math.abs(pointFraction(it) - frac) } ?: 0
                if (idx != selectedIndex) {
                    selectedIndex = idx
                    onSelectPoint?.invoke(points[idx])
                    invalidate()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun pointFraction(index: Int): Float {
        val first = points.firstOrNull()?.timestampMs
        val last = points.lastOrNull()?.timestampMs
        val time = points[index].timestampMs
        return if (first != null && last != null && time != null && last > first) {
            ((time - first).toDouble() / (last - first)).toFloat().coerceIn(0f, 1f)
        } else index.toFloat() / (points.size - 1).coerceAtLeast(1)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 20f || h < 20f) return
        val padL = 18f; val padR = 18f; val padT = 30f; val padB = 26f
        val plotW = w - padL - padR
        val plotH = h - padT - padB

        canvas.drawLine(padL, padT, w - padR, padT, gridPaint)
        canvas.drawLine(padL, padT + plotH * 0.5f, w - padR, padT + plotH * 0.5f, gridPaint)
        canvas.drawLine(padL, h - padB, w - padR, h - padB, gridPaint)

        if (points.size < 2) {
            canvas.drawText("Ожидание замеров с CAN1", w * 0.5f, padT + plotH * 0.5f + 6f, emptyPaint)
            return
        }

        val minV = points.minOf { it.value }
        val maxV = points.maxOf { it.value }
        val span = (maxV - minV).coerceAtLeast(0.1f)

        val ptsX = FloatArray(points.size)
        val ptsY = FloatArray(points.size)
        points.forEachIndexed { idx, p ->
            ptsX[idx] = padL + pointFraction(idx) * plotW
            ptsY[idx] = padT + plotH - ((p.value - minV) / span) * plotH
        }

        val line = Path().apply { moveTo(ptsX[0], ptsY[0]) }
        val fill = Path().apply {
            moveTo(ptsX[0], h - padB)
            lineTo(ptsX[0], ptsY[0])
        }
        for (i in 0 until points.size - 1) {
            line.lineTo(ptsX[i + 1], ptsY[i + 1])
            fill.lineTo(ptsX[i + 1], ptsY[i + 1])
        }
        fill.lineTo(ptsX.last(), h - padB)
        fill.close()

        fillPaint.shader = LinearGradient(
            0f, padT, 0f, h - padB,
            Color.argb(78, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
            Color.argb(0, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, glowPaint)
        canvas.drawPath(line, linePaint)

        // Draw subtle data nodes in interactive mode
        if (interactive) {
            for (i in points.indices) {
                canvas.drawCircle(ptsX[i], ptsY[i], 3.5f, dotCorePaint)
            }
        }

        val focusIdx = if (selectedIndex in points.indices) selectedIndex else points.lastIndex
        val fx = ptsX[focusIdx]; val fy = ptsY[focusIdx]
        if (interactive) {
            canvas.drawLine(fx, padT, fx, h - padB, crosshairPaint)
        }
        canvas.drawCircle(fx, fy, if (interactive) 14f else 10f, dotHaloPaint)
        canvas.drawCircle(fx, fy, if (interactive) 5f else 4f, dotCorePaint)

        canvas.drawText(String.format(Locale.US, "max %.1f%s", maxV, unit), padL, padT - 10f, textPaint)
        canvas.drawText(String.format(Locale.US, "min %.1f%s", minV, unit), padL, h - 6f, textPaint)
    }
}

/** Stacked horizontal speed-distribution bar for the Current Trip tab. */
class SpeedProfileBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var bins = SpeedBins()
    private val segPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D1E20") }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B5B0A6")
        textSize = 15f
        fontFeatureSettings = "tnum"
    }
    private val colors = intArrayOf(
        Color.parseColor("#3D3B38"), // 0 km/h (stop)
        Color.parseColor("#6D5C43"), // 1-30
        Color.parseColor("#9B8058"), // 30-60
        Color.parseColor("#C5A675"), // 60-90
        Color.parseColor("#E1C99D"), // 90-120
        Color.parseColor("#D46D66")  // 120+
    )
    private val labels = arrayOf("0", "1–30", "30–60", "60–90", "90–120", "120+")

    fun setBins(speedBins: SpeedBins) {
        bins = speedBins
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val barH = 22f
        val top = 8f
        canvas.drawRoundRect(0f, top, w, top + barH, 11f, 11f, trackPaint)

        val vals = intArrayOf(bins.b0, bins.b1To30, bins.b30To60, bins.b60To90, bins.b90To120, bins.b120Plus)
        val total = vals.sum().coerceAtLeast(1)
        var x = 0f
        vals.forEachIndexed { idx, v ->
            if (v > 0) {
                val segW = (v.toFloat() / total) * w
                segPaint.color = colors[idx]
                canvas.drawRect(x, top, x + segW, top + barH, segPaint)
                x += segW
            }
        }
        // Legend row
        val step = w / labels.size
        labels.forEachIndexed { idx, lbl ->
            val pct = ((vals[idx] * 100f) / total).roundToInt()
            val lx = idx * step
            segPaint.color = colors[idx]
            canvas.drawCircle(lx + 7f, top + barH + 22f, 5f, segPaint)
            canvas.drawText("$lbl: $pct%", lx + 18f, top + barH + 27f, textPaint)
        }
    }
}

/** Draggy-style acceleration curve interpolated from a saved `AccelRun`. */
class AccelCurveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var run: AccelRun? = null
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1f
        color = Color.argb(32, 197, 166, 117)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
        color = Color.parseColor("#E1C99D")
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 12f
        color = Color.argb(46, 225, 201, 157)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F1EEE8") }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E1C99D")
        textSize = 18f
        fontFeatureSettings = "tnum"
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#8D887E")
        textSize = 15f
        fontFeatureSettings = "tnum"
    }

    fun setRun(accelRun: AccelRun) {
        run = accelRun
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val r = run ?: return
        val w = width.toFloat(); val h = height.toFloat()
        val padL = 56f; val padR = 26f; val padT = 32f; val padB = 34f
        val plotW = w - padL - padR
        val plotH = h - padT - padB

        val endSpeed = when (r.runType) {
            "0_60" -> 60f
            "0_100" -> 100f
            "80_120" -> 120f
            "100_0" -> 0f
            else -> 100f
        }
        val startSpeed = when (r.runType) {
            "80_120" -> 80f
            "100_0" -> 100f
            else -> 0f
        }
        val maxSpeed = maxOf(startSpeed, endSpeed, 100f, r.trace.maxOfOrNull { it.speedKmh } ?: 0f)
        val maxMs = r.durationMs.coerceAtLeast(1000).toFloat()

        // Horizontal speed grid
        for (spd in listOf(0f, 30f, 60f, 80f, 100f)) {
            if (spd > maxSpeed) continue
            val y = padT + plotH - (spd / maxSpeed) * plotH
            canvas.drawLine(padL, y, w - padR, y, gridPaint)
            canvas.drawText("${spd.toInt()}", 12f, y + 5f, axisPaint)
        }

        // Build points from real recorded splits
        val nodes = ArrayList<Pair<Float, Float>>()
        if (r.trace.isNotEmpty()) {
            r.trace.forEach { nodes.add(it.elapsedMs.toFloat() to it.speedKmh) }
        } else {
            nodes.add(0f to startSpeed)
            if (r.runType == "0_100" || r.runType == "0_60") {
                r.split30Ms?.let { nodes.add(it.toFloat() to 30f) }
                r.split60Ms?.let { nodes.add(it.toFloat() to 60f) }
                r.split80Ms?.let { nodes.add(it.toFloat() to 80f) }
            }
            nodes.add(maxMs to endSpeed)
        }

        val line = Path()
        val fill = Path()
        nodes.forEachIndexed { idx, (ms, spd) ->
            val x = padL + (ms / maxMs) * plotW
            val y = padT + plotH - (spd / maxSpeed) * plotH
            if (idx == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, h - padB)
                fill.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(padL + plotW, h - padB)
        fill.close()
        fillPaint.shader = LinearGradient(
            0f, padT, 0f, h - padB,
            Color.argb(80, 225, 201, 157),
            Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, glowPaint)
        canvas.drawPath(line, linePaint)

        // Milestone pins
        nodes.forEachIndexed { idx, (ms, spd) ->
            if (r.trace.isNotEmpty() && idx != 0 && idx != nodes.lastIndex) return@forEachIndexed
            val x = padL + (ms / maxMs) * plotW
            val y = padT + plotH - (spd / maxSpeed) * plotH
            canvas.drawCircle(x, y, 6f, pinPaint)
            if (idx > 0) {
                canvas.drawText(String.format(Locale.US, "%.2f с", ms / 1000f), (x - 28f).coerceAtLeast(padL), (y - 12f).coerceAtLeast(20f), labelPaint)
            }
        }
        canvas.drawText("0 с", padL, h - 8f, axisPaint)
        canvas.drawText(String.format(Locale.US, "%.2f с", maxMs / 1000f), w - padR - 54f, h - 8f, axisPaint)
    }
}

/**
 * Precision MBUX/AMG-style longitudinal g-meter bar with recessed groove,
 * tick marks, glowing champagne/coral fill, and peak needle.
 */
class GMeterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var currentG = 0f
    private var peakG = 0f

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#CC141517") }
    private val trackStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
        color = Color.parseColor("#44C5A675")
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.5f
        color = Color.parseColor("#4DFFFFFF")
    }
    private val centerTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 2.5f
        color = Color.parseColor("#99E1C99D")
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1EEE8")
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E1C99D")
        textSize = 20f
        fontFeatureSettings = "tnum"
    }
    private val scalePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7D796F")
        textSize = 14f
        fontFeatureSettings = "tnum"
        textAlign = Paint.Align.CENTER
    }

    fun setG(current: Float, peak: Float) {
        currentG = current.coerceIn(-1.2f, 1.2f)
        peakG = peak.coerceIn(-1.2f, 1.2f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 10f
        val trackW = w - pad * 2f
        val cy = h * 0.56f
        val barH = 18f

        canvas.drawRoundRect(pad, cy - barH * 0.5f, w - pad, cy + barH * 0.5f, 9f, 9f, trackPaint)
        canvas.drawRoundRect(pad, cy - barH * 0.5f, w - pad, cy + barH * 0.5f, 9f, 9f, trackStroke)

        val mid = pad + trackW * 0.5f
        val endX = mid + (currentG / 1.2f) * (trackW * 0.5f)
        val left = minOf(mid, endX)
        val right = maxOf(mid, endX)
        if (right - left > 2f) {
            barPaint.shader = LinearGradient(
                mid, 0f, endX, 0f,
                if (currentG >= 0f) Color.parseColor("#806B4E") else Color.parseColor("#6E3A36"),
                if (currentG >= 0f) Color.parseColor("#E8CFA0") else Color.parseColor("#D46D66"),
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(left, cy - barH * 0.5f + 2f, right, cy + barH * 0.5f - 2f, 7f, 7f, barPaint)
        }

        val marks = floatArrayOf(-1.0f, -0.5f, 0f, 0.5f, 1.0f)
        for (m in marks) {
            val mx = mid + (m / 1.2f) * (trackW * 0.5f)
            if (m == 0f) canvas.drawLine(mx, cy - 16f, mx, cy + 16f, centerTickPaint)
            else canvas.drawLine(mx, cy - 11f, mx, cy + 11f, tickPaint)
            val txt = if (m == 0f) "0" else String.format(Locale.US, "%+.1f", m)
            canvas.drawText(txt, mx, cy + 31f, scalePaint)
        }

        val px = mid + (peakG / 1.2f) * (trackW * 0.5f)
        canvas.drawLine(px, cy - 15f, px, cy + 15f, peakPaint)

        canvas.drawText(
            String.format(Locale.US, "%+.2f g   ·   PEAK %.2f g", currentG, peakG),
            pad, cy - 22f, labelPaint
        )
    }
}

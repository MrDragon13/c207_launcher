package com.c207.drive.journal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View

/**
 * Refined Dark Luxury / Champagne Glass sparkline with smooth bezier curve,
 * multi-stop metallic gradient fill, and glowing latest-point marker.
 */
class SparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var values: List<Float> = emptyList()
    private var unit: String = ""
    private var accentColor: Int = Color.parseColor("#E1C99D")

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = accentColor
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 8f
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(46, 225, 201, 157)
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.argb(28, 197, 166, 117)
    }
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(65, 225, 201, 157)
    }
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

    fun setData(points: List<Float>, unitLabel: String = "", colorHex: Int = Color.parseColor("#E1C99D")) {
        values = points.filter { it.isFinite() }
        unit = unitLabel
        accentColor = colorHex
        linePaint.color = colorHex
        glowPaint.color = Color.argb(42, Color.red(colorHex), Color.green(colorHex), Color.blue(colorHex))
        dotHaloPaint.color = Color.argb(72, Color.red(colorHex), Color.green(colorHex), Color.blue(colorHex))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 20f || h < 20f) return
        val padL = 14f; val padR = 14f; val padT = 28f; val padB = 22f
        val plotW = w - padL - padR
        val plotH = h - padT - padB

        // Subtle champagne hairline grid
        canvas.drawLine(padL, padT, w - padR, padT, gridPaint)
        canvas.drawLine(padL, padT + plotH * 0.5f, w - padR, padT + plotH * 0.5f, gridPaint)
        canvas.drawLine(padL, h - padB, w - padR, h - padB, gridPaint)

        if (values.size < 2) {
            canvas.drawText("Ожидание замеров с CAN1", w * 0.5f, padT + plotH * 0.5f + 6f, emptyPaint)
            return
        }

        val minV = values.minOrNull() ?: 0f
        val maxV = values.maxOrNull() ?: 1f
        val span = (maxV - minV).coerceAtLeast(0.1f)
        val stepX = plotW / (values.size - 1)

        val ptsX = FloatArray(values.size)
        val ptsY = FloatArray(values.size)
        values.forEachIndexed { idx, v ->
            ptsX[idx] = padL + idx * stepX
            ptsY[idx] = padT + plotH - ((v - minV) / span) * plotH
        }

        val line = Path().apply { moveTo(ptsX[0], ptsY[0]) }
        val fill = Path().apply {
            moveTo(ptsX[0], h - padB)
            lineTo(ptsX[0], ptsY[0])
        }
        for (i in 0 until values.size - 1) {
            val midX = (ptsX[i] + ptsX[i + 1]) * 0.5f
            line.cubicTo(midX, ptsY[i], midX, ptsY[i + 1], ptsX[i + 1], ptsY[i + 1])
            fill.cubicTo(midX, ptsY[i], midX, ptsY[i + 1], ptsX[i + 1], ptsY[i + 1])
        }
        fill.lineTo(ptsX.last(), h - padB)
        fill.close()

        fillPaint.shader = LinearGradient(
            0f, padT, 0f, h - padB,
            Color.argb(74, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
            Color.argb(0, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, glowPaint)
        canvas.drawPath(line, linePaint)

        // Glowing endpoint indicator
        val lx = ptsX.last(); val ly = ptsY.last()
        canvas.drawCircle(lx, ly, 10f, dotHaloPaint)
        canvas.drawCircle(lx, ly, 4f, dotCorePaint)

        canvas.drawText(String.format(java.util.Locale.US, "max %.1f%s", maxV, unit), padL, padT - 9f, textPaint)
        canvas.drawText(String.format(java.util.Locale.US, "min %.1f%s", minV, unit), padL, h - 4f, textPaint)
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
        val frac = (currentG / 1.2f)
        val endX = mid + frac * (trackW * 0.5f)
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

        // Scale ticks
        val marks = floatArrayOf(-1.0f, -0.5f, 0f, 0.5f, 1.0f)
        for (m in marks) {
            val mx = mid + (m / 1.2f) * (trackW * 0.5f)
            if (m == 0f) {
                canvas.drawLine(mx, cy - 16f, mx, cy + 16f, centerTickPaint)
            } else {
                canvas.drawLine(mx, cy - 11f, mx, cy + 11f, tickPaint)
            }
            val txt = if (m == 0f) "0" else String.format(java.util.Locale.US, "%+.1f", m)
            canvas.drawText(txt, mx, cy + 31f, scalePaint)
        }

        // Peak marker
        val px = mid + (peakG / 1.2f) * (trackW * 0.5f)
        canvas.drawLine(px, cy - 15f, px, cy + 15f, peakPaint)

        canvas.drawText(
            String.format(java.util.Locale.US, "%+.2f g   ·   PEAK %.2f g", currentG, peakG),
            pad, cy - 22f, labelPaint
        )
    }
}

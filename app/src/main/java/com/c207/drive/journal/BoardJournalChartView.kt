package com.c207.drive.journal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

/** Lightweight custom sparkline chart matching Dark Luxury / Champagne Glass styling. */
class SparklineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var values: List<Float> = emptyList()
    private var unit: String = ""
    private var accentColor: Int = Color.parseColor("#E1C99D")
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = accentColor
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(38, 225, 201, 157)
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = Color.argb(35, 255, 255, 255)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B5B0A6")
        textSize = 20f
    }

    fun setData(points: List<Float>, unitLabel: String = "", colorHex: Int = Color.parseColor("#E1C99D")) {
        values = points.filter { it.isFinite() }
        unit = unitLabel
        accentColor = colorHex
        linePaint.color = colorHex
        fillPaint.color = Color.argb(36, Color.red(colorHex), Color.green(colorHex), Color.blue(colorHex))
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w < 20f || h < 20f) return
        val padL = 12f; val padR = 12f; val padT = 24f; val padB = 18f
        val plotW = w - padL - padR
        val plotH = h - padT - padB

        canvas.drawLine(padL, padT, w - padR, padT, gridPaint)
        canvas.drawLine(padL, padT + plotH / 2f, w - padR, padT + plotH / 2f, gridPaint)
        canvas.drawLine(padL, h - padB, w - padR, h - padB, gridPaint)

        if (values.size < 2) {
            canvas.drawText("Недостаточно данных", padL + 8f, padT + plotH / 2f + 6f, textPaint)
            return
        }
        val minV = values.minOrNull() ?: 0f
        val maxV = values.maxOrNull() ?: 1f
        val span = (maxV - minV).coerceAtLeast(0.1f)
        val stepX = plotW / (values.size - 1)

        val line = Path()
        val fill = Path()
        values.forEachIndexed { idx, v ->
            val x = padL + idx * stepX
            val y = padT + plotH - ((v - minV) / span) * plotH
            if (idx == 0) {
                line.moveTo(x, y)
                fill.moveTo(x, h - padB)
                fill.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(padL + (values.size - 1) * stepX, h - padB)
        fill.close()
        canvas.drawPath(fill, fillPaint)
        canvas.drawPath(line, linePaint)

        canvas.drawText(String.format(java.util.Locale.US, "max %.1f%s", maxV, unit), padL + 4f, padT - 6f, textPaint)
        canvas.drawText(String.format(java.util.Locale.US, "min %.1f%s", minV, unit), padL + 4f, h - 3f, textPaint)
    }
}

/** Minimal longitudinal g-meter bar for the `0–100` Draggy tab. */
class GMeterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    private var currentG = 0f
    private var peakG = 0f
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D1E1E") }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E1C99D") }
    private val negPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D46D66") }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1EEE8")
        strokeWidth = 3f
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B5B0A6")
        textSize = 20f
    }

    fun setG(current: Float, peak: Float) {
        currentG = current.coerceIn(-1.2f, 1.2f)
        peakG = peak.coerceIn(-1.2f, 1.2f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        val cy = h / 2f
        val barH = 18f
        canvas.drawRoundRect(0f, cy - barH / 2f, w, cy + barH / 2f, 9f, 9f, bgPaint)
        val mid = w / 2f
        val endX = mid + (currentG / 1.2f) * mid
        val p = if (currentG >= 0f) barPaint else negPaint
        canvas.drawRoundRect(
            minOf(mid, endX), cy - barH / 2f,
            maxOf(mid, endX), cy + barH / 2f,
            9f, 9f, p
        )
        val px = mid + (peakG / 1.2f) * mid
        canvas.drawLine(px, cy - 14f, px, cy + 14f, peakPaint)
        canvas.drawText(String.format(java.util.Locale.US, "%+.2f g   peak %.2f g", currentG, peakG), 8f, cy - 18f, labelPaint)
    }
}

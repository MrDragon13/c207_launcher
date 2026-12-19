package com.c207.drive.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Lightweight MODERN-styled RPM arc gauge for C207 Sport Cockpit (0..7000 rpm).
 * Draws with minimal overdraw to stay smooth at 55 Hz (18.18 ms budget).
 */
class SportCockpitView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var rpmValue: Int? = null
    var motionEnabled = true
    private var speedStale = false
    private var needle = 0f
    private var animator: android.animation.ValueAnimator? = null
    private val dial = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val marks = FloatArray(71 * 4)
    private var speedText: String = "—"
    private var gearText: String = "—"
    private var trackColor: Int = Color.argb(60, 255, 255, 255)
    private var accentColor: Int = 0xFFC4A77A.toInt()
    private var redlineColor: Int = 0xFFE05252.toInt()
    private var textColor: Int = Color.WHITE
    private var subTextColor: Int = Color.argb(170, 255, 255, 255)

    private val arcRect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 22f
    }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 22f
    }
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val gearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun setPalette(track: Int, accent: Int, primary: Int, secondary: Int) {
        trackColor = track
        accentColor = accent
        textColor = primary
        subTextColor = secondary
        invalidate()
    }

    fun updateMetrics(speed: Int?, rpm: Int?, gear: String?, speedStale: Boolean = false) {
        val nextSpeed = speed?.toString() ?: "—"
        val nextGear = gear ?: "—"
        if (nextSpeed != speedText || rpm != rpmValue || nextGear != gearText || this.speedStale != speedStale) {
            this.speedStale = speedStale
            if (rpmValue != rpm) {
                val target = (rpm ?: 0).coerceIn(0, 7000).toFloat()
                animator?.cancel()
                if (isShown && motionEnabled && rpm != null && rpmValue != null) {
                    animator = android.animation.ValueAnimator.ofFloat(needle, target).apply {
                        duration = 180L
                        addUpdateListener { needle = it.animatedValue as Float; invalidate() }
                        start()
                    }
                } else needle = target
            }
            speedText = nextSpeed
            rpmValue = rpm?.coerceIn(0, 7000)
            gearText = nextGear
            speedPaint.alpha = if (speedStale) 150 else 255
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (minOf(width, height) * 0.45f).coerceAtLeast(80f)
        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        val startAngle = 140f
        val totalSweep = 260f

        dial.style = Paint.Style.FILL
        dial.color = 0xbb090a0d.toInt()
        canvas.drawCircle(cx, cy, radius * 1.095f, dial)
        dial.style = Paint.Style.STROKE
        dial.strokeWidth = 2f
        dial.color = accentColor
        dial.alpha = 145
        canvas.drawCircle(cx, cy, radius * 1.085f, dial)
        dial.style = Paint.Style.FILL
        dial.textSize = radius * .111f
        for (index in 0..70) {
            val theta = Math.toRadians(140.0 + index * 260.0 / 70.0)
            val x = kotlin.math.cos(theta).toFloat() * radius
            val y = kotlin.math.sin(theta).toFloat() * radius
            val inner = if (index % 10 == 0) .84f else if (index % 5 == 0) .87f else .90f
            marks[index*4] = cx + x * inner
            marks[index*4+1] = cy + y * inner
            marks[index*4+2] = cx + x * .935f
            marks[index*4+3] = cy + y * .935f
            if (index % 10 == 0) {
                dial.color = if (index >= 60) redlineColor else Color.WHITE
                canvas.drawText((index / 10).toString(), cx + x * .751f, cy + y * .751f + radius * .04f, dial)
            }
        }
        dial.color = 0xbbeddece.toInt()
        canvas.drawLines(marks, dial)
        trackPaint.strokeWidth = radius * .033f
        activePaint.strokeWidth = trackPaint.strokeWidth
        trackPaint.color = trackColor
        canvas.drawArc(arcRect, startAngle, totalSweep, false, trackPaint)

        // Subtle redline zone marker (6000..7000 rpm)
        trackPaint.color = Color.argb(95, 224, 82, 82)
        val redStart = startAngle + totalSweep * (6000f / 7000f)
        canvas.drawArc(arcRect, redStart, totalSweep * (1000f / 7000f), false, trackPaint)

        val rpm = rpmValue
        if (rpm != null && needle > 0) {
            val frac = (needle / 7000f).coerceIn(0f, 1f)
            activePaint.color = if (rpm >= 6000) redlineColor else accentColor
            canvas.drawArc(arcRect, startAngle, totalSweep * frac, false, activePaint)
        }

        val speedAlpha = if (speedText == "—" || speedStale) 146 else 255
        speedPaint.color = Color.WHITE
        speedPaint.alpha = speedAlpha
        speedPaint.textSize = radius * 0.62f
        canvas.drawText(speedText, cx, cy + radius * 0.14f, speedPaint)

        unitPaint.color = 0xffd9d4cd.toInt()
        unitPaint.textSize = radius * 0.14f
        canvas.drawText("км/ч", cx, cy + radius * 0.34f, unitPaint)

        val rpmLabel = if (rpm != null) "$rpm об/мин" else "— об/мин"
        canvas.drawText(rpmLabel, cx, cy + radius * 0.70f, unitPaint)

        gearPaint.color = accentColor
        gearPaint.textSize = radius * 0.24f
        canvas.drawText(gearText, cx, cy - radius * 0.32f, gearPaint)
    }
}

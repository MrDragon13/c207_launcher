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
    private var rpmStale = false
    private var needle = 0f
    private var targetRpm = 0f
    private var needleVelocity = 0f
    private var lastFrameNs = 0L
    private val dial = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val marks = FloatArray(71 * 4)
    private val labelX = FloatArray(8)
    private val labelY = FloatArray(8)
    private var geomCx = 0f
    private var geomCy = 0f
    private var geomRadius = 80f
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

    fun updateMetrics(speed: Int?, rpm: Int?, gear: String?, speedStale: Boolean = false, rpmStale: Boolean = false) {
        val nextSpeed = speed?.toString() ?: "—"
        val nextGear = gear ?: "—"
        if (nextSpeed != speedText || rpm != rpmValue || nextGear != gearText || this.speedStale != speedStale || this.rpmStale != rpmStale) {
            this.speedStale = speedStale
            this.rpmStale = rpmStale
            if (rpmValue != rpm) {
                // Ease toward the target inside the draw loop instead of restarting
                // a 180ms animator per sample: continuous, no per-update jerks.
                targetRpm = (rpm ?: 0).coerceIn(0, 7000).toFloat()
                if (!isShown || !motionEnabled) {
                    needle = targetRpm
                    needleVelocity = 0f
                    lastFrameNs = 0L
                } else {
                    postInvalidateOnAnimation()
                }
            }
            speedText = nextSpeed
            rpmValue = rpm?.coerceIn(0, 7000)
            gearText = nextGear
            speedPaint.alpha = if (speedStale) 150 else 255
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        geomCx = w / 2f
        geomCy = h / 2f
        geomRadius = (minOf(w, h) * 0.45f).coerceAtLeast(80f)
        arcRect.set(geomCx - geomRadius, geomCy - geomRadius, geomCx + geomRadius, geomCy + geomRadius)
        val labelOffsetY = geomRadius * 0.04f
        for (index in 0..70) {
            val theta = Math.toRadians(140.0 + index * 260.0 / 70.0)
            val x = kotlin.math.cos(theta).toFloat() * geomRadius
            val y = kotlin.math.sin(theta).toFloat() * geomRadius
            val inner = if (index % 10 == 0) .84f else if (index % 5 == 0) .87f else .90f
            marks[index * 4] = geomCx + x * inner
            marks[index * 4 + 1] = geomCy + y * inner
            marks[index * 4 + 2] = geomCx + x * .935f
            marks[index * 4 + 3] = geomCy + y * .935f
            if (index % 10 == 0) {
                val digit = index / 10
                labelX[digit] = geomCx + x * .751f
                labelY[digit] = geomCy + y * .751f + labelOffsetY
            }
        }
        trackPaint.strokeWidth = geomRadius * .033f
        activePaint.strokeWidth = trackPaint.strokeWidth
        dial.textSize = geomRadius * .111f
        speedPaint.textSize = geomRadius * 0.62f
        unitPaint.textSize = geomRadius * 0.14f
        gearPaint.textSize = geomRadius * 0.24f
    }

    override fun onDetachedFromWindow() {
        lastFrameNs = 0L
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // A critically damped second-order response preserves needle velocity
        // between the OEM's irregular ~400–800 ms samples.  No reset or
        // sharp acceleration at each new reading; no overshoot of the target.
        val nowNs = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 1f / 60f
            else ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
        lastFrameNs = nowNs
        if (motionEnabled && isShown) {
            val omega = 7f
            val error = needle - targetRpm
            val velocityTerm = needleVelocity + omega * error
            val decay = kotlin.math.exp(-omega * dt)
            val nextError = (error + velocityTerm * dt) * decay
            needleVelocity = (needleVelocity - omega * velocityTerm * dt) * decay
            needle = (targetRpm + nextError).coerceIn(0f, 7000f)
            if (error * nextError <= 0f || (kotlin.math.abs(nextError) < 0.5f && kotlin.math.abs(needleVelocity) < 5f)) {
                needle = targetRpm
                needleVelocity = 0f
                lastFrameNs = 0L
            } else {
                postInvalidateOnAnimation()
            }
        } else {
            needle = targetRpm
            needleVelocity = 0f
            lastFrameNs = 0L
        }
        val cx = geomCx
        val cy = geomCy
        val radius = geomRadius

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
        for (digit in 0..7) {
            dial.color = if (digit >= 6) redlineColor else Color.WHITE
            canvas.drawText(digit.toString(), labelX[digit], labelY[digit], dial)
        }
        dial.color = 0xbbeddece.toInt()
        canvas.drawLines(marks, dial)
        trackPaint.color = trackColor
        canvas.drawArc(arcRect, startAngle, totalSweep, false, trackPaint)

        // Subtle redline zone marker (6000..7000 rpm)
        trackPaint.color = Color.argb(95, 224, 82, 82)
        val redStart = startAngle + totalSweep * (6000f / 7000f)
        canvas.drawArc(arcRect, redStart, totalSweep * (1000f / 7000f), false, trackPaint)

        val rpm = rpmValue
        if (rpm != null && needle > 0) {
            val frac = (needle / 7000f).coerceIn(0f, 1f)
            activePaint.color = if (needle >= 6000) redlineColor else accentColor
            activePaint.alpha = if (rpmStale) 100 else 255
            canvas.drawArc(arcRect, startAngle, totalSweep * frac, false, activePaint)
        }

        val speedAlpha = if (speedText == "—" || speedStale) 146 else 255
        speedPaint.color = Color.WHITE
        speedPaint.alpha = speedAlpha
        canvas.drawText(speedText, cx, cy + radius * 0.14f, speedPaint)

        unitPaint.color = 0xffd9d4cd.toInt()
        canvas.drawText("км/ч", cx, cy + radius * 0.34f, unitPaint)

        val rpmLabel = if (rpm != null) "$rpm об/мин" else "— об/мин"
        unitPaint.alpha = if (rpmStale) 120 else 255
        canvas.drawText(rpmLabel, cx, cy + radius * 0.70f, unitPaint)

        gearPaint.color = accentColor
        canvas.drawText(gearText, cx, cy - radius * 0.51f, gearPaint)
    }
}

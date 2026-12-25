package com.c207.drive.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.vehicle.VehicleStatus
import kotlin.math.roundToInt

/** Separate, recessed steering instrument beneath the car and its reflection. */
class CarTelemetryOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val material = InstrumentTexture.get(context.resources)
    private val source = Rect(0, 0, material.width, material.height / 2)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
    }
    private val box = RectF(2f, 4f, 1098f, 84f)
    private val shape = Path().apply { addRoundRect(box, 40f, 40f, Path.Direction.CW) }
    private val tickAngles = intArrayOf(-450, -360, -270, -180, -90, -45, 0, 45, 90, 180, 270, 360, 450)
    private val trackStart = 326f
    private val trackEnd = 1054f
    private val trackY = 35f
    private val center = (trackStart + trackEnd) / 2
    private val angleMotion = InstrumentMotion(15f, .05f)
    private var angle: Float? = null
    private var lastFrameNs = 0L
    private var accent = 0xffc5a675.toInt()
    private var primary = 0xfff1eee8.toInt()
    private var secondary = 0xffb5b0a6.toInt()
    private var backing: Bitmap? = null
    private var mark = markerGradient()
    private var active = activeGradient()
    var motionMode = MotionMode.FULL
        set(value) {
            if (field == value) return
            field = value
            if (value == MotionMode.OFF) angleMotion.snap()
            invalidate()
        }

    fun setPalette(accent: Int, primary: Int, secondary: Int) {
        if (this.accent == accent && this.primary == primary && this.secondary == secondary) return
        this.accent = accent
        this.primary = primary
        this.secondary = secondary
        mark = markerGradient()
        active = activeGradient()
        rebuildBacking()
        invalidate()
    }

    fun update(next: VehicleStatus) {
        val value = next.steeringAngleDeg?.takeIf(Float::isFinite)
        if (angle == value) return
        angle = value
        angleMotion.retarget(value, isShown && motionMode != MotionMode.OFF)
        contentDescription = value?.let { "Угол руля ${angleLabel(it)}" }.orEmpty()
        invalidate()
    }

    private fun markerGradient() = RadialGradient(-2f, -3f, 13f,
        intArrayOf(ColorUtils.blendARGB(accent, Color.WHITE, .7f), accent,
            ColorUtils.blendARGB(accent, Color.BLACK, .3f)), null, Shader.TileMode.CLAMP)

    private fun activeGradient() = LinearGradient(0f, trackY - 5f, 0f, trackY + 5f,
        intArrayOf(ColorUtils.blendARGB(accent, Color.WHITE, .7f),
            accent, ColorUtils.blendARGB(accent, Color.BLACK, .22f)),
        null, Shader.TileMode.CLAMP)

    private fun angleLabel(value: Float): String {
        val whole = value.roundToInt()
        return when {
            whole < 0 -> "−${-whole}°"
            whole > 0 -> "+$whole°"
            else -> "0°"
        }
    }

    private fun trackX(value: Float) = trackStart + steeringTrackFraction(value) * (trackEnd - trackStart)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildBacking()
    }

    override fun onDetachedFromWindow() {
        lastFrameNs = 0L
        backing = null
        super.onDetachedFromWindow()
    }

    private fun transform(c: Canvas) {
        val scale = minOf(width * .86f / DESIGN_WIDTH, height / DESIGN_HEIGHT)
        c.translate((width - DESIGN_WIDTH * scale) / 2f, (height - DESIGN_HEIGHT * scale) / 2f)
        c.scale(scale, scale)
    }

    private fun rebuildBacking() {
        if (width <= 0 || height <= 0) return
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        transform(canvas)
        val day = ColorUtils.calculateLuminance(primary) < .35
        paint.style = Paint.Style.FILL
        paint.color = if (day) 0xD9D4C9B9.toInt() else 0xEB121315.toInt()
        canvas.drawPath(shape, paint)
        val clip = canvas.save()
        canvas.clipPath(shape)
        bitmapPaint.alpha = if (day) 47 else 193
        canvas.drawBitmap(material, source, box, bitmapPaint)
        bitmapPaint.alpha = 255
        paint.color = Color.WHITE
        paint.shader = LinearGradient(0f, box.top, 0f, box.bottom,
            if (day) intArrayOf(0x33FFFFFF, 0x33FFFFFF, 0x22000000)
            else intArrayOf(0x337F715D, 0x66101113, 0xAB111214.toInt()),
            floatArrayOf(0f, .48f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(box, paint)
        paint.shader = null
        canvas.restoreToCount(clip)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.8f
        paint.shader = LinearGradient(20f, box.top, 1060f, box.bottom,
            intArrayOf(ColorUtils.blendARGB(accent, Color.WHITE, .5f), color(accent, 70), color(accent, 230)),
            floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPath(shape, paint)
        paint.shader = null
        paint.strokeWidth = 1f
        paint.color = color(accent, 106)
        canvas.drawLine(287f, 21f, 287f, 69f, paint)

        drawWheel(canvas, 48f, 44f)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 10f
        paint.color = if (day) 0x503F362C else 0xff282827.toInt()
        canvas.drawLine(trackStart, trackY, trackEnd, trackY, paint)
        paint.strokeWidth = 2f
        paint.color = color(secondary, 130)
        canvas.drawLine(trackStart, trackY - 4f, trackEnd, trackY - 4f, paint)

        for (tick in tickAngles) {
            val x = trackX(tick.toFloat())
            val major = tick == 0 || kotlin.math.abs(tick) == 90 || kotlin.math.abs(tick) == 450
            paint.strokeWidth = if (tick == 0) 3.2f else if (major) 2f else 1.15f
            paint.color = if (major) secondary else color(secondary, 120)
            canvas.drawLine(x, trackY - if (major) 14f else 8f, x, trackY + if (major) 8f else 3f, paint)
            if (major) {
                label.textSize = 21f
                label.color = if (tick == 0) primary else secondary
                canvas.drawText(angleLabel(tick.toFloat()), x, 69f, label)
            }
        }
        backing = image
    }

    private fun drawWheel(c: Canvas, x: Float, y: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3.2f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = accent
        c.drawCircle(x, y, 18f, paint)
        c.drawLine(x - 15f, y - 4f, x + 15f, y - 4f, paint)
        c.drawLine(x, y - 3f, x - 5f, y + 15f, paint)
        c.drawLine(x, y - 3f, x + 5f, y + 15f, paint)
        paint.style = Paint.Style.FILL
        c.drawCircle(x, y - 3f, 4.5f, paint)
    }

    private fun color(c: Int, alpha: Int) = ColorUtils.setAlphaComponent(c, alpha)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val actual = angle ?: return
        if (width <= 0 || height <= 0) return
        if (backing == null) rebuildBacking()
        backing?.let { canvas.drawBitmap(it, 0f, 0f, bitmapPaint) }
        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 1f / 60f else (now - lastFrameNs) / 1_000_000_000f
        val running = if (motionMode != MotionMode.OFF && isShown)
            angleMotion.advance(dt, if (motionMode == MotionMode.REDUCED) 1.65f else 1f)
        else { angleMotion.snap(); false }
        lastFrameNs = if (running) now else 0L
        if (running) postInvalidateOnAnimation()
        val save = canvas.save()
        transform(canvas)
        label.color = primary
        label.textSize = 32f
        label.textAlign = Paint.Align.LEFT
        canvas.drawText("Руль ${angleLabel(actual)}", 79f, 55f, label)
        label.textAlign = Paint.Align.CENTER
        val x = trackX(angleMotion.value)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        if (kotlin.math.abs(x - center) > .5f) {
            paint.strokeWidth = 20f
            paint.color = color(accent, 20)
            canvas.drawLine(center, trackY, x, trackY, paint)
            paint.strokeWidth = 8f
            paint.color = Color.WHITE
            paint.shader = active
            canvas.drawLine(center, trackY, x, trackY, paint)
            paint.shader = null
        }
        paint.strokeWidth = 3f
        paint.color = ColorUtils.blendARGB(accent, Color.WHITE, .6f)
        canvas.drawLine(center, trackY - 15f, center, trackY + 7f, paint)
        val marker = canvas.save()
        canvas.translate(x, trackY)
        paint.style = Paint.Style.FILL
        paint.color = color(accent, 38)
        canvas.drawCircle(0f, 0f, 17f, paint)
        paint.color = Color.WHITE
        paint.shader = mark
        canvas.drawCircle(0f, 0f, 10.5f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.3f
        paint.color = ColorUtils.blendARGB(accent, Color.WHITE, .6f)
        canvas.drawCircle(0f, 0f, 10.5f, paint)
        canvas.restoreToCount(marker)
        canvas.restoreToCount(save)
    }

    companion object {
        private const val DESIGN_WIDTH = 1100f
        private const val DESIGN_HEIGHT = 88f
    }
}

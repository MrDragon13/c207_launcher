package com.c207.drive.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import androidx.core.graphics.ColorUtils
import com.c207.drive.shell.v3.MotionMode

/**
 * Performance instrument deck. Static machined graphite and curved metalwork
 * are baked into a size-specific backing. Only the real reading overlays are
 * redrawn during animation.
 */
class SportCockpitView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private data class Readings(
        val speed: Int? = null, val rpm: Int? = null, val gear: String? = null,
        val speedStale: Boolean = false, val rpmStale: Boolean = false,
        val gas: Int? = null, val coolant: Int? = null, val voltage: Float? = null,
        val fuel: Int? = null, val range: Int? = null, val rangeEstimated: Boolean = false
    )
    private enum class Metric { COOLANT, BATTERY, FUEL, RANGE }

    private var readings = Readings()
    private var visibleMetrics = emptyList<Metric>()
    private val metricLabels = Array(4) { "" }
    private var speedLabel = "—"
    private var gearLabel = "—"
    private var rpmValueLabel = "—"
    private var rpmLabel = "— об/мин"
    private var gasLabel = ""
    private val digitLabels = Array(8) { it.toString() }
    var motionMode = MotionMode.FULL
        set(value) {
            if (field == value) return
            field = value
            if (value == MotionMode.OFF) meters.forEach(InstrumentMotion::snap)
            invalidate()
        }
    private var lastFrameNs = 0L
    private val rpmMotion = InstrumentMotion(9f, .0001f)
    private val gasMotion = InstrumentMotion(14f)
    private val coolantMotion = InstrumentMotion(8f)
    private val voltageMotion = InstrumentMotion(8f)
    private val fuelMotion = InstrumentMotion(8f)
    private val rangeMotion = InstrumentMotion(8f)
    private val meters = listOf(rpmMotion, gasMotion, coolantMotion, voltageMotion, fuelMotion, rangeMotion)

    private val material = InstrumentTexture.get(context.resources)
    private val textureSource = Rect(0, 0, material.width, material.height / 2)
    private val textureDest = RectF(0f, 0f, W, H)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val type = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val bold = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val sport = Typeface.create("sans-serif", Typeface.BOLD_ITALIC)
    private val normal = Typeface.create("sans-serif", Typeface.NORMAL)
    private val tickPoints = FloatArray(71 * 4)
    private val labels = FloatArray(8 * 2)
    private val point = FloatArray(2)
    private val tangent = FloatArray(2)
    private val activePath = Path()
    private val redPath = Path()
    private val barPath = Path()
    private val iconPath = Path()
    private val iconBounds = RectF()
    private val gasBox = RectF(34f, 345f, 880f, 404f)
    private val gasTrack = RectF(235f, 365f, 853f, 384f)
    private var backing: Bitmap? = null

    private val hood = Path().apply {
        moveTo(7f, 530f)
        cubicTo(20f, 392f, 48f, 188f, 158f, 92f)
        cubicTo(328f, -34f, 668f, -4f, 842f, 76f)
        cubicTo(870f, 89f, 888f, 102f, 900f, 118f)
        lineTo(900f, 530f)
        close()
    }
    private val outerRidge = Path().apply {
        moveTo(6f, 422f)
        cubicTo(28f, 258f, 78f, 120f, 214f, 58f)
        cubicTo(422f, -28f, 724f, 4f, 902f, 115f)
    }
    private val innerWave = Path().apply {
        moveTo(12f, 443f)
        cubicTo(76f, 266f, 188f, 130f, 330f, 152f)
        cubicTo(460f, 157f, 520f, 242f, 637f, 270f)
        cubicTo(723f, 289f, 823f, 271f, 898f, 274f)
    }
    private val metricsShelf = Path().apply {
        moveTo(26f, 496f)
        cubicTo(30f, 444f, 62f, 417f, 122f, 416f)
        lineTo(862f, 416f)
    }
    private val innerBody = Path().apply {
        addPath(innerWave)
        lineTo(900f, 530f)
        lineTo(7f, 530f)
        close()
    }
    private val tach = Path().apply {
        moveTo(61f, 261f)
        cubicTo(149f, 142f, 230f, 96f, 365f, 75f)
        cubicTo(526f, 41f, 716f, 63f, 852f, 155f)
    }
    private val measure = PathMeasure(tach, false)
    private val length = measure.length

    private var accent = 0xffc5a675.toInt()
    private var primary = 0xfff1eee8.toInt()
    private var secondary = 0xffb5b0a6.toInt()
    private var track = 0x3cffffff
    private var day = false
    private var metal = champagne(0f, 110f, 450f, 257f)
    private var gasMetal = champagne(0f, gasTrack.top, 0f, gasTrack.bottom)
    private var metricMetal = champagne(0f, 480f, 0f, 502f)
    private var gasFace = gasGlass()
    private val fadeMask = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    private val redline = 0xffce5149.toInt()
    private val redMetal = LinearGradient(0f, 85f, 0f, 213f,
        intArrayOf(0xfff6aaa0.toInt(), 0xffa02e2a.toInt()), null, Shader.TileMode.CLAMP)

    init {
        for (i in 0..70) {
            measure.getPosTan(length * i / 70f, point, tangent)
            val nx = tangent[1]
            val ny = -tangent[0]
            val extent = if (i % 10 == 0) 20f else if (i % 5 == 0) 14f else 9f
            val j = i * 4
            tickPoints[j] = point[0] + nx * 7f
            tickPoints[j + 1] = point[1] + ny * 7f
            tickPoints[j + 2] = point[0] + nx * extent
            tickPoints[j + 3] = point[1] + ny * extent
            if (i % 10 == 0) {
                val digit = i / 10 * 2
                labels[digit] = point[0] + nx * 29f
                labels[digit + 1] = point[1] + ny * 29f + 9f
            }
        }
        measure.getSegment(length * 6f / 7f, length, redPath, true)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setPalette(track: Int, accent: Int, primary: Int, secondary: Int) {
        if (this.track == track && this.accent == accent && this.primary == primary && this.secondary == secondary) return
        this.track = track
        this.accent = accent
        this.primary = primary
        this.secondary = secondary
        day = ColorUtils.calculateLuminance(primary) < .35
        metal = champagne(0f, 110f, 450f, 257f)
        gasMetal = champagne(0f, gasTrack.top, 0f, gasTrack.bottom)
        metricMetal = champagne(0f, 480f, 0f, 502f)
        gasFace = gasGlass()
        rebuildBacking()
        invalidate()
    }

    fun updateMetrics(
        speed: Int?, rpm: Int?, gear: String?, speedStale: Boolean, rpmStale: Boolean,
        gas: Int?, coolant: Int?, voltage: Float?, fuel: Int?, range: Int?,
        rangeEstimated: Boolean = false
    ) {
        val next = Readings(speed, rpm, gear, speedStale, rpmStale, gas, coolant, voltage, fuel, range, rangeEstimated)
        if (next == readings) return
        readings = next
        speedLabel = speed?.toString() ?: "—"
        gearLabel = gear ?: "—"
        rpmValueLabel = rpm?.toString() ?: "—"
        rpmLabel = rpm?.let { "$it об/мин" } ?: "— об/мин"
        gasLabel = gas?.let { "Газ $it%" }.orEmpty()
        visibleMetrics = listOfNotNull(Metric.COOLANT.takeIf { coolant != null },
            Metric.BATTERY.takeIf { voltage != null }, Metric.FUEL.takeIf { fuel != null },
            Metric.RANGE.takeIf { range != null })
        metricLabels[Metric.COOLANT.ordinal] = coolant?.let { "$it °C" }.orEmpty()
        metricLabels[Metric.BATTERY.ordinal] = voltage?.let { "%.1f В".format(it) }.orEmpty()
        metricLabels[Metric.FUEL.ordinal] = fuel?.let { "$it %" }.orEmpty()
        metricLabels[Metric.RANGE.ordinal] = range?.let { if (rangeEstimated) "~$it км" else "$it км" }.orEmpty()
        val animate = isShown && motionMode != MotionMode.OFF
        rpmMotion.retarget(rpm?.coerceIn(0, 7000)?.div(7000f), animate)
        gasMotion.retarget(gas?.coerceIn(0, 100)?.div(100f), animate)
        coolantMotion.retarget(coolant?.div(120f)?.coerceIn(0f, 1f), animate)
        voltageMotion.retarget(voltage?.let { ((it - 9f) / 7f).coerceIn(0f, 1f) }, animate)
        fuelMotion.retarget(fuel?.coerceIn(0, 100)?.div(100f), animate)
        rangeMotion.retarget(range?.div(700f)?.coerceIn(0f, 1f), animate)
        contentDescription = listOfNotNull(
            speed?.let { "$it км/ч" }, rpm?.let { "$it об/мин" }, gear?.let { "Передача $it" },
            gas?.let { "Газ $it%" }, coolant?.let { "ОЖ $it °C" }, voltage?.let { "АКБ $it В" },
            fuel?.let { "Топливо $it%" }, range?.let { "Запас хода " + (if (rangeEstimated) "~" else "") + "$it км" }
        ).joinToString(", ")
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildBacking()
    }

    override fun onDetachedFromWindow() {
        lastFrameNs = 0L
        backing = null
        super.onDetachedFromWindow()
    }

    private fun champagne(x0: Float, y0: Float, x1: Float, y1: Float): LinearGradient =
        LinearGradient(x0, y0, x1, y1,
            intArrayOf(ColorUtils.blendARGB(accent, Color.WHITE, .70f),
                ColorUtils.blendARGB(accent, Color.WHITE, .22f), accent,
                ColorUtils.blendARGB(accent, Color.BLACK, .27f)),
            floatArrayOf(0f, .26f, .63f, 1f), Shader.TileMode.CLAMP)

    private fun gasGlass() = LinearGradient(gasBox.left, gasBox.top, gasBox.right, gasBox.bottom,
        if (day) intArrayOf(0xAAC8BAA8.toInt(), 0x88FFFFFF.toInt())
        else intArrayOf(0xC43B3833.toInt(), 0xDC101113.toInt()),
        null, Shader.TileMode.CLAMP)

    private fun color(value: Int, alpha: Int) = ColorUtils.setAlphaComponent(value, alpha)

    private fun fill(c: Canvas, path: Path, value: Int) {
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = value
        c.drawPath(path, paint)
    }

    private fun stroke(c: Canvas, path: Path, value: Int, width: Float, shader: Shader? = null, cap: Paint.Cap = Paint.Cap.ROUND) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeCap = cap
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = value
        paint.shader = shader
        c.drawPath(path, paint)
        paint.shader = null
    }

    private fun rebuildBacking() {
        if (width <= 0 || height <= 0) return
        val b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.scale(width / W, height / H)
        fill(c, hood, if (day) 0xEBDACFC1.toInt() else 0xDB0C0D10.toInt())
        val save = c.save()
        c.clipPath(hood)
        bitmapPaint.alpha = if (day) 45 else 220
        c.drawBitmap(material, textureSource, textureDest, bitmapPaint)
        bitmapPaint.alpha = 255
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.shader = LinearGradient(25f, 100f, 875f, 530f,
            if (day) intArrayOf(0x18FFFFFF, 0x44FFFFFF, 0x20FFFFFF)
            else intArrayOf(0xA0000000.toInt(), 0x40000000, 0x75000000),
            floatArrayOf(0f, .57f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(textureDest, paint)
        paint.shader = null
        c.restoreToCount(save)
        // Softened machined graphite body dissolving seamlessly into the stage.
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.shader = LinearGradient(0f, 166f, 0f, 524f,
            if (day) intArrayOf(0x11FFFFFF, 0x55F4ECE0, 0x00232323)
            else intArrayOf(0x280E1013, 0x8008090B.toInt(), 0x0008090B),
            floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(innerBody, paint)
        paint.shader = null

        // Refined beveled rim with warm champagne crest highlight peaking around 2–5.
        val rim = LinearGradient(25f, 440f, 830f, 33f,
            intArrayOf(0x00000000, color(accent, 145), ColorUtils.blendARGB(accent, Color.WHITE, .62f), color(accent, 90)),
            floatArrayOf(0f, .24f, .54f, 1f), Shader.TileMode.CLAMP)
        stroke(c, outerRidge, color(accent, 13), 16f)
        stroke(c, outerRidge, color(accent, 28), 7f)
        stroke(c, outerRidge, color(Color.BLACK, 55), 2.1f)
        stroke(c, outerRidge, Color.WHITE, 1.85f, rim)
        stroke(c, innerWave, color(Color.BLACK, 60), 4.5f)
        stroke(c, innerWave, color(accent, 32), 3.4f)
        stroke(c, innerWave, Color.WHITE, 1.55f, LinearGradient(15f, 425f, 865f, 220f,
            intArrayOf(0x00FFFFFF, color(accent, 195), color(accent, 52)),
            floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP))
        stroke(c, metricsShelf, color(accent, 18), 5f)
        stroke(c, metricsShelf, Color.WHITE, 1.35f, LinearGradient(26f, 496f, 862f, 416f,
            intArrayOf(0x00FFFFFF, color(accent, 165), color(accent, 110), 0x00FFFFFF),
            floatArrayOf(0f, .16f, .78f, 1f), Shader.TileMode.CLAMP))

        stroke(c, tach, color(Color.BLACK, 120), 17f, cap = Paint.Cap.BUTT)
        stroke(c, tach, color(accent, 42), 15.5f, cap = Paint.Cap.BUTT)
        stroke(c, tach, if (day) 0xff9a938b.toInt() else 0xff292725.toInt(), 14f, cap = Paint.Cap.BUTT)
        stroke(c, tach, Color.WHITE, 13.5f, LinearGradient(0f, 80f, 0f, 270f,
            intArrayOf(if (day) 0xffaaa29a.toInt() else 0xff44403a.toInt(),
                if (day) 0xffd9d2c8.toInt() else 0xff18191b.toInt()), null, Shader.TileMode.CLAMP), Paint.Cap.BUTT)
        stroke(c, redPath, color(redline, 148), 13.5f, cap = Paint.Cap.BUTT)
        // Smooth multi-edge alpha feather so the sculpted housing dissolves organically.
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.xfermode = fadeMask
        paint.shader = LinearGradient(0f, 412f, 0f, H - 10f,
            intArrayOf(Color.WHITE, 0xD8FFFFFF.toInt(), 0x55FFFFFF, 0x00000000),
            floatArrayOf(0f, .44f, .78f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(textureDest, paint)
        paint.shader = LinearGradient(0f, 0f, 64f, 0f,
            intArrayOf(0x00000000, 0xCCFFFFFF.toInt(), Color.WHITE),
            floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(textureDest, paint)
        paint.shader = LinearGradient(866f, 0f, W, 0f,
            intArrayOf(Color.WHITE, 0xE8FFFFFF.toInt(), 0x00FFFFFF),
            floatArrayOf(0f, .62f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(textureDest, paint)
        paint.shader = null
        paint.xfermode = null
        backing = b
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        if (backing == null) rebuildBacking()
        backing?.let { canvas.drawBitmap(it, 0f, 0f, bitmapPaint) }
        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 1f / 60f else (now - lastFrameNs) / 1_000_000_000f
        var running = false
        if (motionMode != MotionMode.OFF && isShown) {
            val multiplier = if (motionMode == MotionMode.REDUCED) 1.65f else 1f
            for (meter in meters) if (meter.advance(dt, multiplier)) running = true
        } else meters.forEach(InstrumentMotion::snap)
        lastFrameNs = if (running) now else 0L
        if (running) postInvalidateOnAnimation()

        val save = canvas.save()
        canvas.scale(width / W, height / H)
        drawTach(canvas)
        drawPrimary(canvas)
        if (readings.gas != null) drawGas(canvas)
        drawMetrics(canvas)
        canvas.restoreToCount(save)
    }

    private fun drawTach(c: Canvas) {
        val fraction = rpmMotion.value.coerceIn(0f, 1f)
        if (readings.rpm != null && fraction > 0f) {
            val end = length * fraction
            val redStart = length * 6f / 7f
            activePath.rewind()
            measure.getSegment(0f, minOf(end, redStart), activePath, true)
            val alpha = if (readings.rpmStale) 120 else 255
            stroke(c, activePath, color(accent, alpha / 5), 32f, cap = Paint.Cap.BUTT)
            stroke(c, activePath, color(accent, alpha / 3), 21f, cap = Paint.Cap.BUTT)
            stroke(c, activePath, color(Color.WHITE, alpha), 13.5f, metal, Paint.Cap.BUTT)
            val layer = c.save()
            c.translate(0f, -3.0f)
            stroke(c, activePath, color(ColorUtils.blendARGB(accent, Color.WHITE, .75f), alpha), 1.8f, cap = Paint.Cap.BUTT)
            c.restoreToCount(layer)
            if (end > redStart) {
                activePath.rewind()
                measure.getSegment(redStart, end, activePath, true)
                stroke(c, activePath, color(Color.WHITE, alpha), 13.5f, redMetal, Paint.Cap.BUTT)
            }
            measure.getPosTan(end, point, tangent)
            paint.style = Paint.Style.FILL
            paint.color = color(0xfffcecd2.toInt(), alpha / 4)
            c.drawCircle(point[0], point[1], 14f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.6f
            paint.strokeCap = Paint.Cap.ROUND
            paint.color = color(0xfffff5e2.toInt(), alpha)
            c.drawLine(point[0] - tangent[1] * 8f, point[1] + tangent[0] * 8f,
                point[0] + tangent[1] * 14f, point[1] - tangent[0] * 14f, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.BUTT
        for (i in 0..70) {
            paint.strokeWidth = if (i % 10 == 0) 2.4f else if (i % 5 == 0) 1.6f else 1.1f
            paint.color = when {
                i >= 60 -> color(redline, if (i % 10 == 0) 255 else 165)
                i / 70f <= fraction && readings.rpm != null -> color(0xffffeed1.toInt(), 230)
                else -> color(secondary, if (i % 10 == 0) 205 else 145)
            }
            c.drawLines(tickPoints, i * 4, 4, paint)
        }
        for (i in 0..7) label(c, digitLabels[i], labels[i * 2], labels[i * 2 + 1], 32f,
            if (i >= 6) redline else primary, bold)
    }

    private fun drawPrimary(c: Canvas) {
        val s = readings
        label(c, speedLabel, 248f, 294f, 113f,
            color(primary, if (s.speedStale || s.speed == null) 145 else 255), sport)
        label(c, "км/ч", 248f, 327f, 27f, secondary, normal)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = color(accent, 95)
        c.drawLine(413f, 213f, 399f, 316f, paint)
        label(c, gearLabel, 481f, 288f, 75f, accent, sport)
        val rpmAlpha = if (s.rpmStale) 140 else 255
        type.textAlign = Paint.Align.RIGHT
        label(c, rpmValueLabel, 712f, 217f, 34f, color(primary, rpmAlpha), sport)
        type.textAlign = Paint.Align.LEFT
        label(c, " об/мин", 718f, 217f, 26f, color(secondary, rpmAlpha), normal)
        type.textAlign = Paint.Align.CENTER
    }

    private fun drawGas(c: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.shader = gasFace
        c.drawRoundRect(gasBox, 25f, 25f, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.4f
        paint.color = color(accent, 100)
        c.drawRoundRect(gasBox, 25f, 25f, paint)
        label(c, gasLabel, 130f, 383f, 27f, primary, bold)
        paint.style = Paint.Style.FILL
        paint.color = if (day) 0x3C332B27 else 0xff222221.toInt()
        c.drawRoundRect(gasTrack, gasTrack.height() / 2, gasTrack.height() / 2, paint)
        val progress = gasMotion.value.coerceIn(0f, 1f)
        if (progress > 0f) {
            val fillRight = gasTrack.left + gasTrack.width() * progress
            paint.style = Paint.Style.FILL
            paint.color = color(accent, 34)
            c.drawRoundRect(gasTrack.left - 3f, gasTrack.top - 4f, fillRight + 3f, gasTrack.bottom + 4f,
                gasTrack.height(), gasTrack.height(), paint)
            val save = c.save()
            c.clipRect(gasTrack.left, gasTrack.top, fillRight, gasTrack.bottom)
            paint.color = Color.WHITE
            paint.shader = gasMetal
            c.drawRoundRect(gasTrack, gasTrack.height() / 2, gasTrack.height() / 2, paint)
            paint.shader = null
            c.restoreToCount(save)
        }
    }

    private fun drawMetrics(c: Canvas) {
        val s = readings
        val visible = visibleMetrics
        if (visible.isEmpty()) return
        val startX = if (visible.size == 4) 48f else 32f
        val totalWidth = if (visible.size == 4) 822f else 848f
        val slotWidth = totalWidth / visible.size
        val y = if (s.gas != null) 450f else 420f
        visible.forEachIndexed { index, metric ->
            val left = startX + index * slotWidth
            if (index > 0) {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 1.3f
                paint.color = color(accent, 65)
                c.drawLine(left, y - 16f, left, y + 67f, paint)
            }
            val value = metricLabels[metric.ordinal]
            val warning = (metric == Metric.BATTERY && s.voltage != null && s.voltage < 12f) ||
                (metric == Metric.FUEL && s.fuel != null && s.fuel <= 15) ||
                (metric == Metric.RANGE && s.range != null && s.range <= 80)
            val tint = if (warning) 0xffe6ad58.toInt() else primary
            val iconX = left + slotWidth * .20f
            drawMetricIcon(c, metric, iconX, y + 3f, tint)
            label(c, value, left + slotWidth * .62f, y + 14f,
                if (visible.size == 4) 26f else 34f, tint, bold)
            val progress = when(metric) {
                Metric.COOLANT -> coolantMotion.value
                Metric.BATTERY -> voltageMotion.value
                Metric.FUEL -> fuelMotion.value
                Metric.RANGE -> rangeMotion.value
            }
            val pad = if (visible.size == 4) 16f else 22f
            val bx = left + pad
            val bw = slotWidth - pad * 2f
            val by = y + 43f
            // A sculpted angled end follows the diagonal Performance trim.
            barPath.rewind()
            barPath.moveTo(bx, by + 13f)
            barPath.lineTo(bx + 12f, by)
            barPath.lineTo(bx + bw, by)
            barPath.lineTo(bx + bw - 12f, by + 13f)
            barPath.close()
            fill(c, barPath, if (day) 0x55655C52 else 0xff2a2926.toInt())
            val save = c.save()
            c.clipRect(bx, by, bx + bw * progress.coerceIn(0f, 1f), by + 13f)
            paint.style = Paint.Style.FILL
            paint.color = if (warning) tint else Color.WHITE
            paint.shader = if (warning) null else metricMetal
            c.drawPath(barPath, paint)
            paint.shader = null
            c.restoreToCount(save)
            stroke(c, barPath, color(accent, 115), 1.2f)
        }
    }

    private fun drawMetricIcon(c: Canvas, metric: Metric, x: Float, y: Float, tint: Int) {
        val hold = c.save()
        c.translate(x, y)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.7f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = tint
        iconPath.rewind()
        when (metric) {
            Metric.COOLANT -> {
                iconBounds.set(-9f, -21f, 2f, 4f)
                c.drawRoundRect(iconBounds, 5f, 5f, paint)
                c.drawCircle(-3.5f, 6f, 7f, paint)
                c.drawLine(-3.5f, -14f, -3.5f, 6f, paint)
                c.drawLine(5f, -15f, 12f, -15f, paint)
                c.drawLine(5f, -8f, 12f, -8f, paint)
                iconPath.moveTo(-19f, 17f)
                iconPath.quadTo(-12f, 12f, -5f, 17f)
                iconPath.quadTo(2f, 22f, 9f, 17f)
                iconPath.quadTo(16f, 12f, 21f, 17f)
                c.drawPath(iconPath, paint)
            }
            Metric.BATTERY -> {
                iconBounds.set(-20f, -13f, 20f, 15f)
                c.drawRoundRect(iconBounds, 2f, 2f, paint)
                c.drawRect(-14f, -17f, -5f, -13f, paint)
                c.drawRect(5f, -17f, 14f, -13f, paint)
                c.drawLine(-15f, 0f, -6f, 0f, paint)
                c.drawLine(5f, 0f, 14f, 0f, paint)
                c.drawLine(9.5f, -5f, 9.5f, 5f, paint)
            }
            Metric.FUEL -> {
                iconBounds.set(-17f, -19f, 3f, 19f)
                c.drawRoundRect(iconBounds, 3f, 3f, paint)
                c.drawRect(-13f, -15f, -1f, -2f, paint)
                c.drawLine(-21f, 20f, 8f, 20f, paint)
                iconPath.moveTo(3f, 0f)
                iconPath.cubicTo(16f, -4f, 7f, 16f, 18f, 16f)
                iconPath.lineTo(18f, -8f)
                iconPath.lineTo(10f, -16f)
                c.drawPath(iconPath, paint)
            }
            Metric.RANGE -> {
                c.drawCircle(0f, 0f, 17f, paint)
                c.drawLine(0f, 8f, 10f, -9f, paint)
                c.drawLine(10f, -9f, 10f, 0f, paint)
                c.drawLine(10f, -9f, 1f, -9f, paint)
            }
        }
        c.restoreToCount(hold)
    }

    private fun label(c: Canvas, text: String, x: Float, y: Float, size: Float, tint: Int, face: Typeface) {
        type.textSize = size
        type.color = tint
        type.typeface = face
        c.drawText(text, x, y, type)
    }

    companion object {
        private const val W = 900f
        private const val H = 550f
    }
}

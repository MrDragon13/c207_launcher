package com.c207.drive.journal

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Draggy-style acceleration & braking timer using the **front axle** `(FL+FR)/2`
 * from `0x203` so RWD wheel-spin on launch does not corrupt `0–100` times.
 *
 * Modes:
 * - Manual armed (`arm()`): waits for full stop (`<1.0 km/h` for 400 ms), then arms
 *   and triggers when front-axle speed crosses `>=1.0 km/h`.
 * - Passive auto-capture: detects `0–100`, `0–60`, `80–120` (gas >= 70%), and `100–0`
 *   braking runs during normal driving without requiring the user to press arm.
 */
class AccelerationTimerEngine {
    private var phase: AccelPhase = AccelPhase.IDLE
    private var manualMode = false
    private var stopSinceMs: Long = 0L
    private var runStartMs: Long = 0L
    private var prevMs: Long = 0L
    private var prevSpeedKmh: Float = 0f
    private var prevAltM: Double? = null
    private var startAltM: Double? = null
    private var distanceM: Double = 0.0
    private var peakG: Float = 0f
    private var currentG: Float = 0f
    private var maxSpeedInRun: Float = 0f
    private var maxGapMs: Long = 0L
    private var invalidReason: String? = null
    private var split30Ms: Int? = null
    private var split60Ms: Int? = null
    private var split80Ms: Int? = null
    private var recorded60: AccelRun? = null
    private var maxRpm: Int = 0
    private var gasSum: Double = 0.0
    private var gasCount: Int = 0
    private var wheelSlip = false
    private var outsideTempC: Float? = null
    private var coolantC: Int? = null
    private var fuelL: Int? = null
    private var acOn: Boolean? = null
    private var lastRun: AccelRun? = null
    private var personalBest0To100Ms: Int? = null
    private var statusText: String = "Нажмите «Подготовить замер»"
    private var armRequestedAtMs = 0L
    private val trace = ArrayList<AccelPoint>()
    private val rollTrace = ArrayList<AccelPoint>()
    private val brakeTrace = ArrayList<AccelPoint>()
    private val distanceRuns = ArrayList<AccelRun>()
    private var distanceCapture: DistanceCapture? = null
    var passiveEnabled = true
        set(value) {
            field = value
            if (!value) {
                rollActive = false
                brakeActive = false
                if (distanceCapture?.manual == false) distanceCapture = null
                if (!manualMode && phase == AccelPhase.RUNNING) cancel()
            }
        }

    private data class DistanceCapture(
        val startMs: Long,
        val manual: Boolean,
        val trace: ArrayList<AccelPoint> = ArrayList(),
        var meters: Double = 0.0,
        var reached100: Boolean = false,
        var peakG: Float = 0f,
        var wheelSlip: Boolean = false
    )

    // Rolling trackers for passive 80–120 and 100–0
    private var rollStartMs: Long = 0L
    private var rollStartDistM: Double = 0.0
    private var rollActive = false
    private var rollPeakG = 0f
    private var rollMaxRpm = 0
    private var rollGasSum = 0.0
    private var rollGasCount = 0

    private var brakeStartMs: Long = 0L
    private var brakeDistM: Double = 0.0
    private var brakeActive = false
    private var brakePeakG = 0f

    fun setPersonalBest(ms: Int?) {
        personalBest0To100Ms = ms
    }

    fun isHighFreqRequired(): Boolean = phase == AccelPhase.WAIT_STOP || phase == AccelPhase.ARMED || phase == AccelPhase.RUNNING || rollActive || brakeActive || distanceCapture != null

    fun takeDistanceRuns(): List<AccelRun> = distanceRuns.toList().also { distanceRuns.clear() }

    fun arm(nowMs: Long, currentFrontSpeedKmh: Float) {
        manualMode = true
        resetRunState()
        distanceCapture = null
        prevMs = 0L // A new manual run requires newly observed samples after this request.
        armRequestedAtMs = nowMs
        if (currentFrontSpeedKmh < 0.2f) {
            phase = AccelPhase.WAIT_STOP
            statusText = "Удерживайте тормоз (0 км/ч)…"
        } else {
            phase = AccelPhase.WAIT_STOP
            statusText = "Остановитесь полностью (<1 км/ч)"
        }
    }

    fun cancel() {
        manualMode = false
        phase = AccelPhase.IDLE
        resetRunState()
        rollActive = false
        brakeActive = false
        distanceCapture = null
        distanceRuns.clear()
        prevMs = 0L
        prevSpeedKmh = 0f
        statusText = "Нажмите «Подготовить замер»"
    }

    fun liveState(speedKmh: Float = prevSpeedKmh, nowMs: Long = prevMs): LiveAccelState {
        val elapsed = if (phase == AccelPhase.RUNNING && runStartMs > 0L) (nowMs - runStartMs).coerceAtLeast(0L) else 0L
        return LiveAccelState(
            phase = phase,
            speedKmh = speedKmh.coerceAtLeast(0f),
            elapsedMs = elapsed,
            peakG = peakG,
            currentG = currentG,
            lastRun = lastRun,
            personalBest0To100Ms = personalBest0To100Ms,
            statusText = statusText,
            wheelSlip = wheelSlip
        )
    }

    fun onSample(
        nowMs: Long,
        flKmh: Float,
        frKmh: Float,
        rlKmh: Float,
        rrKmh: Float,
        rpm: Int? = null,
        gasPct: Int? = null,
        outsideTempC: Float? = null,
        coolantC: Int? = null,
        fuelL: Int? = null,
        acOn: Boolean? = null,
        altM: Double? = null
    ): AccelRun? {
        val frontKmh = ((flKmh + frKmh) / 2f).coerceAtLeast(0f)
        val rearKmh = ((rlKmh + rrKmh) / 2f).coerceAtLeast(0f)
        if (!frontKmh.isFinite() || !rearKmh.isFinite()) return null
        if ((phase == AccelPhase.WAIT_STOP || phase == AccelPhase.ARMED) && nowMs - armRequestedAtMs > 120_000L) {
            cancel()
            return null
        }

        val dtMs = if (prevMs > 0L) nowMs - prevMs else 0L
        if (prevMs > 0L && dtMs <= 0L) return null
        val contiguous = prevMs > 0L && dtMs in 1..350L
        if (!contiguous) {
            rollActive = false
            brakeActive = false
            if (phase != AccelPhase.RUNNING) stopSinceMs = 0L
        }
        val dtSec = (dtMs / 1000f).coerceIn(0f, 2f)
        val rawG = if (dtSec > 0.005f) (((frontKmh - prevSpeedKmh) / 3.6f) / dtSec) / 9.80665f else 0f
        currentG = if (rawG.isFinite()) rawG.coerceIn(-2.5f, 2.5f) else 0f

        val slipNow = (rearKmh - frontKmh) > 2.5f && (gasPct ?: 0) > 20
        advanceDistance(nowMs, frontKmh, dtMs, slipNow)

        var completed: AccelRun? = null

        when (phase) {
            AccelPhase.IDLE, AccelPhase.DONE -> {
                if (frontKmh < 0.2f) {
                    if (stopSinceMs == 0L) stopSinceMs = nowMs
                }
                // Auto-capture 0–100 if user accelerates cleanly from stop with strong throttle
                if (passiveEnabled && contiguous && stopSinceMs > 0L && nowMs - stopSinceMs >= 800L && prevSpeedKmh < 1.0f && frontKmh >= 1.0f && (gasPct ?: 0) >= 65 && !manualMode) {
                    beginRun(nowMs, frontKmh, altM, outsideTempC, coolantC, fuelL, acOn, manual = false)
                }
                if (frontKmh >= 1.0f) stopSinceMs = 0L
            }
            AccelPhase.WAIT_STOP -> {
                if (frontKmh < 0.2f) {
                    if (stopSinceMs == 0L) stopSinceMs = nowMs
                    if (nowMs - stopSinceMs >= 800L) {
                        phase = AccelPhase.ARMED
                        statusText = "ГОТОВО · Старт по движению"
                    }
                } else {
                    stopSinceMs = 0L
                    statusText = "Остановитесь полностью (<1 км/ч)"
                }
            }
            AccelPhase.ARMED -> {
                if (!contiguous) {
                    phase = AccelPhase.WAIT_STOP
                    stopSinceMs = if (frontKmh < 0.2f) nowMs else 0L
                }
                if (contiguous && prevSpeedKmh < 1.0f && frontKmh >= 1.0f) {
                    beginRun(nowMs, frontKmh, altM, outsideTempC, coolantC, fuelL, acOn, manual = true)
                }
            }
            AccelPhase.RUNNING -> {
                if (dtMs > maxGapMs) maxGapMs = dtMs
                appendPoint(trace, runStartMs, nowMs, frontKmh)
                if (frontKmh < maxSpeedInRun - 1.5f) {
                    // Noticeable decel: abort or finalize 0–60 if reached
                    val recorded60Run = recorded60
                    if (recorded60Run != null) {
                        phase = AccelPhase.DONE
                        lastRun = recorded60Run
                        manualMode = false
                        statusText = "0–60: ${String.format(java.util.Locale.US, "%.2f с", recorded60Run.durationMs / 1000f)}"
                    } else if (manualMode) {
                        phase = AccelPhase.IDLE
                        manualMode = false
                        statusText = "Замер отменён (сброс скорости)"
                    } else {
                        phase = AccelPhase.IDLE
                    }
                } else {
                    maxSpeedInRun = max(maxSpeedInRun, frontKmh)
                    distanceM += ((prevSpeedKmh + frontKmh) * 0.5 / 3.6) * dtSec
                    if (currentG > peakG) peakG = currentG
                    if (slipNow) wheelSlip = true
                    if (rpm != null && rpm > maxRpm) maxRpm = rpm
                    if (gasPct != null) { gasSum += gasPct; gasCount++ }

                    if (split30Ms == null && frontKmh >= 30f) split30Ms = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 30f, runStartMs)
                    if (split60Ms == null && frontKmh >= 60f) {
                        val ms60 = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 60f, runStartMs)
                        split60Ms = ms60
                        val at60 = clippedDistance(distanceM, prevSpeedKmh, frontKmh, 60f, dtSec)
                        val run60 = measurement("0_60", ms60, at60, altM)
                        recorded60 = run60
                        distanceRuns.add(run60)
                    }
                    if (split80Ms == null && frontKmh >= 80f) split80Ms = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 80f, runStartMs)

                    if (frontKmh >= 100f) {
                        val ms100 = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 100f, runStartMs)
                        distanceM = clippedDistance(distanceM, prevSpeedKmh, frontKmh, 100f, dtSec)
                        completed = finalizeRun(
                            runType = "0_100",
                            durationMs = ms100,
                            endAltM = altM
                        )
                    } else if (nowMs - runStartMs > 25_000L) {
                        phase = AccelPhase.IDLE
                        manualMode = false
                        statusText = "Таймаут замера (25 с)"
                    }
                }
            }
        }

        // Rolling 80–120 (independent passive detector)
        if (!rollActive) {
            if (passiveEnabled && contiguous && prevSpeedKmh < 80f && frontKmh >= 80f && (gasPct ?: 0) >= 70) {
                rollActive = true
                rollStartMs = crossTime(prevMs, nowMs, prevSpeedKmh, frontKmh, 80f)
                rollStartDistM = (80f + frontKmh) / 7.2 * (nowMs - rollStartMs) / 1000.0
                rollPeakG = currentG.coerceAtLeast(0f)
                rollMaxRpm = rpm ?: 0
                rollGasSum = (gasPct ?: 0).toDouble()
                rollGasCount = if (gasPct != null) 1 else 0
                rollTrace.clear(); rollTrace.add(AccelPoint(0, 80f, currentG)); appendPoint(rollTrace, rollStartMs, nowMs, frontKmh)
            }
        } else {
            appendPoint(rollTrace, rollStartMs, nowMs, frontKmh)
            rollStartDistM += ((prevSpeedKmh + frontKmh) * 0.5 / 3.6) * dtSec
            if (currentG > rollPeakG) rollPeakG = currentG
            if (rpm != null && rpm > rollMaxRpm) rollMaxRpm = rpm
            if (gasPct != null) { rollGasSum += gasPct; rollGasCount++ }
            if (frontKmh >= 120f) {
                val dur = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 120f, rollStartMs)
                rollActive = false
                if (completed == null && dur in 1500..20000) {
                    completed = AccelRun(
                        runType = "80_120",
                        timestampMs = nowMs,
                        manual = false,
                        durationMs = dur,
                        distanceM = clippedDistance(rollStartDistM, prevSpeedKmh, frontKmh, 120f, dtSec).toFloat(),
                        peakG = rollPeakG,
                        outsideTempC = outsideTempC,
                        coolantC = coolantC,
                        fuelL = fuelL,
                        maxRpm = rollMaxRpm.takeIf { it > 0 },
                        avgGasPct = if (rollGasCount > 0) (rollGasSum / rollGasCount).toFloat() else null,
                        acOn = acOn,
                        wheelSlip = slipNow,
                        isValid = true,
                        trace = rollTrace.filter { it.elapsedMs < dur } + AccelPoint(dur, 120f, currentG)
                    )
                    lastRun = completed
                }
            } else if (frontKmh < 77f || nowMs - rollStartMs > 20_000L) {
                rollActive = false
            }
        }

        // Braking 100–0 (passive detector)
        if (!brakeActive) {
            if (passiveEnabled && contiguous && prevSpeedKmh >= 100f && frontKmh < 100f && currentG < -0.45f) {
                brakeActive = true
                brakeStartMs = crossTime(prevMs, nowMs, prevSpeedKmh, frontKmh, 100f)
                brakeDistM = (100f + frontKmh) / 7.2 * (nowMs - brakeStartMs) / 1000.0
                brakePeakG = abs(currentG)
                brakeTrace.clear(); brakeTrace.add(AccelPoint(0, 100f, currentG)); appendPoint(brakeTrace, brakeStartMs, nowMs, frontKmh)
            }
        } else {
            appendPoint(brakeTrace, brakeStartMs, nowMs, frontKmh)
            brakeDistM += ((prevSpeedKmh + frontKmh) * 0.5 / 3.6) * dtSec
            if (abs(currentG) > brakePeakG) brakePeakG = abs(currentG)
            if (frontKmh <= 0.5f) {
                val dur = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 0.5f, brakeStartMs)
                brakeActive = false
                if (completed == null && dur in 1500..12000) {
                    completed = AccelRun(
                        runType = "100_0",
                        timestampMs = nowMs,
                        manual = false,
                        durationMs = dur,
                        distanceM = clippedDistance(brakeDistM, prevSpeedKmh, frontKmh, 0.5f, dtSec).toFloat(),
                        peakG = -brakePeakG,
                        outsideTempC = outsideTempC,
                        coolantC = coolantC,
                        fuelL = fuelL,
                        acOn = acOn,
                        isValid = true,
                        trace = brakeTrace.filter { it.elapsedMs < dur } + AccelPoint(dur, 0.5f, currentG)
                    )
                    lastRun = completed
                }
            } else if (currentG > -0.1f || nowMs - brakeStartMs > 12_000L) {
                brakeActive = false
            }
        }

        prevMs = nowMs
        prevSpeedKmh = frontKmh
        if (altM != null && altM.isFinite()) prevAltM = altM
        return completed
    }

    private fun beginRun(
        nowMs: Long,
        frontKmh: Float,
        altM: Double?,
        outsideTempC: Float?,
        coolantC: Int?,
        fuelL: Int?,
        acOn: Boolean?,
        manual: Boolean
    ) {
        this.manualMode = manual
        phase = AccelPhase.RUNNING
        runStartMs = if (prevMs > 0L && frontKmh > prevSpeedKmh) {
            val frac = ((0.2f - prevSpeedKmh) / (frontKmh - prevSpeedKmh)).coerceIn(0f, 1f)
            prevMs + ((nowMs - prevMs) * frac).toLong()
        } else {
            nowMs
        }
        distanceM = frontKmh / 3.6 * (nowMs - runStartMs) / 2000.0
        peakG = currentG.coerceAtLeast(0f)
        maxSpeedInRun = frontKmh
        maxGapMs = if (prevMs > 0L) nowMs - prevMs else Long.MAX_VALUE
        invalidReason = null
        split30Ms = null; split60Ms = null; split80Ms = null
        recorded60 = null
        maxRpm = 0; gasSum = 0.0; gasCount = 0; wheelSlip = false
        startAltM = altM ?: prevAltM
        this.outsideTempC = outsideTempC
        this.coolantC = coolantC
        this.fuelL = fuelL
        this.acOn = acOn
        trace.clear()
        trace.add(AccelPoint(0, 0.2f, currentG))
        appendPoint(trace, runStartMs, nowMs, frontKmh)
        distanceCapture = DistanceCapture(runStartMs, manual, ArrayList(trace), distanceM, peakG = peakG)
        statusText = "ЗАМЕР ИДЁТ…"
    }

    private fun finalizeRun(runType: String, durationMs: Int, endAltM: Double?): AccelRun {
        val run = measurement(runType, durationMs, distanceM, endAltM)
        val valid = run.isValid
        lastRun = run
        if (runType == "0_100" && valid) {
            val best = personalBest0To100Ms
            if (best == null || durationMs < best) personalBest0To100Ms = durationMs
        }
        phase = AccelPhase.DONE
        manualMode = false
        val sec = String.format(java.util.Locale.US, "%.2f с", durationMs / 1000f)
        statusText = if (valid) "$runType: $sec" else "$runType: $sec (неполные данные)"
        return run
    }

    private fun measurement(runType: String, durationMs: Int, measuredDistance: Double, endAltM: Double?): AccelRun {
        val startAlt = startAltM
        val slope = if (startAlt != null && endAltM != null && measuredDistance > 20.0) (((endAltM - startAlt) / measuredDistance) * 100.0).toFloat() else null
        val valid = invalidReason == null && maxGapMs <= 350L && durationMs in (if (runType == "0_60") 500 else 1500)..25000
        return AccelRun(
            runType = runType,
            timestampMs = runStartMs + durationMs,
            manual = manualMode,
            durationMs = durationMs,
            split30Ms = split30Ms,
            split60Ms = split60Ms,
            split80Ms = split80Ms,
            distanceM = measuredDistance.toFloat(),
            peakG = peakG,
            outsideTempC = outsideTempC,
            coolantC = coolantC,
            fuelL = fuelL,
            maxRpm = maxRpm.takeIf { it > 0 },
            avgGasPct = if (gasCount > 0) (gasSum / gasCount).toFloat() else null,
            acOn = acOn,
            slopePct = slope,
            wheelSlip = wheelSlip,
            isValid = valid,
            trace = trace.filter { it.elapsedMs < durationMs } + AccelPoint(durationMs, if (runType == "0_60") 60f else 100f, currentG)
        )
    }

    private fun interpolateMs(prevT: Long, nowT: Long, prevV: Float, nowV: Float, targetV: Float, startT: Long): Int {
        return (crossTime(prevT, nowT, prevV, nowV, targetV) - startT).toInt().coerceAtLeast(1)
    }

    private fun crossTime(prevT: Long, nowT: Long, prevV: Float, nowV: Float, targetV: Float): Long {
        val dv = nowV - prevV
        return if (abs(dv) > 0.01f && prevT > 0L) prevT + ((nowT - prevT) * ((targetV - prevV) / dv).coerceIn(0f, 1f)).toLong() else nowT
    }

    private fun clippedDistance(total: Double, prev: Float, current: Float, target: Float, dt: Float): Double {
        val fraction = if (abs(current - prev) > 0.01f) ((target - prev) / (current - prev)).coerceIn(0f, 1f) else 1f
        return (total - (prev + current) / 7.2 * dt + (prev + target) / 7.2 * dt * fraction).coerceAtLeast(0.0)
    }

    private fun resetRunState() {
        stopSinceMs = 0L; runStartMs = 0L; distanceM = 0.0; peakG = 0f
        maxSpeedInRun = 0f; maxGapMs = 0L; invalidReason = null
        split30Ms = null; split60Ms = null; split80Ms = null
        recorded60 = null
        maxRpm = 0; gasSum = 0.0; gasCount = 0; wheelSlip = false
        trace.clear()
    }

    private fun appendPoint(points: MutableList<AccelPoint>, startMs: Long, nowMs: Long, speedKmh: Float) {
        val elapsed = (nowMs - startMs).toInt().coerceAtLeast(0)
        if (points.size < 1000 && (points.lastOrNull()?.let { elapsed - it.elapsedMs >= 40 } != false)) {
            points.add(AccelPoint(elapsed, speedKmh, currentG))
        }
    }

    private fun advanceDistance(nowMs: Long, speed: Float, dtMs: Long, slip: Boolean) {
        val capture = distanceCapture ?: return
        if (dtMs !in 1..350L || nowMs - capture.startMs > 45_000L || speed < prevSpeedKmh - 1.5f) {
            distanceCapture = null
            return
        }
        val previous = capture.meters
        capture.meters += (prevSpeedKmh + speed) / 7.2 * dtMs / 1000.0
        capture.peakG = max(capture.peakG, currentG)
        capture.wheelSlip = capture.wheelSlip || slip
        appendPoint(capture.trace, capture.startMs, nowMs, speed)
        fun record(target: Double, type: String) {
            val fraction = ((target - previous) / (capture.meters - previous)).coerceIn(0.0, 1.0)
            val end = prevMs + (dtMs * fraction).toLong()
            val duration = (end - capture.startMs).toInt()
            val endSpeed = prevSpeedKmh + (speed - prevSpeedKmh) * fraction.toFloat()
            distanceRuns.add(AccelRun(runType = type, timestampMs = end, manual = capture.manual,
                durationMs = duration, distanceM = target.toFloat(), peakG = capture.peakG,
                outsideTempC = outsideTempC, coolantC = coolantC, fuelL = fuelL, acOn = acOn,
                wheelSlip = capture.wheelSlip, isValid = duration > 0,
                trace = capture.trace.filter { it.elapsedMs < duration } + AccelPoint(duration, endSpeed, currentG)))
        }
        if (!capture.reached100 && capture.meters >= 100.0) {
            record(100.0, "100m"); capture.reached100 = true
        }
        if (capture.meters >= 402.0) {
            record(402.0, "402m"); distanceCapture = null
        }
    }
}

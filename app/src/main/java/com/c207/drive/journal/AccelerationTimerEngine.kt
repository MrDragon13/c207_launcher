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

    fun isHighFreqRequired(): Boolean = phase == AccelPhase.ARMED || phase == AccelPhase.RUNNING

    fun arm(nowMs: Long, currentFrontSpeedKmh: Float) {
        manualMode = true
        resetRunState()
        if (currentFrontSpeedKmh < 1.0f) {
            stopSinceMs = nowMs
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

        val dtMs = if (prevMs > 0L) nowMs - prevMs else 0L
        val dtSec = (dtMs / 1000f).coerceIn(0f, 2f)
        val rawG = if (dtSec > 0.005f) (((frontKmh - prevSpeedKmh) / 3.6f) / dtSec) / 9.80665f else 0f
        currentG = if (rawG.isFinite()) rawG.coerceIn(-2.5f, 2.5f) else 0f

        val slipNow = (rearKmh - frontKmh) > 2.5f && (gasPct ?: 0) > 20

        var completed: AccelRun? = null

        when (phase) {
            AccelPhase.IDLE, AccelPhase.DONE -> {
                // Auto-capture 0–100 if user accelerates cleanly from stop with strong throttle
                if (prevSpeedKmh < 1.0f && frontKmh >= 1.0f && (gasPct ?: 0) >= 65 && !manualMode) {
                    beginRun(nowMs, frontKmh, altM, outsideTempC, coolantC, fuelL, acOn, manual = false)
                }
            }
            AccelPhase.WAIT_STOP -> {
                if (frontKmh < 1.0f) {
                    if (stopSinceMs == 0L) stopSinceMs = nowMs
                    if (nowMs - stopSinceMs >= 400L) {
                        phase = AccelPhase.ARMED
                        statusText = "ГОТОВО · Старт по движению"
                    }
                } else {
                    stopSinceMs = 0L
                    statusText = "Остановитесь полностью (<1 км/ч)"
                }
            }
            AccelPhase.ARMED -> {
                if (prevSpeedKmh < 1.0f && frontKmh >= 1.0f) {
                    beginRun(nowMs, frontKmh, altM, outsideTempC, coolantC, fuelL, acOn, manual = true)
                }
            }
            AccelPhase.RUNNING -> {
                if (dtMs > maxGapMs) maxGapMs = dtMs
                if (frontKmh < maxSpeedInRun - 1.5f) {
                    // Noticeable decel: abort or finalize 0–60 if reached
                    if (split60Ms != null) {
                        completed = finalizeRun(
                            runType = "0_60",
                            durationMs = split60Ms!!,
                            nowMs = nowMs,
                            endAltM = altM
                        )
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
                    if (split60Ms == null && frontKmh >= 60f) split60Ms = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 60f, runStartMs)
                    if (split80Ms == null && frontKmh >= 80f) split80Ms = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 80f, runStartMs)

                    if (frontKmh >= 100f) {
                        val ms100 = interpolateMs(prevMs, nowMs, prevSpeedKmh, frontKmh, 100f, runStartMs)
                        completed = finalizeRun(
                            runType = "0_100",
                            durationMs = ms100,
                            nowMs = nowMs,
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
            if (prevSpeedKmh < 80f && frontKmh >= 80f && (gasPct ?: 0) >= 70) {
                rollActive = true
                rollStartMs = nowMs
                rollStartDistM = 0.0
                rollPeakG = currentG.coerceAtLeast(0f)
                rollMaxRpm = rpm ?: 0
                rollGasSum = (gasPct ?: 0).toDouble()
                rollGasCount = if (gasPct != null) 1 else 0
            }
        } else {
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
                        distanceM = rollStartDistM.toFloat(),
                        peakG = rollPeakG,
                        outsideTempC = outsideTempC,
                        coolantC = coolantC,
                        fuelL = fuelL,
                        maxRpm = rollMaxRpm.takeIf { it > 0 },
                        avgGasPct = if (rollGasCount > 0) (rollGasSum / rollGasCount).toFloat() else null,
                        acOn = acOn,
                        wheelSlip = slipNow,
                        isValid = true
                    )
                    lastRun = completed
                }
            } else if (frontKmh < 77f || nowMs - rollStartMs > 20_000L) {
                rollActive = false
            }
        }

        // Braking 100–0 (passive detector)
        if (!brakeActive) {
            if (prevSpeedKmh >= 100f && frontKmh < 100f && currentG < -0.45f) {
                brakeActive = true
                brakeStartMs = nowMs
                brakeDistM = 0.0
                brakePeakG = abs(currentG)
            }
        } else {
            brakeDistM += ((prevSpeedKmh + frontKmh) * 0.5 / 3.6) * dtSec
            if (abs(currentG) > brakePeakG) brakePeakG = abs(currentG)
            if (frontKmh <= 2f) {
                val dur = (nowMs - brakeStartMs).toInt()
                brakeActive = false
                if (completed == null && dur in 1500..12000) {
                    completed = AccelRun(
                        runType = "100_0",
                        timestampMs = nowMs,
                        manual = false,
                        durationMs = dur,
                        distanceM = brakeDistM.toFloat(),
                        peakG = -brakePeakG,
                        outsideTempC = outsideTempC,
                        coolantC = coolantC,
                        fuelL = fuelL,
                        acOn = acOn,
                        isValid = true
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
            val frac = ((1.0f - prevSpeedKmh) / (frontKmh - prevSpeedKmh)).coerceIn(0f, 1f)
            prevMs + ((nowMs - prevMs) * frac).toLong()
        } else {
            nowMs
        }
        distanceM = 0.0
        peakG = currentG.coerceAtLeast(0f)
        maxSpeedInRun = frontKmh
        maxGapMs = 0L
        invalidReason = null
        split30Ms = null; split60Ms = null; split80Ms = null
        maxRpm = 0; gasSum = 0.0; gasCount = 0; wheelSlip = false
        startAltM = altM ?: prevAltM
        this.outsideTempC = outsideTempC
        this.coolantC = coolantC
        this.fuelL = fuelL
        this.acOn = acOn
        statusText = "ЗАМЕР ИДЁТ…"
    }

    private fun finalizeRun(runType: String, durationMs: Int, nowMs: Long, endAltM: Double?): AccelRun {
        val slope = if (startAltM != null && endAltM != null && distanceM > 20.0) {
            (((endAltM - startAltM!!) / distanceM) * 100.0).toFloat()
        } else null
        val valid = invalidReason == null && maxGapMs <= 350L && durationMs in 1500..25000
        val run = AccelRun(
            runType = runType,
            timestampMs = nowMs,
            manual = manualMode,
            durationMs = durationMs,
            split30Ms = split30Ms,
            split60Ms = split60Ms,
            split80Ms = split80Ms,
            distanceM = distanceM.toFloat(),
            peakG = peakG,
            outsideTempC = outsideTempC,
            coolantC = coolantC,
            fuelL = fuelL,
            maxRpm = maxRpm.takeIf { it > 0 },
            avgGasPct = if (gasCount > 0) (gasSum / gasCount).toFloat() else null,
            acOn = acOn,
            slopePct = slope,
            wheelSlip = wheelSlip,
            isValid = valid
        )
        lastRun = run
        if (runType == "0_100" && valid) {
            if (personalBest0To100Ms == null || durationMs < personalBest0To100Ms!!) {
                personalBest0To100Ms = durationMs
            }
        }
        phase = AccelPhase.DONE
        manualMode = false
        val sec = String.format(java.util.Locale.US, "%.2f с", durationMs / 1000f)
        statusText = if (valid) "$runType: $sec" else "$runType: $sec (невалидный: пропуск CAN)"
        return run
    }

    private fun interpolateMs(prevT: Long, nowT: Long, prevV: Float, nowV: Float, targetV: Float, startT: Long): Int {
        val dv = nowV - prevV
        val crossT = if (dv > 0.01f && prevT > 0L) {
            prevT + ((nowT - prevT) * ((targetV - prevV) / dv).coerceIn(0f, 1f)).toLong()
        } else nowT
        return (crossT - startT).toInt().coerceAtLeast(1)
    }

    private fun resetRunState() {
        stopSinceMs = 0L; runStartMs = 0L; distanceM = 0.0; peakG = 0f
        maxSpeedInRun = 0f; maxGapMs = 0L; invalidReason = null
        split30Ms = null; split60Ms = null; split80Ms = null
        maxRpm = 0; gasSum = 0.0; gasCount = 0; wheelSlip = false
    }
}

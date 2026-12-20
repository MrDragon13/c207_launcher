package com.c207.drive.journal

import kotlin.math.abs

/**
 * Indirect TPMS, tire wear drift, RWD wheel-slip detector, and GPS speed
 * calibration based strictly on `0x203` individual wheel speeds + `0x003` steering.
 */
class WheelDiagnosticsEngine {
    private var baseline: WheelRatioSample? = null
    private var sumFl = 0.0; private var sumFr = 0.0
    private var sumRl = 0.0; private var sumRr = 0.0
    private var sumFrontRear = 0.0
    private var validSamples = 0
    private var gpsRatioSum = 0.0
    private var gpsRatioCount = 0
    private var lastWheelSpeed: Float? = null
    private var lastSampleMs: Long = 0L

    fun loadBaseline(sample: WheelRatioSample?) {
        baseline = sample
    }

    /** Returns true if rear axle is spinning significantly faster than front axle (RWD). */
    fun detectWheelSlip(fl: Float, fr: Float, rl: Float, rr: Float, gasPct: Int?): Boolean {
        val front = (fl + fr) / 2f
        val rear = (rl + rr) / 2f
        return (rear - front) > 2.5f && (gasPct ?: 0) > 20
    }

    fun onSample(
        nowMs: Long,
        fl: Float,
        fr: Float,
        rl: Float,
        rr: Float,
        steeringAngleDeg: Float?,
        gpsSpeedKmh: Float? = null,
        gpsAccuracyM: Float? = null
    ): WheelRatioSample? {
        val mean = (fl + fr + rl + rr) / 4f
        if (mean < 40f || !mean.isFinite()) {
            lastWheelSpeed = mean; lastSampleMs = nowMs
            return null
        }
        val steer = steeringAngleDeg ?: return null
        val prevV = lastWheelSpeed; val prevT = lastSampleMs
        lastWheelSpeed = mean; lastSampleMs = nowMs
        if (prevV == null || prevT <= 0L) return null
        val dt = (nowMs - prevT) / 1000f
        if (dt !in 0.02f..1.5f) return null
        val accelG = abs(((mean - prevV) / 3.6f) / dt) / 9.80665f
        val front = (fl + fr) / 2f
        val rear = (rl + rr) / 2f
        if (abs(steer) >= 3f || accelG >= 0.08f || abs(rear - front) >= 0.6f) return null

        sumFl += fl / mean; sumFr += fr / mean
        sumRl += rl / mean; sumRr += rr / mean
        sumFrontRear += (front / rear.coerceAtLeast(1f))
        validSamples++

        if (gpsSpeedKmh != null && gpsSpeedKmh > 60f && (gpsAccuracyM == null || gpsAccuracyM < 10f)) {
            val r = gpsSpeedKmh / mean
            if (r in 0.85f..1.15f) {
                gpsRatioSum += r; gpsRatioCount++
            }
        }
        return null
    }

    fun buildSample(nowMs: Long, odometerKm: Float, isCalibration: Boolean): WheelRatioSample? {
        if (validSamples < 20) return null
        val sample = WheelRatioSample(
            timestampMs = nowMs,
            odometerKm = odometerKm,
            isCalibration = isCalibration,
            ratioFl = (sumFl / validSamples).toFloat(),
            ratioFr = (sumFr / validSamples).toFloat(),
            ratioRl = (sumRl / validSamples).toFloat(),
            ratioRr = (sumRr / validSamples).toFloat(),
            frontRearRatio = (sumFrontRear / validSamples).toFloat(),
            gpsSpeedRatio = if (gpsRatioCount >= 10) (gpsRatioSum / gpsRatioCount).toFloat() else null,
            sampleCount = validSamples
        )
        if (isCalibration) baseline = sample
        return sample
    }

    fun resetAccumulators() {
        sumFl = 0.0; sumFr = 0.0; sumRl = 0.0; sumRr = 0.0; sumFrontRear = 0.0
        validSamples = 0; gpsRatioSum = 0.0; gpsRatioCount = 0
    }

    fun status(): TireStatus {
        val base = baseline ?: return TireStatus(
            calibrated = false,
            sampleCount = validSamples,
            gpsSpeedRatio = if (gpsRatioCount >= 10) (gpsRatioSum / gpsRatioCount).toFloat() else null
        )
        if (validSamples < 20) {
            return TireStatus(
                calibrated = true,
                sampleCount = validSamples,
                gpsSpeedRatio = if (gpsRatioCount >= 10) (gpsRatioSum / gpsRatioCount).toFloat() else base.gpsSpeedRatio
            )
        }
        val dFl = (((sumFl / validSamples) / base.ratioFl) - 1.0).toFloat() * 100f
        val dFr = (((sumFr / validSamples) / base.ratioFr) - 1.0).toFloat() * 100f
        val dRl = (((sumRl / validSamples) / base.ratioRl) - 1.0).toFloat() * 100f
        val dRr = (((sumRr / validSamples) / base.ratioRr) - 1.0).toFloat() * 100f
        val alert = if (validSamples >= MIN_ALERT_SAMPLES) {
            listOf("ПЛ" to dFl, "ПП" to dFr, "ЗЛ" to dRl, "ЗП" to dRr)
                .filter { it.second > ALERT_DRIFT_PCT }
                .maxByOrNull { it.second }?.first
        } else null
        return TireStatus(
            calibrated = true,
            sampleCount = validSamples,
            alertWheel = alert,
            driftFlPct = dFl, driftFrPct = dFr, driftRlPct = dRl, driftRrPct = dRr,
            gpsSpeedRatio = if (gpsRatioCount >= 10) (gpsRatioSum / gpsRatioCount).toFloat() else base.gpsSpeedRatio
        )
    }

    companion object {
        const val MIN_ALERT_SAMPLES = 500
        const val ALERT_DRIFT_PCT = 0.6f
    }
}

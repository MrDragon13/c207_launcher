package com.c207.drive.journal

import java.util.Calendar
import kotlin.math.abs
import kotlin.math.tan

/**
 * Aggregates live telemetry into trip records (`start -> move/idle/bins -> finish`).
 * One engine-start segment. SmartJourneyTracker handles longer merged journeys.
 */
class TripAggregator {
    private var active: Boolean = false
    private var startedAtMs: Long = 0L
    private var lastActiveSampleMs: Long = 0L
    private var lastTickMs: Long = 0L
    private var startOdoKm: Float? = null
    private var lastOdoKm: Float? = null
    private var fuelStartL: Int? = null
    private var lastFuelL: Int? = null
    private var fuelUsedL: Double = 0.0
    private var movingSec: Double = 0.0
    private var idleSec: Double = 0.0
    private var coldDriveKm: Double = 0.0
    private var speedSum: Double = 0.0
    private var speedCount: Double = 0.0
    private var maxSpeedKmh: Float = 0f
    private var rpmSum: Double = 0.0
    private var rpmCount: Double = 0.0
    private var maxRpm: Int = 0
    private var highRpmCount: Double = 0.0
    private var maxCoolantC: Int? = null
    private var minBatteryV: Float? = null
    private var tempSum: Double = 0.0
    private var tempCount: Double = 0.0
    private var acCount: Double = 0.0
    private var acTotal: Double = 0.0
    private var gasSum: Double = 0.0
    private var gasCount: Double = 0.0
    private var heavyGasCount: Double = 0.0
    private var coastCount: Double = 0.0
    private var coastTotal: Double = 0.0
    private var hardAccelCount: Int = 0
    private var hardBrakeCount: Int = 0
    private var wheelSlipCount: Int = 0
    private var lastSlipMs: Long = 0L
    private var lastHardAccelMs: Long = 0L
    private var lastHardBrakeMs: Long = 0L
    private var latGMax: Float? = null
    private var prevSpeedKmh: Float? = null
    private var prevSpeedMs: Long = 0L
    private var b0 = 0.0; private var b1 = 0.0; private var b30 = 0.0
    private var b60 = 0.0; private var b90 = 0.0; private var b120 = 0.0
    private var elevGainM: Double = 0.0
    private var elevLossM: Double = 0.0
    private var lastAltM: Double? = null
    private var startLat: Double? = null; private var startLon: Double? = null
    private var endLat: Double? = null; private var endLon: Double? = null
    private var bootDelayed: Boolean = false

    fun isActive(): Boolean = active

    fun onSample(
        nowMs: Long,
        odometerKm: Float?,
        speedKmh: Float?,
        rpm: Int?,
        coolantC: Int?,
        batteryV: Float?,
        fuelLiters: Int?,
        outsideTempC: Float?,
        gasPct: Int?,
        acOn: Boolean?,
        steeringAngleDeg: Float?,
        wheelSlipNow: Boolean = false,
        lat: Double? = null,
        lon: Double? = null,
        altM: Double? = null,
        gpsAccuracyM: Float? = null,
        ignition: String? = null
    ): TripRecord? {
        val phase = EnginePhaseResolver.resolve(ignition, rpm, speedKmh)
        val engineRunning = (rpm ?: 0) > 150 || (speedKmh ?: 0f) > 1f
        if (!active) {
            if (phase != EnginePhase.RUNNING) return null
            val validGps = gpsAccuracyM != null && gpsAccuracyM < 40f
            reset(nowMs, odometerKm, fuelLiters, lat.takeIf { validGps }, lon.takeIf { validGps })
        }

        // ECO Start/Stop at a light and missing-rpm batches freeze the active trip without accrual.
        if (phase == EnginePhase.IDLE_STOP || phase == EnginePhase.UNKNOWN) {
            lastTickMs = 0L
            prevSpeedKmh = null
            prevSpeedMs = 0L
            return null
        }

        // A confirmed engine stop ends the engine-start trip; SmartJourney owns multi-leg merging.
        if (phase != EnginePhase.RUNNING) {
            val finished = snapshot(endedAtMs = lastActiveSampleMs)
            active = false
            return finished
        }

        val dtSec = if (lastTickMs > 0L) ((nowMs - lastTickMs) / 1000.0).takeIf { it in 0.0..5.0 } ?: 0.0 else 0.0
        lastTickMs = nowMs
        if (engineRunning) lastActiveSampleMs = nowMs

        if (odometerKm != null && odometerKm.isFinite() && odometerKm in 0f..2_000_000f) {
            val prev = lastOdoKm
            if (startOdoKm == null) startOdoKm = odometerKm
            if (prev != null && odometerKm > prev && odometerKm - prev <= 10f && (coolantC ?: 90) < 70) {
                coldDriveKm += (odometerKm - prev).toDouble()
            }
            lastOdoKm = odometerKm
        }

        if (fuelLiters != null && fuelLiters in 0..72) {
            val prev = lastFuelL
            if (fuelStartL == null) fuelStartL = fuelLiters
            if (prev != null && fuelLiters < prev) {
                fuelUsedL += (prev - fuelLiters).toDouble()
            } else if (prev != null && fuelLiters > prev) {
                fuelUsedL -= fuelLiters - prev
            }
            lastFuelL = fuelLiters
        }

        if (speedKmh != null && speedKmh.isFinite() && speedKmh >= 0f) {
            speedSum += speedKmh * dtSec
            speedCount += dtSec
            if (speedKmh > maxSpeedKmh) maxSpeedKmh = speedKmh
            if (dtSec > 0.0) {
                when {
                    speedKmh < 1f -> {
                        b0 += dtSec
                        if ((rpm ?: 0) > 150) idleSec += dtSec
                    }
                    speedKmh < 30f -> { b1 += dtSec; movingSec += dtSec }
                    speedKmh < 60f -> { b30 += dtSec; movingSec += dtSec }
                    speedKmh < 90f -> { b60 += dtSec; movingSec += dtSec }
                    speedKmh < 120f -> { b90 += dtSec; movingSec += dtSec }
                    else -> { b120 += dtSec; movingSec += dtSec }
                }
            }
            val ps = prevSpeedKmh
            if (ps != null && prevSpeedMs > 0L) {
                val dvMs = (speedKmh - ps) / 3.6f
                val dt = (nowMs - prevSpeedMs) / 1000f
                if (dt in 0.08f..1.5f) {
                    val g = (dvMs / dt) / 9.80665f
                    if (g > 0.35f && nowMs - lastHardAccelMs > 3000L) {
                        hardAccelCount++; lastHardAccelMs = nowMs
                    } else if (g < -0.40f && nowMs - lastHardBrakeMs > 3000L) {
                        hardBrakeCount++; lastHardBrakeMs = nowMs
                    }
                }
            }
            prevSpeedKmh = speedKmh
            prevSpeedMs = nowMs

            if (steeringAngleDeg != null && speedKmh > 15f && abs(steeringAngleDeg) >= 8f) {
                // C207 wheelbase ≈ 2.76 m, steering ratio ≈ 15:1
                val wheelRad = Math.toRadians((abs(steeringAngleDeg) / 15f).toDouble())
                val tanW = tan(wheelRad)
                if (tanW > 0.005) {
                    val radius = 2.76 / tanW
                    val vMs = speedKmh / 3.6
                    val latG = ((vMs * vMs / radius) / 9.80665).toFloat().coerceAtMost(1.5f)
                    val prevLatGMax = latGMax
                    if (prevLatGMax == null || latG > prevLatGMax) latGMax = latG
                }
            }
        }

        if (rpm != null && rpm > 0) {
            rpmSum += rpm * dtSec
            rpmCount += dtSec
            if (rpm > maxRpm) maxRpm = rpm
            if (rpm > 4000) highRpmCount += dtSec
        }
        if (coolantC != null) {
            val prevMaxCoolantC = maxCoolantC
            if (prevMaxCoolantC == null || coolantC > prevMaxCoolantC) maxCoolantC = coolantC
        }
        if (batteryV != null && batteryV > 5f) {
            val prevMinBatteryV = minBatteryV
            if (prevMinBatteryV == null || batteryV < prevMinBatteryV) minBatteryV = batteryV
        }
        if (outsideTempC != null && outsideTempC.isFinite()) { tempSum += outsideTempC * dtSec; tempCount += dtSec }
        if (acOn != null) { acTotal += dtSec; if (acOn) acCount += dtSec }
        if (gasPct != null && gasPct in 0..100) {
            gasSum += gasPct * dtSec; gasCount += dtSec
            if (gasPct > 50) heavyGasCount += dtSec
            if (speedKmh != null && speedKmh > 20f) {
                coastTotal += dtSec
                if (gasPct == 0) coastCount += dtSec
            }
        }
        if (wheelSlipNow && nowMs - lastSlipMs > 2000L) {
            wheelSlipCount++; lastSlipMs = nowMs
        }
        if (lat != null && lon != null && gpsAccuracyM != null && gpsAccuracyM < 40f) {
            if (startLat == null) { startLat = lat; startLon = lon }
            endLat = lat; endLon = lon
        }
        if (altM != null && altM.isFinite() && gpsAccuracyM != null && gpsAccuracyM < 25f) {
            val pa = lastAltM
            if (pa != null) {
                val da = altM - pa
                if (abs(da) in 1.5..40.0) {
                    if (da > 0) elevGainM += da else elevLossM += -da
                }
            }
            lastAltM = altM
        }
        return null
    }

    fun markBootDelayedStart() {
        if (active) bootDelayed = true
    }

    fun finish(endedAtMs: Long): TripRecord? {
        if (!active) return null
        val rec = snapshot(lastActiveSampleMs.takeIf { it > startedAtMs } ?: endedAtMs)
        active = false
        return rec
    }

    fun snapshot(endedAtMs: Long? = null): TripRecord? {
        if (!active) return null
        val startOdo = startOdoKm
        val endOdo = lastOdoKm
        val dist = if (startOdo != null && endOdo != null) (endOdo - startOdo).coerceAtLeast(0f) else 0f
        val endMs = endedAtMs ?: lastActiveSampleMs.takeIf { it > startedAtMs } ?: startedAtMs
        val durSec = ((endMs - startedAtMs) / 1000L).toInt().coerceAtLeast(0)
        val avgL100 = if (dist >= 10f && fuelUsedL >= 1.0) {
            val v = (fuelUsedL * 100.0 / dist).toFloat()
            if (v in 3f..35f) v else null
        } else null
        val cal = Calendar.getInstance().apply { timeInMillis = startedAtMs }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val isWeekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
        return TripRecord(
            startedAtMs = startedAtMs,
            endedAtMs = endedAtMs,
            startOdoKm = startOdoKm,
            endOdoKm = lastOdoKm,
            distanceKm = dist,
            durationSec = durSec,
            movingSec = movingSec.toInt(),
            idleSec = idleSec.toInt(),
            avgSpeedKmh = if (speedCount > 0) (speedSum / speedCount).toFloat() else null,
            maxSpeedKmh = maxSpeedKmh.takeIf { it > 0f },
            avgRpm = if (rpmCount > 0) (rpmSum / rpmCount).toFloat() else null,
            maxRpm = maxRpm.takeIf { it > 0 },
            maxCoolantC = maxCoolantC,
            minBatteryV = minBatteryV,
            fuelStartL = fuelStartL,
            fuelEndL = lastFuelL,
            fuelUsedL = fuelUsedL.coerceAtLeast(0.0).toFloat(),
            avgL100 = avgL100,
            outsideTempAvgC = if (tempCount > 0) (tempSum / tempCount).toFloat() else null,
            acShare = if (acTotal > 0) (acCount / acTotal).toFloat() else 0f,
            meanGasPct = if (gasCount > 0) (gasSum / gasCount).toFloat() else 0f,
            heavyGasShare = if (gasCount > 0) (heavyGasCount / gasCount).toFloat() else 0f,
            highRpmShare = if (rpmCount > 0) (highRpmCount / rpmCount).toFloat() else 0f,
            coastShare = if (coastTotal > 0) (coastCount / coastTotal).toFloat() else 0f,
            coldDriveKm = coldDriveKm.toFloat(),
            isShortCold = dist in 0.2f..5f && maxCoolantC?.let { it < 80 } == true,
            isWeekend = isWeekend,
            hardAccelCount = hardAccelCount,
            hardBrakeCount = hardBrakeCount,
            wheelSlipCount = wheelSlipCount,
            latGMax = latGMax,
            speedBins = SpeedBins(b0.toInt(), b1.toInt(), b30.toInt(), b60.toInt(), b90.toInt(), b120.toInt()),
            elevGainM = elevGainM.takeIf { it > 0.0 }?.toFloat(),
            elevLossM = elevLossM.takeIf { it > 0.0 }?.toFloat(),
            startLat = startLat, startLon = startLon, endLat = endLat, endLon = endLon,
            acObserved = acTotal >= 60.0 && acTotal >= (movingSec + idleSec) * 0.5,
            gasObserved = gasCount >= 60.0 && gasCount >= (movingSec + idleSec) * 0.5,
            startedAfterBootDelay = bootDelayed
        )
    }

    private fun reset(nowMs: Long, odo: Float?, fuel: Int?, lat: Double?, lon: Double?) {
        active = true
        startedAtMs = nowMs; lastActiveSampleMs = nowMs; lastTickMs = nowMs
        startOdoKm = odo; lastOdoKm = odo
        fuelStartL = fuel; lastFuelL = fuel; fuelUsedL = 0.0
        movingSec = 0.0; idleSec = 0.0; coldDriveKm = 0.0
        speedSum = 0.0; speedCount = 0.0; maxSpeedKmh = 0f
        rpmSum = 0.0; rpmCount = 0.0; maxRpm = 0; highRpmCount = 0.0
        maxCoolantC = null; minBatteryV = null
        tempSum = 0.0; tempCount = 0.0
        acCount = 0.0; acTotal = 0.0; gasSum = 0.0; gasCount = 0.0; heavyGasCount = 0.0
        coastCount = 0.0; coastTotal = 0.0
        hardAccelCount = 0; hardBrakeCount = 0; wheelSlipCount = 0
        lastSlipMs = 0L; lastHardAccelMs = 0L; lastHardBrakeMs = 0L
        latGMax = null; prevSpeedKmh = null; prevSpeedMs = 0L
        b0 = 0.0; b1 = 0.0; b30 = 0.0; b60 = 0.0; b90 = 0.0; b120 = 0.0
        elevGainM = 0.0; elevLossM = 0.0; lastAltM = null
        startLat = lat; startLon = lon; endLat = lat; endLon = lon
        bootDelayed = false
    }

    fun restore(record: TripRecord) {
        reset(record.startedAtMs, record.startOdoKm, record.fuelStartL, record.startLat, record.startLon)
        lastActiveSampleMs = record.endedAtMs ?: record.startedAtMs
        lastTickMs = 0L
        lastOdoKm = record.endOdoKm; lastFuelL = record.fuelEndL; fuelUsedL = record.fuelUsedL.toDouble()
        movingSec = record.movingSec.toDouble(); idleSec = record.idleSec.toDouble(); coldDriveKm = record.coldDriveKm.toDouble()
        val observed = record.speedBins.totalSec.toDouble()
        record.avgSpeedKmh?.let { speedCount = observed; speedSum = it * observed }
        record.avgRpm?.let { rpmCount = observed; rpmSum = it * observed; highRpmCount = record.highRpmShare * observed }
        maxSpeedKmh = record.maxSpeedKmh ?: 0f; maxRpm = record.maxRpm ?: 0
        maxCoolantC = record.maxCoolantC; minBatteryV = record.minBatteryV
        record.outsideTempAvgC?.let { tempCount = observed; tempSum = it * observed }
        acTotal = if (record.acObserved) observed else 0.0; acCount = record.acShare * acTotal
        gasCount = if (record.gasObserved) observed else 0.0; gasSum = record.meanGasPct * gasCount; heavyGasCount = record.heavyGasShare * gasCount
        coastTotal = movingSec; coastCount = record.coastShare * movingSec
        hardAccelCount = record.hardAccelCount; hardBrakeCount = record.hardBrakeCount; wheelSlipCount = record.wheelSlipCount
        latGMax = record.latGMax
        b0 = record.speedBins.b0.toDouble(); b1 = record.speedBins.b1To30.toDouble(); b30 = record.speedBins.b30To60.toDouble()
        b60 = record.speedBins.b60To90.toDouble(); b90 = record.speedBins.b90To120.toDouble(); b120 = record.speedBins.b120Plus.toDouble()
        elevGainM = record.elevGainM?.toDouble() ?: 0.0; elevLossM = record.elevLossM?.toDouble() ?: 0.0
        endLat = record.endLat; endLon = record.endLon
        bootDelayed = record.startedAfterBootDelay
    }
}

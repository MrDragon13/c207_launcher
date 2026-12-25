package com.c207.drive.journal

/**
 * Tracks a **Smart Journey** (multi-leg road trip across engine-off stops such as
 * refueling or eating, automatically merged up to [MAX_STOP_MERGE_MS] = 4 hours).
 *
 * State is compactly serialized to `kv_state` so the road trip survives ACC sleep
 * and head-unit reboots.
 */
class SmartJourneyTracker {
    companion object {
        const val MAX_STOP_MERGE_MS = 4L * 3_600_000L
        const val MIN_STOP_COUNT_MS = 60_000L
    }

    private var active = false
    private var startedAtMs: Long = 0L
    private var lastActiveAtMs: Long = 0L
    private var distanceKm: Double = 0.0
    private var drivingSec: Double = 0.0
    private var stopSec: Double = 0.0
    private var stopCount: Int = 0
    private var segmentCount: Int = 0
    private var fuelUsedL: Double = 0.0
    private var maxSpeedKmh: Float? = null
    private var lastOdoKm: Float? = null
    private var lastFuelL: Int? = null
    private var lastTickMs: Long = 0L
    private var engineWasOff = true
    private var completed: SmartJourneySummary? = null

    fun onSample(
        nowMs: Long,
        odometerKm: Float?,
        speedKmh: Float?,
        rpm: Int?,
        fuelLiters: Int?,
        idleStop: Boolean = false
    ) {
        if (rpm == null && (speedKmh ?: 0f) <= 1f) return
        val runningNow = (rpm ?: 0) > 150 || (speedKmh ?: 0f) > 1f
        if (!active) {
            if (!runningNow) {
                lastOdoKm = odometerKm ?: lastOdoKm
                lastFuelL = fuelLiters ?: lastFuelL
                return
            }
            startNew(nowMs, odometerKm, fuelLiters)
        } else if (runningNow && (engineWasOff || nowMs - lastActiveAtMs > MAX_STOP_MERGE_MS)) {
            val pauseMs = if (lastActiveAtMs > 0L) (nowMs - lastActiveAtMs).coerceAtLeast(0L) else 0L
            if (pauseMs > MAX_STOP_MERGE_MS) {
                completed = snapshot()
                startNew(nowMs, odometerKm, fuelLiters)
            } else {
                fuelUsedL = fuelUsedL.coerceAtLeast(0.0)
                if (pauseMs >= MIN_STOP_COUNT_MS) {
                    stopCount++
                    stopSec += pauseMs / 1000.0
                }
                segmentCount++
                lastTickMs = nowMs
                lastFuelL = fuelLiters ?: lastFuelL
                lastOdoKm = odometerKm ?: lastOdoKm
            }
        }

        // ECO Start/Stop keeps the journey alive: refresh last marks and clear engineWasOff
        // without accruing driving time, distance, fuel, stops or segments.
        if (idleStop && !runningNow) {
            lastActiveAtMs = nowMs
            lastTickMs = nowMs
            lastOdoKm = odometerKm ?: lastOdoKm
            lastFuelL = fuelLiters ?: lastFuelL
            engineWasOff = false
            return
        }

        if (runningNow) {
            val dtSec = if (lastTickMs > 0L) ((nowMs - lastTickMs) / 1000.0).takeIf { it in 0.0..5.0 } ?: 0.0 else 0.0
            drivingSec += dtSec
            lastActiveAtMs = nowMs
            lastTickMs = nowMs

            val prevOdo = lastOdoKm
            if (odometerKm != null && prevOdo != null) {
                val d = odometerKm - prevOdo
                if (d in 0f..5f) distanceKm += d
            } else if (prevOdo == null && speedKmh != null && speedKmh > 1f) {
                distanceKm += (speedKmh / 3600.0) * dtSec
            }
            if (speedKmh != null) {
                val prevMaxSpeed = maxSpeedKmh
                if (prevMaxSpeed == null || speedKmh > prevMaxSpeed) {
                    maxSpeedKmh = speedKmh
                }
            }
            val prevFuel = lastFuelL
            if (fuelLiters != null && prevFuel != null) {
                val df = prevFuel - fuelLiters
                // Ignore refuel jumps (negative df)
                if (df in 1..4) fuelUsedL += df
                if (df in -4..-1) fuelUsedL += df
            }
            if (odometerKm != null) lastOdoKm = odometerKm
            if (fuelLiters != null) lastFuelL = fuelLiters
        }
        engineWasOff = !runningNow && !idleStop
    }

    private fun startNew(nowMs: Long, odo: Float?, fuel: Int?) {
        active = true
        startedAtMs = nowMs
        lastActiveAtMs = nowMs
        lastTickMs = nowMs
        distanceKm = 0.0
        drivingSec = 0.0
        stopSec = 0.0
        stopCount = 0
        segmentCount = 1
        fuelUsedL = 0.0
        maxSpeedKmh = null
        lastOdoKm = odo
        lastFuelL = fuel
        engineWasOff = false
    }

    fun reset() {
        active = false
        startedAtMs = 0L
        lastActiveAtMs = 0L
        lastTickMs = 0L
        distanceKm = 0.0
        drivingSec = 0.0
        stopSec = 0.0
        stopCount = 0
        segmentCount = 0
        fuelUsedL = 0.0
        maxSpeedKmh = null
        engineWasOff = true
    }

    fun onEngineOff() {
        engineWasOff = true
        lastTickMs = 0L
    }

    fun expire(nowMs: Long) {
        if (active && engineWasOff && nowMs - lastActiveAtMs > MAX_STOP_MERGE_MS) finish()
    }

    fun finish() {
        if (active) completed = snapshot()
        reset()
    }

    fun takeCompleted(): SmartJourneySummary? = completed.also { completed = null }

    fun snapshot(): SmartJourneySummary {
        if (!active) return SmartJourneySummary()
        val avgL100 = if (distanceKm >= 10.0 && fuelUsedL >= 1.0) {
            ((fuelUsedL / distanceKm) * 100.0).toFloat().takeIf { it in 3f..35f }
        } else null
        return SmartJourneySummary(
            active = true,
            startedAtMs = startedAtMs,
            lastActiveAtMs = lastActiveAtMs,
            distanceKm = distanceKm.toFloat(),
            drivingSec = drivingSec.toInt(),
            stopSec = stopSec.toInt(),
            stopCount = stopCount,
            segmentCount = segmentCount,
            fuelUsedL = fuelUsedL.coerceAtLeast(0.0).toFloat(),
            maxSpeedKmh = maxSpeedKmh,
            avgL100 = avgL100,
            lastStopOdoKm = lastOdoKm
        )
    }

    fun serialize(): String =
        listOf(
            if (active) "1" else "0",
            startedAtMs,
            lastActiveAtMs,
            distanceKm,
            drivingSec,
            stopSec,
            stopCount,
            segmentCount,
            fuelUsedL,
            maxSpeedKmh ?: "",
            lastOdoKm ?: "",
            lastFuelL ?: "",
            if (engineWasOff) "1" else "0"
        ).joinToString("|")

    fun restore(raw: String?) {
        if (raw.isNullOrBlank()) return
        val p = raw.split("|")
        if (p.size < 12) return
        active = p[0] == "1"
        startedAtMs = p[1].toLongOrNull() ?: 0L
        lastActiveAtMs = p[2].toLongOrNull() ?: 0L
        distanceKm = p[3].toDoubleOrNull() ?: 0.0
        drivingSec = p[4].toDoubleOrNull() ?: 0.0
        stopSec = p[5].toDoubleOrNull() ?: 0.0
        stopCount = p[6].toIntOrNull() ?: 0
        segmentCount = p[7].toIntOrNull() ?: 0
        fuelUsedL = p[8].toDoubleOrNull() ?: 0.0
        maxSpeedKmh = p[9].toFloatOrNull()
        lastOdoKm = p[10].toFloatOrNull()
        lastFuelL = p[11].toIntOrNull()
        engineWasOff = p.getOrNull(12) != "0"
        lastTickMs = 0L
    }
}

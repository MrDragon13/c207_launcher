package com.c207.drive.journal

/** Detects refuel events (`delta >= +3 L`) and computes tank-to-tank consumption. */
class RefuelDetector {
    private var lastFuelL: Int? = null
    private var lastRefuelOdoKm: Float? = null
    private var lastRefuelLevelL: Int? = null
    private var candidateLevel: Int? = null
    private var candidateSinceMs = 0L
    private var candidateCount = 0

    fun seed(lastRefuel: RefuelRecord?) {
        lastFuelL = null
        candidateLevel = null
        candidateCount = 0
        lastRefuelLevelL = null
        lastRefuelOdoKm = null
        if (lastRefuel != null) {
            lastRefuelLevelL = lastRefuel.litersAfter
            lastRefuelOdoKm = lastRefuel.odometerKm
        }
    }

    fun checkpoint(): String = lastFuelL?.toString().orEmpty()

    fun restoreLevel(raw: String?) {
        lastFuelL = raw?.toIntOrNull()?.takeIf { it in 0..72 }
    }

    fun onSample(nowMs: Long, odometerKm: Float?, fuelLiters: Int?, stationary: Boolean = true): RefuelRecord? {
        val fuel = fuelLiters?.takeIf { it in 0..72 } ?: return null
        val prev = lastFuelL
        if (prev == null) {
            lastFuelL = fuel
            return null
        }
        val delta = fuel - prev
        if (delta < REFUEL_THRESHOLD_L || !stationary) {
            candidateLevel = null
            candidateCount = 0
            if (!stationary || delta <= 0) lastFuelL = fuel
            return null
        }
        val odo = odometerKm ?: return null
        if (candidateLevel != fuel) {
            candidateLevel = fuel
            candidateSinceMs = nowMs
            candidateCount = 1
            return null
        }
        candidateCount++
        if (candidateCount < 3 || nowMs - candidateSinceMs < 4_000L) return null
        val prevOdo = lastRefuelOdoKm
        val dist = if (prevOdo != null && odo > prevOdo) odo - prevOdo else null
        val consumed = lastRefuelLevelL?.minus(prev)
        val tankL100 = if (dist != null && dist >= 25f && consumed != null && consumed > 0) {
            val raw = consumed * 100f / dist
            if (raw in 3f..35f) raw else null
        } else null
        lastRefuelOdoKm = odo
        lastRefuelLevelL = fuel
        lastFuelL = fuel
        candidateLevel = null
        candidateCount = 0
        return RefuelRecord(
            timestampMs = nowMs,
            odometerKm = odo,
            litersBefore = prev,
            litersAfter = fuel,
            litersAdded = delta,
            distanceSincePrevKm = dist,
            tankL100 = tankL100
        )
    }

    companion object {
        const val REFUEL_THRESHOLD_L = 3
    }
}

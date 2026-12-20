package com.c207.drive.journal

/** Detects refuel events (`delta >= +3 L`) and computes tank-to-tank consumption. */
class RefuelDetector {
    private var lastFuelL: Int? = null
    private var lastRefuelOdoKm: Float? = null

    fun seed(lastRefuel: RefuelRecord?) {
        if (lastRefuel != null) {
            lastFuelL = lastRefuel.litersAfter
            lastRefuelOdoKm = lastRefuel.odometerKm
        }
    }

    fun onSample(nowMs: Long, odometerKm: Float?, fuelLiters: Int?): RefuelRecord? {
        val fuel = fuelLiters?.takeIf { it in 0..72 } ?: return null
        val prev = lastFuelL
        if (prev == null) {
            lastFuelL = fuel
            if (lastRefuelOdoKm == null && odometerKm != null) lastRefuelOdoKm = odometerKm
            return null
        }
        val delta = fuel - prev
        lastFuelL = fuel
        if (delta < REFUEL_THRESHOLD_L) return null
        val odo = odometerKm ?: return null
        val prevOdo = lastRefuelOdoKm
        val dist = if (prevOdo != null && odo > prevOdo) odo - prevOdo else null
        val tankL100 = if (dist != null && dist >= 25f && delta >= 3) {
            val raw = delta * 100f / dist
            if (raw in 3f..35f) raw else null
        } else null
        lastRefuelOdoKm = odo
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

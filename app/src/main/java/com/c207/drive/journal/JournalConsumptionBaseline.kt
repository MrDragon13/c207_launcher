package com.c207.drive.journal

/**
 * Learned fuel-consumption baseline from completed journal trips.
 *
 * Recent trips (started within 30 days) weigh double older (31–90 day) ones so
 * the estimate follows the current season and route mix. Trips older than 90
 * days, still open, shorter than 10 km, or with implausible averages are ignored.
 * Returns `null` until at least 200 weighted km are available.
 */
internal object JournalConsumptionBaseline {
    private const val DAY_MS = 86_400_000L
    private const val RECENT_WINDOW_MS = 30L * DAY_MS
    private const val HISTORY_WINDOW_MS = 90L * DAY_MS
    private const val MIN_TRIP_KM = 10f
    private const val MIN_VALID_L100 = 3f
    private const val MAX_VALID_L100 = 35f
    private const val MIN_WEIGHTED_KM = 200.0

    fun estimate(trips: List<TripRecord>, nowMs: Long): Float? {
        var weightedL100 = 0.0
        var weightedKm = 0.0
        for (trip in trips) {
            val distanceKm = trip.distanceKm
            val avgL100 = trip.avgL100
            if (trip.endedAtMs == null ||
                !distanceKm.isFinite() || distanceKm < MIN_TRIP_KM ||
                avgL100 == null || avgL100 !in MIN_VALID_L100..MAX_VALID_L100
            ) continue
            val age = nowMs - trip.startedAtMs
            if (age < 0L || age > HISTORY_WINDOW_MS) continue
            val weight = if (age <= RECENT_WINDOW_MS) 2.0 else 1.0
            weightedL100 += avgL100 * distanceKm * weight
            weightedKm += distanceKm * weight
        }
        if (weightedKm < MIN_WEIGHTED_KM) return null
        return (weightedL100 / weightedKm).toFloat().coerceIn(MIN_VALID_L100, MAX_VALID_L100)
    }
}

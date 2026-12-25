package com.c207.drive.journal

/**
 * Mercedes ASSYST PLUS–inspired weighted oil service factor.
 * Short cold trips, heavy idling, and high RPM accelerate oil wear relative to odometer km.
 */
object AssystOilEstimator {
    fun wearFactor(trips: List<TripRecord>): Float {
        if (trips.isEmpty()) return 1.0f
        val shortColdShare = trips.count { it.isShortCold }.toFloat() / trips.size
        val idleShare = trips.map { it.idleShare }.average().toFloat()
        val highRpmShare = trips.map { it.highRpmShare }.average().toFloat()
        return (1.0f + 0.15f * shortColdShare + 0.10f * idleShare + 0.08f * highRpmShare)
            .coerceIn(1.0f, 1.40f)
    }

    fun remainingEffectiveKm(item: ServiceItem, currentOdoKm: Float?, factor: Float): Float? {
        val interval = item.intervalKm ?: return null
        val lastOdo = item.lastOdoKm ?: return null
        val odo = currentOdoKm ?: return null
        val driven = (odo - lastOdo).coerceAtLeast(0f)
        val effectiveDriven = if (item.useAssyst) driven * factor else driven
        return interval - effectiveDriven
    }

    fun extraWearKm(trips: List<TripRecord>): Float = trips.sumOf { (it.distanceKm * (wearFactor(listOf(it)) - 1f)).toDouble() }.toFloat()

    fun remainingWithRecordedWear(item: ServiceItem, currentOdoKm: Float?, extraWearKm: Float): Float? {
        val basic = remainingEffectiveKm(item, currentOdoKm, 1f) ?: return null
        return basic - if (item.useAssyst) extraWearKm.coerceAtLeast(0f) else 0f
    }
}

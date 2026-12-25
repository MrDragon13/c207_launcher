package com.c207.drive.journal

/**
 * Pure cost/mileage accounting for the board journal.
 *
 * Purchase (car + delivery) is reported separately and never amortised into
 * per-kilometre operating cost. Operating cost is spread only over the odometer
 * span actually covered by records in the requested period; when fewer than two
 * valid odometer anchors exist, mileage is unknown and the UI must show the
 * recorded costs without a ₽/km figure.
 */
object JournalCostAccounting {
    data class EntryRow(
        val timestampMs: Long,
        val odometerKm: Float?,
        val category: String,
        val cost: Float?
    )

    data class RefuelRow(
        val timestampMs: Long,
        val odometerKm: Float?,
        val totalCost: Float?
    )

    data class TripRow(
        val startedAtMs: Long,
        val endedAtMs: Long?,
        val startOdoKm: Float?,
        val endOdoKm: Float?
    )

    data class Summary(
        val fuelCost: Float,
        val serviceCost: Float,
        val otherCost: Float,
        val purchaseCost: Float,
        val mileageKm: Float?
    ) {
        val operatingCost: Float get() = fuelCost + serviceCost + otherCost
    }

    fun summarize(
        sinceMs: Long,
        entries: List<EntryRow>,
        refuels: List<RefuelRow>,
        trips: List<TripRow>
    ): Summary {
        var service = 0.0
        var other = 0.0
        var purchase = 0.0
        var fuel = 0.0
        val anchors = ArrayList<Pair<Long, Float>>()

        fun addAnchor(timestampMs: Long, odometerKm: Float?) {
            if (timestampMs >= sinceMs && odometerKm != null && odometerKm.isFinite() && odometerKm > 0f) {
                anchors += timestampMs to odometerKm
            }
        }

        entries.forEach { entry ->
            if (entry.timestampMs < sinceMs) return@forEach
            val amount = entry.cost?.takeIf { it.isFinite() }?.toDouble() ?: 0.0
            when (entry.category) {
                "purchase" -> purchase += amount
                "service" -> service += amount
                else -> other += amount
            }
            addAnchor(entry.timestampMs, entry.odometerKm)
        }

        refuels.forEach { refuel ->
            if (refuel.timestampMs < sinceMs) return@forEach
            fuel += refuel.totalCost?.takeIf { it.isFinite() }?.toDouble() ?: 0.0
            addAnchor(refuel.timestampMs, refuel.odometerKm)
        }

        trips.forEach { trip ->
            if (trip.startedAtMs >= sinceMs) addAnchor(trip.startedAtMs, trip.startOdoKm)
            trip.endedAtMs?.let { endedAtMs ->
                if (endedAtMs >= sinceMs) addAnchor(endedAtMs, trip.endOdoKm)
            }
        }

        val sorted = anchors.sortedBy { it.first }
        val mileageKm = if (sorted.size >= 2) {
            val first = sorted.first()
            val last = sorted.last()
            val span = last.second - first.second
            if (last.first > first.first && span > 0f) span else null
        } else null

        return Summary(
            fuelCost = fuel.toFloat(),
            serviceCost = service.toFloat(),
            otherCost = other.toFloat(),
            purchaseCost = purchase.toFloat(),
            mileageKm = mileageKm
        )
    }
}

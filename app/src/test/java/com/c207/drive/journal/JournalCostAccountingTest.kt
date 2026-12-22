package com.c207.drive.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class JournalCostAccountingTest {
    private fun entry(t: Long, odo: Float?, category: String, cost: Float?) =
        JournalCostAccounting.EntryRow(t, odo, category, cost)

    private fun refuel(t: Long, odo: Float?, cost: Float?) =
        JournalCostAccounting.RefuelRow(t, odo, cost)

    private fun trip(start: Long, end: Long?, startOdo: Float?, endOdo: Float?) =
        JournalCostAccounting.TripRow(start, end, startOdo, endOdo)

    @Test
    fun `separates purchase from operating cost and uses odometer span`() {
        val summary = JournalCostAccounting.summarize(
            sinceMs = 0L,
            entries = listOf(
                entry(100L, 70_510f, "purchase", 1_500_000f),
                entry(200L, 80_000f, "service", 5_000f),
                entry(300L, 84_000f, "cost", 2_000f)
            ),
            refuels = listOf(refuel(250L, 82_000f, 3_000f)),
            trips = listOf(trip(350L, 400L, 85_000f, 90_000f))
        )
        assertEquals(1_500_000f, summary.purchaseCost, 0.01f)
        assertEquals(5_000f, summary.serviceCost, 0.01f)
        assertEquals(2_000f, summary.otherCost, 0.01f)
        assertEquals(3_000f, summary.fuelCost, 0.01f)
        assertEquals(19_490f, summary.mileageKm!!, 0.01f) // 90 000 - 70 510
        val stats = JournalPeriodStats(
            distanceKm = 2f,
            fuelCost = summary.fuelCost,
            serviceCost = summary.serviceCost,
            otherCost = summary.otherCost,
            purchaseCost = summary.purchaseCost,
            mileageKm = summary.mileageKm
        )
        assertEquals(10_000f, stats.operatingCost, 0.01f)
        assertEquals(1_510_000f, stats.totalCost, 0.01f)
        assertEquals(10_000f / 19_490f, stats.costPerKm!!, 0.0001f)
    }

    @Test
    fun `missing odometer coverage still reports recorded costs without per km`() {
        val summary = JournalCostAccounting.summarize(
            sinceMs = 0L,
            entries = listOf(
                entry(100L, 100_000f, "service", 4_000f),
                entry(200L, null, "cost", 1_000f)
            ),
            refuels = listOf(refuel(150L, null, 2_500f)),
            trips = listOf(trip(300L, 400L, 100_000f, 100_000f))
        )
        // Fuel 2 500 ₽ is operating cost too: 4 000 service + 1 000 other + 2 500 fuel.
        assertEquals(7_500f, summary.operatingCost, 0.01f)
        assertNull(summary.mileageKm)
        val stats = JournalPeriodStats(
            fuelCost = summary.fuelCost,
            serviceCost = summary.serviceCost,
            otherCost = summary.otherCost,
            purchaseCost = summary.purchaseCost,
            mileageKm = summary.mileageKm
        )
        assertNull(stats.costPerKm)
        assertFalse(stats.hasMileageCoverage)
    }

    @Test
    fun `period filter excludes earlier costs and uses only current period anchors`() {
        val summary = JournalCostAccounting.summarize(
            sinceMs = 1_000L,
            entries = listOf(
                entry(500L, 50_000f, "service", 9_000f),
                entry(1_100L, 60_000f, "service", 1_000f),
                entry(2_000L, 60_500f, "cost", 500f)
            ),
            refuels = emptyList(),
            trips = listOf(trip(1_500L, 2_500L, 60_200f, 61_000f))
        )
        assertEquals(1_000f, summary.serviceCost, 0.01f)
        assertEquals(500f, summary.otherCost, 0.01f)
        assertEquals(0f, summary.fuelCost, 0.01f)
        assertEquals(1_000f, summary.mileageKm!!, 0.01f) // 61 000 - 60 000
        val singleAnchor = JournalCostAccounting.summarize(
            sinceMs = 1_000L,
            entries = listOf(entry(1_100L, 60_000f, "service", 1_000f)),
            refuels = emptyList(),
            trips = emptyList()
        )
        assertNull(singleAnchor.mileageKm)
    }
}

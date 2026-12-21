package com.c207.drive.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnerHistorySeedTest {
    @Test
    fun `embedded owner history matches spreadsheet totals exactly`() {
        assertEquals(65, OwnerHistorySeed.entries.size)
        val purchaseTotal = OwnerHistorySeed.entries
            .filter { it.category == "purchase" }
            .sumOf { (it.cost ?: 0f).toDouble() }
        val operatingTotal = OwnerHistorySeed.entries
            .filter { it.category != "purchase" }
            .sumOf { (it.cost ?: 0f).toDouble() }
        val grandTotal = purchaseTotal + operatingTotal

        assertEquals(1_500_000.0, purchaseTotal, 0.5)
        assertEquals(403_510.0, operatingTotal, 0.5)
        assertEquals(1_903_510.0, grandTotal, 0.5)
        val oilUpdate = OwnerHistorySeed.serviceUpdates.first { it.matchNameContains.contains("масло") }
        assertEquals(113_319f, oilUpdate.odometerKm, 0.5f)
        assertTrue(OwnerHistorySeed.toJournalEntries().all { it.timestampMs > 1_500_000_000_000L })
    }
}

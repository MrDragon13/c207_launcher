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
        val oilUpdate = OwnerHistorySeed.serviceUpdates.first { it.serviceItemName.contains("масло") }
        assertEquals(113_319f, oilUpdate.odometerKm, 0.5f)
        assertEquals("2025-08-21", oilUpdate.dateIso)
        val oilEntries = OwnerHistorySeed.entries.filter { it.odometerKm in setOf(103_843f, 106_894f, 113_319f) }
        assertEquals(3, oilEntries.size)
        assertEquals(listOf("2023-11-29", "2024-06-21", "2025-08-21"), oilEntries.map { it.dateIso })
        assertTrue(oilEntries.none { it.details?.contains("Дата не указана") == true })
        assertTrue(OwnerHistorySeed.toJournalEntries().all { it.timestampMs > 1_500_000_000_000L })
    }

    @Test
    fun `service update targets are exact default service item names`() {
        assertEquals("Моторное масло и фильтр", OwnerHistorySeed.serviceUpdates.first { it.serviceItemName.contains("масло") }.serviceItemName)
        val defaultNames = setOf("Моторное масло и фильтр", "Воздушный и салонный фильтры", "Тормозная жидкость",
            "Свечи зажигания (M276)", "Сезонный шиномонтаж", "Страховка (ОСАГО / КАСКО)")
        assertTrue(OwnerHistorySeed.serviceUpdates.all { it.serviceItemName in defaultNames })
    }
}

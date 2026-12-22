package com.c207.drive.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Devices already seeded by builds before `aa13358` hold synthetic oil dates
 * (`2023-05-06/07/08`) plus the "Дата не указана" note, and the oil service item
 * has `lastDateMs = null`. The repair must rewrite only those exact seed leftovers
 * and never touch rows the owner edited or that were seeded with the real dates.
 */
class OwnerHistorySeedRepairTest {
    private fun legacyOilEntry(
        id: Long,
        odometerKm: Float,
        syntheticDateIso: String,
        timestampMs: Long = OwnerHistorySeed.parseDateMs(syntheticDateIso),
        category: String = "service",
        code: String? = "HISTORY_IMPORT",
        title: String = "Замена масла ДВС",
        details: String? = "Дата не указана — добавлено по пробегу",
        cost: Float? = null
    ) = JournalEntry(
        id = id,
        timestampMs = timestampMs,
        odometerKm = odometerKm,
        category = category,
        code = code,
        title = title,
        details = details,
        cost = cost
    )

    @Test
    fun `untouched legacy oil entries are mapped to the real dates`() {
        val legacy = listOf(
            legacyOilEntry(61, 103843f, "2023-05-06") to "2023-11-29",
            legacyOilEntry(62, 106894f, "2023-05-07") to "2024-06-21",
            legacyOilEntry(63, 113319f, "2023-05-08") to "2025-08-21"
        )
        assertEquals(3, OwnerHistorySeed.oilDateRepairs.size)
        legacy.forEach { (entry, expectedDateIso) ->
            val fix = OwnerHistorySeed.legacyOilRepairFor(entry)
            assertNotNull("Legacy oil entry ${entry.odometerKm} km must match", fix)
            assertEquals(entry.odometerKm, fix!!.odometerKm)
            assertEquals(OwnerHistorySeed.parseDateMs(expectedDateIso), fix.actualTimestampMs)
            // After repair (real date, note cleared) the same row no longer matches.
            val repaired = entry.copy(timestampMs = fix.actualTimestampMs, details = null)
            assertNull(OwnerHistorySeed.legacyOilRepairFor(repaired))
        }
    }

    @Test
    fun `user-edited or already-real oil entries are never rewritten`() {
        val base = legacyOilEntry(61, 103843f, "2023-05-06")
        // Owner already corrected the date or added a cost/note/title.
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(timestampMs = OwnerHistorySeed.parseDateMs("2023-12-01"))))
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(details = "Замена по регламенту")))
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(cost = 5000f)))
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(title = "Масло ДВС")))
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(category = "cost")))
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(code = null)))
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(odometerKm = 103844f)))
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(odometerKm = null)))
        // Same synthetic date but mismatched odometer/day pairing.
        assertNull(OwnerHistorySeed.legacyOilRepairFor(base.copy(timestampMs = OwnerHistorySeed.parseDateMs("2023-05-07"))))
        // The freshly seeded entries (real dates, no note) never match the repair.
        OwnerHistorySeed.toJournalEntries().forEach { assertNull(OwnerHistorySeed.legacyOilRepairFor(it)) }
    }

    @Test
    fun `only untouched legacy oil service item gets the real last date`() {
        val legacyItem = ServiceItem(
            id = 1L,
            name = "Моторное масло и фильтр",
            category = "oil",
            lastDateMs = null,
            lastOdoKm = 113319f
        )
        val actualDateMs = OwnerHistorySeed.parseDateMs("2025-08-21")
        assertEquals(actualDateMs, OwnerHistorySeed.legacyOilServiceItemDateMs(legacyItem))
        // Already repaired / user logged a newer oil service or edited odometer/date.
        assertNull(OwnerHistorySeed.legacyOilServiceItemDateMs(legacyItem.copy(lastDateMs = actualDateMs)))
        assertNull(OwnerHistorySeed.legacyOilServiceItemDateMs(legacyItem.copy(lastDateMs = OwnerHistorySeed.parseDateMs("2026-01-10"))))
        assertNull(OwnerHistorySeed.legacyOilServiceItemDateMs(legacyItem.copy(lastOdoKm = 120000f)))
        assertNull(OwnerHistorySeed.legacyOilServiceItemDateMs(legacyItem.copy(lastOdoKm = null)))
        assertNull(OwnerHistorySeed.legacyOilServiceItemDateMs(legacyItem.copy(name = "Воздушный и салонный фильтры")))
        assertNull(OwnerHistorySeed.legacyOilServiceItemDateMs(legacyItem.copy(name = "Моторное масло премиум-дубль")))
    }
}

package com.c207.drive.journal

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardJournalDbRobolectricTest {
    @Test fun `fresh database round-trips a trip`() {
        val context = RuntimeEnvironment.getApplication()
        val db = BoardJournalDb(context)
        val id = db.upsertTrip(TripRecord(startedAtMs = 1_000L, endedAtMs = 2_000L, distanceKm = 12f))
        assertTrue(id > 0L)
        assertEquals(12f, db.queryTrip(id)!!.distanceKm, 0.001f)
        db.close()
        context.deleteDatabase("c207_journal.db")
    }
}

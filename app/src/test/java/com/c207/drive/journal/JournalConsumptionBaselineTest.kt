package com.c207.drive.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JournalConsumptionBaselineTest {
    private fun trip(startedDaysAgo: Float, km: Float, l100: Float) = TripRecord(
        startedAtMs = now - (startedDaysAgo * 86_400_000L).toLong(),
        endedAtMs = now - (startedDaysAgo * 86_400_000L).toLong() + 3_600_000L,
        distanceKm = km,
        avgL100 = l100
    )

    private val now = 100L * 86_400_000L

    @Test
    fun `recent trips weigh double against 31-90 day trips and older ones are ignored`() {
        // 20 days ago 100 km @ 10.0; 60 days ago 100 km @ 12.0; 120 days ago 500 km @ 20.0
        // → (10*100*2 + 12*100*1) / (100*2 + 100*1) = 10.6667
        val trips = listOf(
            trip(startedDaysAgo = 20f, km = 100f, l100 = 10f),
            trip(startedDaysAgo = 60f, km = 100f, l100 = 12f),
            trip(startedDaysAgo = 120f, km = 500f, l100 = 20f)
        )
        assertEquals(10.6667f, JournalConsumptionBaseline.estimate(trips, now)!!, 0.01f)
    }

    @Test
    fun `needs at least 200 weighted km`() {
        val trips = listOf(
            trip(startedDaysAgo = 20f, km = 50f, l100 = 10f),
            trip(startedDaysAgo = 60f, km = 50f, l100 = 12f)
        )
        assertNull(JournalConsumptionBaseline.estimate(trips, now))
    }

    @Test
    fun `ignores invalid averages small trips and open trips`() {
        val trips = listOf(
            trip(startedDaysAgo = 20f, km = 300f, l100 = 2f),
            trip(startedDaysAgo = 20f, km = 300f, l100 = 40f),
            trip(startedDaysAgo = 20f, km = 5f, l100 = 10f),
            TripRecord(
                startedAtMs = now - 20L * 86_400_000L,
                endedAtMs = null,
                distanceKm = 300f,
                avgL100 = 10f
            )
        )
        assertNull(JournalConsumptionBaseline.estimate(trips, now))
    }
}

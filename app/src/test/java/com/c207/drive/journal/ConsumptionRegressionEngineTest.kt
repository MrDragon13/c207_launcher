package com.c207.drive.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsumptionRegressionEngineTest {
    @Test
    fun `falls back gracefully below 10 trips`() {
        val trips = listOf(
            TripRecord(startedAtMs = 1L, distanceKm = 15f, durationSec = 900, avgL100 = 11.5f),
            TripRecord(startedAtMs = 2L, distanceKm = 30f, durationSec = 1200, avgL100 = 9.5f)
        )
        val res = ConsumptionRegressionEngine.fit(trips, currentFuelL = 50, currentOutsideTempC = 10f)
        assertEquals(2, res.sampleCount)
        org.junit.Assert.assertNull(res.cityRangeKm)
        org.junit.Assert.assertNull(res.highwayRangeKm)
    }

    @Test
    fun `ridge regression recovers cold and idle penalty on synthetic trips`() {
        val trips = ArrayList<TripRecord>()
        for (i in 0 until 24) {
            val idle = if (i % 2 == 0) 0.35f else 0.05f
            val temp = -10f + (i % 6) * 6f
            val avgSpd = if (idle > 0.2f) 24f else 85f
            val ac = if (i % 3 == 0) 1f else 0f
            val gas = 15f + (i % 5) * 3f
            val y = (9.0f + 7.5f * idle - 0.12f * temp - 0.02f * avgSpd + 0.8f * ac + 0.1f * gas)
            trips.add(
                TripRecord(
                    startedAtMs = i * 1000L,
                    distanceKm = 20f,
                    durationSec = 1200,
                    idleSec = (1200 * idle).toInt(),
                    avgSpeedKmh = avgSpd,
                    outsideTempAvgC = temp,
                    acShare = ac,
                    acObserved = true,
                    meanGasPct = gas,
                    gasObserved = true,
                    avgL100 = y
                )
            )
        }
        val res = ConsumptionRegressionEngine.fit(trips, currentFuelL = 60, currentOutsideTempC = 0f, avgDailyKm = 32f)
        assertEquals(24, res.sampleCount)
        assertNotNull(res.cityL100)
        assertNotNull(res.highwayL100)
        assertTrue("City L/100 should exceed highway L/100", res.cityL100!! > res.highwayL100!!)
        assertTrue(res.daysUntilRefuel != null && res.daysUntilRefuel!! > 1f)
    }

    @Test
    fun `no history has no invented range`() {
        val result = ConsumptionRegressionEngine.fit(emptyList(), null)
        org.junit.Assert.assertNull(result.cityRangeKm)
        org.junit.Assert.assertNull(result.daysUntilRefuel)
    }
}

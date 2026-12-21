package com.c207.drive.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JournalEnginesTest {
    @Test
    fun `refuel detector fires on +3L jump and computes tank L100`() {
        val d = RefuelDetector()
        d.seed(RefuelRecord(timestampMs = 100L, odometerKm = 120_300f, litersBefore = 20, litersAfter = 66, litersAdded = 46))
        assertNull(d.onSample(1000L, 120_700f, 22))
        assertNull(d.onSample(2000L, 120_700f, 66))
        assertNull(d.onSample(4000L, 120_700f, 66))
        val r = d.onSample(6000L, 120_700f, 66)
        assertNotNull(r)
        assertEquals(44, r!!.litersAdded)
        assertEquals(400f, r.distanceSincePrevKm!!, 0.5f)
        assertEquals(11.0f, r.tankL100!!, 0.5f)
    }

    @Test
    fun `partial refuel uses difference from previous fill and rejects transient jump`() {
        val d = RefuelDetector()
        d.seed(RefuelRecord(timestampMs = 100L, odometerKm = 100f, litersBefore = 30, litersAfter = 50, litersAdded = 20))
        assertNull(d.onSample(1000L, 200f, 30))
        assertNull(d.onSample(2000L, 200f, 35))
        assertNull(d.onSample(3000L, 200f, 30))
        assertNull(d.onSample(4000L, 200f, 40))
        assertNull(d.onSample(6000L, 200f, 40))
        val result = d.onSample(8000L, 200f, 40)
        assertNotNull(result)
        assertEquals(20f, result!!.tankL100!!, 0.01f)
        assertEquals(10, result.litersAdded)
    }

    @Test
    fun `fuel fluctuations do not double count consumption`() {
        val journey = SmartJourneyTracker()
        journey.onSample(1000L, 100f, 30f, 900, 50)
        journey.onSample(2000L, 101f, 30f, 900, 49)
        journey.onSample(3000L, 102f, 30f, 900, 50)
        journey.onSample(4000L, 103f, 30f, 900, 49)
        assertEquals(1f, journey.snapshot().fuelUsedL, 0.001f)
    }

    @Test
    fun `checkpoint resumes same trip with no fictitious idle time`() {
        val agg = TripAggregator()
        agg.onSample(1000L, 100f, 20f, 900, 80, 14f, 50, 10f, 0, false, 0f)
        agg.onSample(2000L, 101f, 40f, 1200, 81, 14f, 50, 10f, 20, false, 0f)
        val checkpoint = agg.finish(2000L)!!
        val restored = TripAggregator()
        restored.restore(checkpoint)
        restored.onSample(30_000L, 102f, 40f, 1200, 85, 14f, 49, 10f, 20, false, 0f)
        val result = restored.snapshot()!!
        assertEquals(1000L, result.startedAtMs)
        assertEquals(2f, result.distanceKm, 0.001f)
        assertEquals(0, result.idleSec)
        assertEquals(1f, result.fuelUsedL, 0.001f)
    }

    @Test
    fun `smart route archives on long confirmed stop`() {
        val journey = SmartJourneyTracker()
        journey.onSample(1000L, 100f, 40f, 1500, 50)
        journey.onSample(2000L, 101f, 40f, 1500, 49)
        journey.onEngineOff()
        journey.expire(2000L + SmartJourneyTracker.MAX_STOP_MERGE_MS + 1)
        assertNotNull(journey.takeCompleted())
        assertTrue(!journey.snapshot().active)
    }

    @Test
    fun `trip aggregator records distance, idle, and speed bins`() {
        val agg = TripAggregator()
        assertNull(agg.onSample(0L, 100f, 0f, 0, 80, 12.6f, 50, 10f, 0, false, 0f))
        agg.onSample(1000L, 100.0f, 0f, 800, 70, 14.4f, 50, 10f, 0, false, 0f)
        agg.onSample(2000L, 100.5f, 45f, 2000, 75, 14.5f, 50, 10f, 25, true, 5f)
        agg.onSample(3000L, 101.2f, 95f, 2400, 86, 14.5f, 49, 10f, 30, true, 1f)
        val trip = agg.finish(4000L)
        assertNotNull(trip)
        assertTrue(trip!!.distanceKm >= 1.0f)
        assertTrue(trip.speedBins.totalSec >= 1)
    }

    @Test
    fun `battery tracker emits crank event and parking drain`() {
        val bt = BatteryAndThermalTracker()
        bt.onSample(0L, "OFF", 12.7f, 0, 15, 5f, 120_700f, false, false)
        val wake = bt.onSample(10 * 3_600_000L, "ACC", 12.4f, 0, 15, 5f, 120_700f, false, false)
        assertNotNull(wake.parkingSession)
        assertEquals(30f, wake.parkingSession!!.drainMvPerHour!!, 1.0f)

        bt.onSample(10 * 3_600_000L + 500L, "CRANK", 10.2f, 220, 15, 5f, 120_700f, false, false)
        bt.onSample(10 * 3_600_000L + 1500L, "CRANK", 9.8f, 300, 15, 5f, 120_700f, false, false)
        val running = bt.onSample(10 * 3_600_000L + 3000L, "ON", 14.5f, 1100, 16, 5f, 120_700f, false, false)
        assertNotNull(running.crankEvent)
        assertEquals(9.8f, running.crankEvent!!.minCrankVoltageV!!, 0.05f)
    }

    @Test
    fun `wheel diagnostics detects RWD wheel slip`() {
        val wd = WheelDiagnosticsEngine()
        assertTrue(wd.detectWheelSlip(40f, 40f, 48f, 47f, 60))
        assertTrue(!wd.detectWheelSlip(40f, 40f, 40.5f, 40.2f, 60))
    }

    @Test
    fun `assyst oil estimator increases wear on cold short trips`() {
        val normal = listOf(TripRecord(startedAtMs = 1L, distanceKm = 40f, durationSec = 2400, isShortCold = false))
        val harsh = listOf(TripRecord(startedAtMs = 2L, distanceKm = 4f, durationSec = 420, isShortCold = true, highRpmShare = 0.25f, hardAccelCount = 4))
        assertTrue(AssystOilEstimator.wearFactor(harsh) > AssystOilEstimator.wearFactor(normal))
    }

    @Test
    fun `route clusterer groups trips within 350m`() {
        val base = RouteCluster(id = 1L, label = "Дом → Работа", startLat = 55.7558, startLon = 37.6173, endLat = 55.7800, endLon = 37.6300, tripCount = 3)
        val trip = TripRecord(startedAtMs = 1L, distanceKm = 5f, durationSec = 600, startLat = 55.7560, startLon = 37.6175, endLat = 55.7802, endLon = 37.6301)
        val assigned = RouteClusterer.assignCluster(trip, listOf(base))
        assertNotNull(assigned)
        assertEquals(1L, assigned!!.id)
        assertEquals(4, assigned.tripCount)
    }

    @Test
    fun `smart journey merges 30m refuel stop, ignores fuel jump, and survives restore`() {
        val sj = SmartJourneyTracker()
        sj.onSample(0L, 100.0f, 80f, 2200, 40)
        sj.onSample(2000L, 102.0f, 90f, 2400, 38) // 2 km, 2 L used
        sj.onSample(3000L, 102.0f, 0f, 0, 38)     // Engine OFF for coffee + refuel

        // Simulate reboot serialization
        val raw = sj.serialize()
        val restored = SmartJourneyTracker()
        restored.restore(raw)

        // 30 minutes later, tank refueled from 38 -> 66 L
        val resume = 30L * 60_000L
        restored.onSample(resume, 102.0f, 60f, 2000, 66)
        restored.onSample(resume + 2000L, 105.0f, 90f, 2400, 65) // +3 km, +1 L used

        val snap = restored.snapshot()
        assertTrue(snap.active)
        assertEquals(5.0f, snap.distanceKm, 0.2f)
        assertEquals(2, snap.segmentCount)
        assertEquals(1, snap.stopCount)
        assertEquals(3.0f, snap.fuelUsedL, 0.1f)
    }
}

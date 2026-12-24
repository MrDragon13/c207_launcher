package com.c207.drive.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripFuelTrackerTest {
    @Test
    fun staysNullUntilMinimumDistanceAndFuelAreObserved() {
        val tracker = TripFuelTracker()
        val s1 = tracker.update(odometerKm = 120700.0f, fuelLiters = 66)
        assertEquals(0.0f, s1.tripDistanceKm!!, 0.01f)
        assertNull(s1.avgLitersPer100Km)
        assertEquals(528, s1.estimatedRangeKm) // 66 L / 12.5 L/100km baseline

        // Short 5 km drive, no drop yet.
        val s2 = tracker.update(odometerKm = 120705.0f, fuelLiters = 66)
        assertEquals(5.0f, s2.tripDistanceKm!!, 0.01f)
        assertNull(s2.avgLitersPer100Km)
        assertEquals(528, s2.estimatedRangeKm)
    }

    @Test
    fun computesConsumptionAndRangeAcrossDriveAndIgnoresRefuel() {
        var saved: String? = null
        val tracker = TripFuelTracker(loadRaw = { saved }, saveRaw = { saved = it })
        tracker.update(odometerKm = 120700.0f, fuelLiters = 50)
        // Drive 100 km, use 10 L -> 10.0 L/100 km, 40 L left -> 400 km range.
        val s1 = tracker.update(odometerKm = 120800.0f, fuelLiters = 40)
        assertEquals(100.0f, s1.tripDistanceKm!!, 0.05f)
        assertEquals(10.0f, s1.avgLitersPer100Km!!, 0.05f)
        assertEquals(400, s1.estimatedRangeKm)

        // Refuel from 40 L to 66 L: consumption stays 10.0 L/100 km, range jumps to 660 km.
        val s2 = tracker.update(odometerKm = 120800.0f, fuelLiters = 66)
        assertEquals(10.0f, s2.avgLitersPer100Km!!, 0.05f)
        assertEquals(660, s2.estimatedRangeKm)

        // Reload in a fresh instance and verify persistence.
        val reloaded = TripFuelTracker(loadRaw = { saved }, saveRaw = { saved = it })
        val s3 = reloaded.update(odometerKm = 120810.0f, fuelLiters = 65)
        assertEquals(110.0f, s3.tripDistanceKm!!, 0.05f)
        assertEquals(10.0f, s3.avgLitersPer100Km!!, 0.05f)
        assertEquals(650, s3.estimatedRangeKm)
    }

    @Test
    fun ignoresOutOfRangeImplausibleConsumption() {
        val tracker = TripFuelTracker()
        tracker.update(odometerKm = 120700.0f, fuelLiters = 66)
        // 10 km with 10 L drop = 100 L/100 km (implausible avg -> null; range falls back to 12.5 L/100 km).
        val s = tracker.update(odometerKm = 120710.0f, fuelLiters = 56)
        assertNull(s.avgLitersPer100Km)
        assertEquals(448, s.estimatedRangeKm)
    }

    @Test
    fun `default basis is marked as default estimate`() {
        val s = TripFuelTracker().update(120_700f, 66, learnedL100 = null)
        assertEquals(528, s.estimatedRangeKm)
        assertEquals(12.5f, s.rangeBasisL100!!, 0.001f)
        assertEquals(RangeSource.DEFAULT_ESTIMATE, s.rangeSource)
    }

    @Test
    fun `learned history beats default and live average beats learned`() {
        val t = TripFuelTracker()
        val learned = t.update(120_700f, 66, learnedL100 = 11.0f)
        assertEquals(RangeSource.LEARNED_HISTORY, learned.rangeSource)
        assertEquals(600, learned.estimatedRangeKm) // 66 / 11 * 100

        // drive 100 km using 10 L → live avg 10.0 wins
        val live = t.update(120_800f, 56, learnedL100 = 11.0f)
        assertEquals(RangeSource.LIVE_TRIP_AVG, live.rangeSource)
        assertEquals(560, live.estimatedRangeKm)
    }

    @Test
    fun `no fuel source yields no range estimate`() {
        val s = TripFuelTracker().update(120_700f, null, learnedL100 = 11f)
        assertNull(s.estimatedRangeKm)
        assertNull(s.rangeSource)
        assertNull(s.rangeBasisL100)
    }

    @Test
    fun `currentSnapshot returns null range when fuel missing but odometer present`() {
        val tracker = TripFuelTracker(loadRaw = { null }, saveRaw = {})
        tracker.update(odometerKm = 1000.0f, fuelLiters = null)
        tracker.update(odometerKm = 1012.5f, fuelLiters = null)
        val snap = tracker.currentSnapshot(currentFuelLiters = null)
        assertEquals(12.5f, snap.tripDistanceKm!!, 0.01f)
        assertNull(snap.estimatedRangeKm)
    }
}

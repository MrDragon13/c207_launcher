package com.c207.drive.journal

import com.c207.drive.journal.BootStartDetector.Observation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BootStartGateTest {
    private class Session {
        val gate = BootStartGate()
        val aggregator = TripAggregator()
        var finished: TripRecord? = null

        fun sample(nowMs: Long, ignition: String, rpm: Int, speedKmh: Float = 0f): BootStartGate.Decision {
            val decision = gate.onSample(nowMs, ignition, rpm, speedKmh)
            if (decision.markBootDelayedStart) aggregator.markBootDelayedStart()
            val trip = aggregator.onSample(
                nowMs = nowMs,
                odometerKm = 120_000f,
                speedKmh = speedKmh,
                rpm = rpm,
                coolantC = 80,
                batteryV = 14f,
                fuelLiters = 50,
                outsideTempC = 5f,
                gasPct = 0,
                acOn = false,
                steeringAngleDeg = 0f,
                ignition = ignition
            )
            if (trip != null) finished = trip
            return decision
        }

        fun snapshotStartedAfterBootDelay(): Boolean =
            gate.startedAfterBootDelay(aggregator.snapshot())
    }

    @Test
    fun `delayed boot marks only the first trip and rearms after ignition off`() {
        val s = Session()
        s.sample(0L, "ON", 800)
        s.sample(1000L, "ON", 800)
        s.sample(2000L, "ON", 800)
        assertEquals(Observation.UNDECIDED, s.gate.observation)
        assertFalse(s.snapshotStartedAfterBootDelay())

        val confirmed = s.sample(3000L, "ON", 800)
        assertTrue(confirmed.markBootDelayedStart)
        assertEquals(Observation.STARTED_AFTER_BOOT, confirmed.observation)
        assertTrue(s.aggregator.snapshot()!!.startedAfterBootDelay)
        assertTrue(s.snapshotStartedAfterBootDelay())

        val continued = s.sample(4000L, "ON", 800)
        assertFalse("continued RUNNING must not re-apply the boot-delay mark", continued.markBootDelayedStart)
        assertEquals(Observation.STARTED_AFTER_BOOT, continued.observation)
        s.sample(5000L, "ON", 800)
        assertTrue(s.aggregator.snapshot()!!.startedAfterBootDelay)
        assertTrue(s.snapshotStartedAfterBootDelay())

        val off = s.sample(6000L, "OFF", 0)
        assertFalse(off.markBootDelayedStart)
        assertEquals(Observation.UNDECIDED, off.observation)
        assertNotNull(s.finished)
        assertTrue(s.finished!!.startedAfterBootDelay)
        assertNull(s.aggregator.snapshot())
        assertFalse(s.snapshotStartedAfterBootDelay())

        s.sample(7000L, "ACC", 0)
        val secondStart = s.sample(8000L, "ON", 800)
        assertFalse(secondStart.markBootDelayedStart)
        assertEquals(Observation.NORMAL_START, secondStart.observation)
        assertNotNull(s.aggregator.snapshot())
        assertFalse(s.aggregator.snapshot()!!.startedAfterBootDelay)
        assertFalse(s.snapshotStartedAfterBootDelay())

        s.sample(9000L, "ON", 800)
        s.sample(12_000L, "ON", 800)
        assertFalse(s.aggregator.snapshot()!!.startedAfterBootDelay)
        assertFalse(s.snapshotStartedAfterBootDelay())

        val secondOff = s.sample(13_000L, "OFF", 0)
        assertFalse(secondOff.markBootDelayedStart)
        assertNotNull(s.finished)
        assertFalse(s.finished!!.startedAfterBootDelay)
    }

    @Test
    fun `acc stop after delayed boot rearms so crank then running is normal`() {
        val s = Session()
        s.sample(0L, "ON", 800)
        s.sample(3000L, "ON", 800)
        assertTrue(s.snapshotStartedAfterBootDelay())

        val acc = s.sample(4000L, "ACC", 0)
        assertFalse(acc.markBootDelayedStart)
        assertEquals(Observation.UNDECIDED, acc.observation)
        assertNotNull(s.finished)
        assertTrue(s.finished!!.startedAfterBootDelay)

        val crank = s.sample(5000L, "CRANK", 300)
        assertFalse(crank.markBootDelayedStart)
        assertEquals(Observation.UNDECIDED, crank.observation)
        val run = s.sample(6000L, "ON", 800)
        assertFalse(run.markBootDelayedStart)
        assertEquals(Observation.NORMAL_START, run.observation)
        assertFalse(s.aggregator.snapshot()!!.startedAfterBootDelay)
        assertFalse(s.snapshotStartedAfterBootDelay())

        s.sample(10_000L, "ON", 800)
        assertFalse(s.aggregator.snapshot()!!.startedAfterBootDelay)
        assertFalse(s.snapshotStartedAfterBootDelay())
    }

    @Test
    fun `reset clears the decision for the next acc session`() {
        val s = Session()
        s.sample(0L, "ON", 800)
        s.sample(3000L, "ON", 800)
        assertTrue(s.snapshotStartedAfterBootDelay())

        s.aggregator.finish(4000L)
        s.gate.reset()
        assertEquals(Observation.UNDECIDED, s.gate.observation)
        assertFalse(s.snapshotStartedAfterBootDelay())

        val preStart = s.sample(5000L, "OFF", 0)
        assertFalse(preStart.markBootDelayedStart)
        val run = s.sample(6000L, "ON", 800)
        assertFalse(run.markBootDelayedStart)
        assertEquals(Observation.NORMAL_START, run.observation)
        assertFalse(s.snapshotStartedAfterBootDelay())
    }
}

package com.c207.drive.journal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccelerationTimerEngineTest {
    @Test
    fun `manual 0-100 interpolates front axle and ignores rear wheel spin`() {
        val engine = AccelerationTimerEngine()
        var t = 1_000L
        engine.arm(t, 0f)
        // Hold stop 500 ms to arm
        engine.onSample(t + 500L, 0f, 0f, 0f, 0f, rpm = 800, gasPct = 0)
        assertEquals(AccelPhase.ARMED, engine.liveState().phase)

        t += 600L
        // Launch with rear wheel spin (rear +15 km/h above front)
        var run: AccelRun? = null
        for (step in 0..70) {
            val front = (step * 1.5f).coerceAtMost(105f)
            val rear = if (front < 45f) front + 12f else front
            val ts = t + step * 100L
            run = engine.onSample(ts, front, front, rear, rear, rpm = 4500, gasPct = 100, outsideTempC = 18f, coolantC = 88, fuelL = 40)
            if (run != null) break
        }
        assertNotNull(run)
        assertEquals("0_100", run!!.runType)
        assertTrue("Expected valid run", run.isValid)
        assertTrue("Expected wheel slip detected", run.wheelSlip)
        assertNotNull(run.split30Ms)
        assertNotNull(run.split60Ms)
        assertNotNull(run.split80Ms)
        assertTrue("Expected realistic 0-100 duration ~6.7s, got ${run.durationMs}", run.durationMs in 6000..7500)
        assertNotNull(engine.liveState().personalBest0To100Ms)
    }

    @Test
    fun `large CAN gap marks run invalid`() {
        val engine = AccelerationTimerEngine()
        engine.arm(1000L, 0f)
        engine.onSample(1500L, 0f, 0f, 0f, 0f)
        engine.onSample(1600L, 5f, 5f, 5f, 5f, gasPct = 100)
        engine.onSample(2500L, 40f, 40f, 40f, 40f, gasPct = 100) // 900 ms gap
        val run = engine.onSample(2700L, 102f, 102f, 102f, 102f, gasPct = 100)
        assertNotNull(run)
        assertFalse(run!!.isValid)
    }

    @Test
    fun `cancel resets to idle`() {
        val engine = AccelerationTimerEngine()
        engine.arm(0L, 0f)
        engine.cancel()
        assertEquals(AccelPhase.IDLE, engine.liveState().phase)
        assertNull(engine.liveState().lastRun)
    }
}

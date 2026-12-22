package com.c207.drive.journal

import com.c207.drive.journal.BootStartDetector.Observation
import org.junit.Assert.assertEquals
import org.junit.Test

class BootStartDetectorTest {
    @Test
    fun `running from the first sample confirmed after three seconds is started after boot`() {
        val d = BootStartDetector()
        assertEquals(Observation.UNDECIDED, d.observation)
        assertEquals(Observation.UNDECIDED, d.onSample(0L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(2999L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, d.onSample(3000L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, d.observation)
        assertEquals(Observation.STARTED_AFTER_BOOT, d.onSample(4000L, "OFF", 0, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, d.onSample(5000L, "ON", 800, 0f))
    }

    @Test
    fun `crank inside the confirmation window makes it a normal start`() {
        val d = BootStartDetector()
        assertEquals(Observation.UNDECIDED, d.onSample(0L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(1000L, "CRANK", 300, 0f))
        assertEquals(Observation.NORMAL_START, d.onSample(2000L, "ON", 800, 0f))
        assertEquals(Observation.NORMAL_START, d.observation)
        assertEquals(Observation.NORMAL_START, d.onSample(3000L, "ON", 800, 0f))
    }

    @Test
    fun `pre-start ignition states make the next start normal`() {
        val fromAcc = BootStartDetector()
        assertEquals(Observation.UNDECIDED, fromAcc.onSample(0L, "ACC", 0, 0f))
        assertEquals(Observation.NORMAL_START, fromAcc.onSample(500L, "ON", 800, 0f))

        val fromOff = BootStartDetector()
        assertEquals(Observation.UNDECIDED, fromOff.onSample(0L, "OFF", 0, 0f))
        assertEquals(Observation.NORMAL_START, fromOff.onSample(500L, "ON", 800, 0f))
    }

    @Test
    fun `first batch without rpm still detects started after boot`() {
        val d = BootStartDetector()
        assertEquals(Observation.UNDECIDED, d.onSample(0L, "ON", null, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(200L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(3199L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, d.onSample(3200L, "ON", 800, 0f))
    }

    @Test
    fun `interrupted running resets the confirmation timer`() {
        val d = BootStartDetector()
        assertEquals(Observation.UNDECIDED, d.onSample(0L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(2000L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(2500L, "ON", 0, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(3000L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(5999L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, d.onSample(6000L, "ON", 800, 0f))
    }

    @Test
    fun `unknown or stopped samples also reset the confirmation timer`() {
        val unknown = BootStartDetector()
        assertEquals(Observation.UNDECIDED, unknown.onSample(0L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, unknown.onSample(2000L, "ON", null, 0f))
        assertEquals(Observation.UNDECIDED, unknown.onSample(3000L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, unknown.onSample(5999L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, unknown.onSample(6000L, "ON", 800, 0f))

        val stopped = BootStartDetector()
        assertEquals(Observation.UNDECIDED, stopped.onSample(0L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, stopped.onSample(2000L, "ON", 0, 12f))
        assertEquals(Observation.UNDECIDED, stopped.onSample(3000L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, stopped.onSample(5999L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, stopped.onSample(6000L, "ON", 800, 0f))
    }

    @Test
    fun `reset clears the decision for the next acc session`() {
        val d = BootStartDetector()
        assertEquals(Observation.UNDECIDED, d.onSample(0L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, d.onSample(3000L, "ON", 800, 0f))

        d.reset()
        assertEquals(Observation.UNDECIDED, d.observation)
        assertEquals(Observation.UNDECIDED, d.onSample(4000L, "ACC", 0, 0f))
        assertEquals(Observation.NORMAL_START, d.onSample(4500L, "ON", 800, 0f))

        d.reset()
        assertEquals(Observation.UNDECIDED, d.observation)
        assertEquals(Observation.UNDECIDED, d.onSample(6000L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(8999L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, d.onSample(9000L, "ON", 800, 0f))
    }

    @Test
    fun `custom confirmation window is honored`() {
        val d = BootStartDetector(confirmMs = 1000L)
        assertEquals(Observation.UNDECIDED, d.onSample(0L, "ON", 800, 0f))
        assertEquals(Observation.UNDECIDED, d.onSample(999L, "ON", 800, 0f))
        assertEquals(Observation.STARTED_AFTER_BOOT, d.onSample(1000L, "ON", 800, 0f))
    }
}

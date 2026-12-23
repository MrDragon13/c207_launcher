package com.c207.drive.vehicle

import com.c207.drive.core.model.DriveMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveModeTrackerTest {
    @Test fun `real 15-02 sequence after E clears reconstructs S A M and E`() {
        val t = DriveModeTracker()
        // 15:02:28.009 0x0388.b2 0x07 -> 0x03
        assertEquals(DriveMode.E, t.onModeBit(false).mode)
        // 15:02:33.740 / 35.915 / 41.606 0x03FC.b0 0xCC -> 0xEC pulses
        assertEquals(DriveMode.S, t.onButtonPulse().mode)
        assertEquals(DriveMode.A, t.onButtonPulse().mode)
        assertEquals(DriveMode.M, t.onButtonPulse().mode)
        // 15:02:41.722 0x0388.b2 0x03 -> 0x07
        val back = t.onModeBit(true)
        assertEquals(DriveMode.E, back.mode)
        assertTrue(back.changed)
    }

    @Test fun `pulses cycle forever without an expiry`() {
        val t = DriveModeTracker()
        assertEquals(DriveMode.S, t.onButtonPulse().mode)
        assertEquals(DriveMode.A, t.onButtonPulse().mode)
        assertEquals(DriveMode.M, t.onButtonPulse().mode)
        assertEquals(DriveMode.E, t.onButtonPulse().mode)
        assertEquals(DriveMode.S, t.onButtonPulse().mode)
    }

    @Test fun `repeated E bit frames do not move the mode`() {
        val t = DriveModeTracker()
        t.onButtonPulse()
        assertTrue(t.onModeBit(true).changed) // resync S -> E
        assertFalse(t.onModeBit(true).changed) // repeated frame is a no-op
        assertEquals(DriveMode.E, t.mode)
    }
}

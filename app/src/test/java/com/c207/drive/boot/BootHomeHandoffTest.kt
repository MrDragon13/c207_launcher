package com.c207.drive.boot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BootHomeHandoffTest {
    @Test fun lockedDoesNotLaunch() {
        var launches = 0
        val h = BootHomeHandoff({ false }) { launches++ }
        assertFalse(h.handOffIfUnlocked())
        assertEquals(0, launches)
        assertFalse(h.handedOff)
    }

    @Test fun unlockedLaunchesOnce() {
        var launches = 0
        val h = BootHomeHandoff({ true }) { launches++ }
        assertTrue(h.handOffIfUnlocked())
        assertEquals(1, launches)
        assertTrue(h.handedOff)
        assertFalse(h.handOffIfUnlocked())
        assertEquals(1, launches)
    }
}

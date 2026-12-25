package com.c207.drive.windowing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoneAwakePolicyTest {
    @Test fun expectedNotYetPresentedIsNeverAutoClosed() {
        assertFalse(ZoneAwakePolicy.canAutoCloseEmpty("nav", isExpected = true, everPresented = false, graceActive = false, misses = 2))
        assertFalse(ZoneAwakePolicy.canAutoCloseEmpty("nav", isExpected = true, everPresented = false, graceActive = false, misses = 5))
        assertTrue(ZoneAwakePolicy.canAutoCloseEmpty("nav", isExpected = true, everPresented = true, graceActive = false, misses = 2))
        assertFalse(ZoneAwakePolicy.canAutoCloseEmpty("nav", isExpected = true, everPresented = true, graceActive = true, misses = 2))
        assertFalse(ZoneAwakePolicy.canAutoCloseEmpty("nav", isExpected = true, everPresented = true, graceActive = false, misses = 1))
        assertTrue(ZoneAwakePolicy.canAutoCloseEmpty("media", isExpected = false, everPresented = false, graceActive = false, misses = 0))
    }

    @Test fun explicitUserBackClosesEmptyExpectedZoneAfterTwoMisses() {
        assertFalse(ZoneAwakePolicy.canAutoCloseEmpty("media", isExpected = true, everPresented = false, graceActive = false, misses = 1, afterUserBack = true))
        assertTrue(ZoneAwakePolicy.canAutoCloseEmpty("media", isExpected = true, everPresented = false, graceActive = false, misses = 2, afterUserBack = true))
        assertFalse(ZoneAwakePolicy.canAutoCloseEmpty("media", isExpected = true, everPresented = false, graceActive = true, misses = 2, afterUserBack = true))
    }

    @Test fun restoreOnlyAsleepExpectedZonesWhenActive() {
        assertEquals(
            setOf("nav"),
            ZoneAwakePolicy.shouldRestore(setOf("nav", "media"), mapOf("nav" to false, "media" to true), active = true)
        )
        assertEquals(
            emptySet<String>(),
            ZoneAwakePolicy.shouldRestore(setOf("nav"), mapOf("nav" to false), active = false)
        )
        assertEquals(
            emptySet<String>(),
            ZoneAwakePolicy.shouldRestore(emptySet(), mapOf("nav" to false), active = true)
        )
    }
}

package com.c207.drive.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BroadcastSanitizerTest {
    @Test
    fun decodesOnlyKnownAccStatusValues() {
        assertEquals(true, BroadcastSanitizer.accSleeping(0))
        assertEquals(false, BroadcastSanitizer.accSleeping(1))
        assertNull(BroadcastSanitizer.accSleeping(null))
        assertNull(BroadcastSanitizer.accSleeping(2))
    }

    @Test
    fun validatesActionsAndRanges() {
        assertTrue(BroadcastSanitizer.isAllowedIncomingAction(BroadcastSanitizer.ACTION_CAN_SPEED))
        assertFalse(BroadcastSanitizer.isAllowedIncomingAction("com.evil.SPOOF"))
        assertFalse(BroadcastSanitizer.isAllowedIncomingAction(null))

        assertEquals(120, BroadcastSanitizer.sanitizeSpeed(120))
        assertNull(BroadcastSanitizer.sanitizeSpeed(-1))
        assertNull(BroadcastSanitizer.sanitizeSpeed(450))

        assertEquals(3200, BroadcastSanitizer.sanitizeRpm(3200))
        assertNull(BroadcastSanitizer.sanitizeRpm(-5))
        assertNull(BroadcastSanitizer.sanitizeRpm(18000))
    }

    @Test
    fun capsCanBytesAndSanitizesLogs() {
        val big = ByteArray(512) { 0x5A }
        val capped = BroadcastSanitizer.sanitizeCanBytes(big)
        assertEquals(256, capped?.size)

        val log = BroadcastSanitizer.sanitizeLogLine("com.szchoiceway.TEST", "a\nb\tc".repeat(60))
        assertTrue(log.length <= 180)
        assertFalse(log.contains('\n'))
        assertFalse(log.contains('\t'))
    }
}

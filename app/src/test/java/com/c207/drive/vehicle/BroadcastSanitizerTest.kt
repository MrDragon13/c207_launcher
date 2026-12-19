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
    fun separatesOemMediaCodesFromAndroidKeysAndUnrelatedControls() {
        val raw = BroadcastSanitizer.ACTION_CAN_KEY
        assertEquals(HardwareMediaAction.NEXT, BroadcastSanitizer.mediaKey(raw, 2))
        assertEquals(HardwareMediaAction.PREVIOUS, BroadcastSanitizer.mediaKey(raw, 3))
        assertEquals(HardwareMediaAction.PLAY, BroadcastSanitizer.mediaKey(raw, 4))
        assertEquals(HardwareMediaAction.TOGGLE, BroadcastSanitizer.mediaKey(raw, 6))
        assertEquals(HardwareMediaAction.PAUSE, BroadcastSanitizer.mediaKey(raw, -75))
        assertEquals(HardwareMediaAction.PAUSE, BroadcastSanitizer.mediaKey(raw, 181))
        assertNull(BroadcastSanitizer.mediaKey(raw, 85)) // MCU RETURN
        assertNull(BroadcastSanitizer.mediaKey(raw, 87)) // MCU SEARCH
        assertNull(BroadcastSanitizer.mediaKey(raw, 88)) // MCU DUAL
        val android = BroadcastSanitizer.ACTION_ZXW_KEY_EVT
        assertEquals(HardwareMediaAction.TOGGLE, BroadcastSanitizer.mediaKey(android, 85))
        assertEquals(HardwareMediaAction.NEXT, BroadcastSanitizer.mediaKey(android, 87))
        assertEquals(HardwareMediaAction.PREVIOUS, BroadcastSanitizer.mediaKey(android, 88))
    }

    @Test
    fun factoryKnobDirectionsAndRotationAreDistinct() {
        assertEquals(KnobAction.LEFT, BroadcastSanitizer.knobAction(1))
        assertEquals(KnobAction.RIGHT, BroadcastSanitizer.knobAction(2))
        assertEquals(KnobAction.UP, BroadcastSanitizer.knobAction(3))
        assertEquals(KnobAction.DOWN, BroadcastSanitizer.knobAction(4))
        assertEquals(KnobAction.ENTER, BroadcastSanitizer.knobAction(5))
        assertNull(BroadcastSanitizer.knobAction(6))
        assertEquals(KnobAction.ROTATE_LEFT, BroadcastSanitizer.knobAction(7))
        assertEquals(KnobAction.ROTATE_RIGHT, BroadcastSanitizer.knobAction(8))
        assertNull(BroadcastSanitizer.knobAction(-1))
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

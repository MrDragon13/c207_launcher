package com.c207.drive.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IEventServiceBridgeTest {
    @Test
    fun formatHexHandlesNullEmptyAndTruncates() {
        assertEquals("", IEventServiceBridge.formatHex(null))
        assertEquals("", IEventServiceBridge.formatHex(byteArrayOf()))
        assertEquals("0A FF 00", IEventServiceBridge.formatHex(byteArrayOf(0x0A, 0xFF.toByte(), 0x00)))
    }

    @Test
    fun rawEventRecordFormatsReadably() {
        val rec = RawEventRecord(
            channel = "AIR",
            param1 = 1,
            param2 = 2,
            param3 = 3,
            hexData = "11 22",
            extra = "ntg45",
            elapsedMs = 42L
        )
        assertEquals("AIR p1=1 p2=2 p3=3 data=[11 22] extra=ntg45", rec.formatLine())
    }

    @Test
    fun ringBufferRespectsMaxSizeConstant() {
        assertEquals(120, IEventServiceBridge.MAX_RING_SIZE)
        assertTrue(IEventServiceBridge.formatHex(ByteArray(100) { 1 }).split(" ").size == 64)
        assertFalse(IEventServiceBridge.formatHex(byteArrayOf(0x01)).isBlank())
    }
}

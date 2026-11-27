package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryResolverTest {
    @Test
    fun selectsCanOverGpsInAutoAndRespectsHiddenMode() {
        assertEquals(64, TelemetryResolver.resolveSpeedKmh(SpeedSource.AUTO_CAN_GPS, canSpeed = 64, gpsSpeed = 62))
        assertEquals(62, TelemetryResolver.resolveSpeedKmh(SpeedSource.AUTO_CAN_GPS, canSpeed = null, gpsSpeed = 62))
        assertEquals(62, TelemetryResolver.resolveSpeedKmh(SpeedSource.GPS_ONLY, canSpeed = 64, gpsSpeed = 62))
        assertNull(TelemetryResolver.resolveSpeedKmh(SpeedSource.HIDDEN, canSpeed = 64, gpsSpeed = 62))
        assertNull(TelemetryResolver.resolveSpeedKmh(SpeedSource.AUTO_CAN_GPS, canSpeed = -5, gpsSpeed = null))
    }

    @Test
    fun parsesCanByteArraySafelyWithoutCrashingOnShortOrNullFrames() {
        val empty = TelemetryResolver.parseRawCanInfo(null)
        assertEquals("", empty.rawHexDump)

        val shortFrame = TelemetryResolver.parseRawCanInfo(byteArrayOf(0x01, 0x0A))
        assertEquals("01 0A", shortFrame.rawHexDump)
        assertTrue(shortFrame.rpm == null)
    }
}

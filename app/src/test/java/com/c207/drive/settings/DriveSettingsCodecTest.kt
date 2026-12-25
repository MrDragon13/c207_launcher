package com.c207.drive.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSettingsCodecTest {
    @Test fun `showFuelLiters defaults to false and round trips`() {
        val decoded = DriveSettingsCodec.fromJson("{}")
        assertEquals(false, decoded.showFuelLiters)
        val encoded = DriveSettingsCodec.toJson(decoded.copy(showFuelLiters = true))
        assertTrue(encoded.contains("\"showFuelLiters\":true"))
        assertEquals(true, DriveSettingsCodec.fromJson(encoded).showFuelLiters)
    }
}

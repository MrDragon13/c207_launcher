package com.c207.drive.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TemperatureStripFormatterTest {
    @Test fun headerAndValuesOmitGearbox() {
        // gearbox is intentionally ignored (not confirmed as gearbox)
        assertEquals("ОЖ / МАСЛО / УЛИЦА", TemperatureStripFormatter.header(92, 89, 3f))
        assertEquals("ОЖ / МАСЛО", TemperatureStripFormatter.header(92, 89, null))
        assertEquals("МАСЛО / УЛИЦА", TemperatureStripFormatter.header(null, 89, 3f))
        assertEquals("УЛИЦА", TemperatureStripFormatter.header(null, null, null))
        assertEquals(listOf("92°", "89°", "3°"), TemperatureStripFormatter.values(92, 89, 3f))
        assertEquals(listOf("89°"), TemperatureStripFormatter.values(null, 89, null))
    }
}

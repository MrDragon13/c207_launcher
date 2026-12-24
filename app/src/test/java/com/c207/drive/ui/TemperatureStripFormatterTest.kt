package com.c207.drive.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TemperatureStripFormatterTest {
    @Test fun headerAndValuesIncludeGearboxInOrder() {
        // gearbox is intentionally ignored (not confirmed as gearbox)
        assertEquals("?? / ????? / ?????", TemperatureStripFormatter.header(92, 89, 55, 3f))
        assertEquals("?? / ?????", TemperatureStripFormatter.header(92, 89, 55, null))
        assertEquals("????? / ?????", TemperatureStripFormatter.header(null, 89, 55, 3f))
        assertEquals("?????", TemperatureStripFormatter.header(null, null, null, null))
        assertEquals(listOf("92?", "89?", "3?"), TemperatureStripFormatter.values(92, 89, 55, 3f))
        assertEquals(listOf("89?"), TemperatureStripFormatter.values(null, 89, 55, null))
    }
}

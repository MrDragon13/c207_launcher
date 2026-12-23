package com.c207.drive.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class TemperatureStripFormatterTest {
    @Test fun headerAndValuesIncludeGearboxInOrder() {
        assertEquals("ОЖ / МАСЛО / АКПП / УЛИЦА", TemperatureStripFormatter.header(92, 89, 55, 3f))
        assertEquals("ОЖ / МАСЛО / АКПП", TemperatureStripFormatter.header(92, 89, 55, null))
        assertEquals("МАСЛО / АКПП / УЛИЦА", TemperatureStripFormatter.header(null, 89, 55, 3f))
        assertEquals("УЛИЦА", TemperatureStripFormatter.header(null, null, null, null))
        assertEquals(listOf("92°", "89°", "55°", "3°"), TemperatureStripFormatter.values(92, 89, 55, 3f))
        assertEquals(listOf("89°", "55°"), TemperatureStripFormatter.values(null, 89, 55, null))
    }
}

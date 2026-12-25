package com.c207.drive.vehicle

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McuLogObserverTest {
    @Test
    fun `vin 0x204 is supported and multiplexed fragments bypass per-id coalescing`() {
        assertTrue(McuLogObserver.isSupportedCanId(0x204))
        assertTrue(McuLogObserver.isSupportedCanId(0x012d))
        assertTrue(McuLogObserver.isSupportedCanId(0x03fc))
        assertTrue(McuLogObserver.isIndependentReading(RawCanC207Decoder.Reading.VinFragment(0, "WDD2073")))
        assertFalse(McuLogObserver.isIndependentReading(RawCanC207Decoder.Reading.Fuel(50, 33)))
    }

    @Test
    fun `sourceTimestampMs rejects invalid values`() {
        org.junit.Assert.assertNull(McuLogObserver.sourceTimestampMs("not-a-ts SerialPortData: rx"))
        org.junit.Assert.assertNull(McuLogObserver.sourceTimestampMs("100.0 SerialPortData: rx"))
    }
}

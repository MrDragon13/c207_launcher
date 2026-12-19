package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import org.junit.Assert.*
import org.junit.Test

class FactoryDashboardTest {
    @Test
    fun parsesTypedFirmwareFieldsAndPreservesRealZero() {
        val reading = FactoryDashboard.decode(25, 0, false, 800, "17,5℃")!!
        val repo = VehicleStateRepository { 1000L }
        val state = repo.onCanReading(reading)
        assertEquals(0, state.speedKmh.value)
        assertEquals(SignalQuality.VALID, state.speedKmh.quality)
        assertEquals(800, state.rpm.value)
        assertEquals(17.5f, state.outsideTempC.value)
        assertEquals("zxw_8902_dashboard", state.speedKmh.source)
    }

    @Test
    fun rejectsOtherSubtypesAndUnknownUnits() {
        assertNull(FactoryDashboard.decode(26, 10, false, 800, "20℃"))
        assertNull(FactoryDashboard.decode(25, 10, null, 13000, "bogus"))
        val valid = FactoryDashboard.decode(25, 60, true, null, "68℉")!!
        assertEquals(97, valid.speedKmh)
        assertEquals(20f, valid.outsideTempC)
    }
}

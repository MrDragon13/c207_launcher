package com.c207.drive.vehicle.domain

import com.c207.drive.core.model.VehicleState
import com.c207.drive.vehicle.RawCanC207Decoder
import org.junit.Assert.assertEquals
import org.junit.Test

class VehicleSignalReducerTest {
    @Test fun `coolant primary 355 wins over secondary 231`() {
        val s0 = VehicleState()
        val r1 = VehicleSignalReducer.reduceDecoded(s0, RawCanC207Decoder.Reading.CoolantTemp(92), canId = 0x231, bus = 1, nowMs = 1000L, windowSmartLogic = true)
        val r2 = VehicleSignalReducer.reduceDecoded(r1.state, RawCanC207Decoder.Reading.EngineTemperatures(oilTempC = 89, coolantSecondaryC = 95, gearboxTempC = 55), canId = 0x355, bus = 1, nowMs = 1100L, windowSmartLogic = true)
        assertEquals(95, r2.state.coolantTempC.value)
        assertEquals("c207_can1_0x0355", r2.state.coolantTempC.source)
        assertEquals(92, r2.state.coolantSecondaryC.value)
    }
}

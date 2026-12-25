package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import org.junit.Assert.assertEquals
import org.junit.Test

class VehicleSignalCorrelationTest {
    private fun b(vararg v: Int) = v.map { it.toByte() }.toByteArray()

    @Test fun `known correlations 355 231 010c 205 019f`() {
        val repo = VehicleStateRepository(clockMs = { 2_000L })

        // 0x019F: outside temp 3.5C and odometer 120699.1 km (real captured bytes from decoder test).
        repo.onRawCanFrame(0x19f, b(0x00, 0x00, 0x57, 0xf0, 0x1e, 0x12, 0x6a, 0xcf))
        assertEquals(3.5f, repo.currentState().outsideTempC.value)
        assertEquals(120699.1f, repo.currentState().odometerKm.value!!, 0.05f)

        // 0x205: 14.8V (real crank-capture correlation).
        repo.onRawCanFrame(0x205, b(0x00, 0x94, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
        assertEquals(14.8f, repo.currentState().batteryVoltage.value!!, 0.01f)

        // 0x10C: 55L (Xentry correlation) => explicit 83% on 66L tank.
        repo.onRawCanFrame(0x10c, b(0x00, 0x37, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f))
        assertEquals(55, repo.currentState().fuelLiters.value)
        assertEquals(83, repo.currentState().fuelPercent.value)

        // 0x231 secondary, 0x355 primary coolant.
        repo.onRawCanFrame(0x231, b(0x49, 0x5c, 0xff, 0x04, 0x06, 0xff, 0xff, 0xff))
        assertEquals(92, repo.currentState().coolantTempC.value)
        assertEquals(92, repo.currentState().coolantSecondaryC.value)
        repo.onRawCanFrame(0x355, b(0x87, 0x4f, 0x81, 0x81, 0x64, 0x64, 0x01, 0x9a))
        assertEquals(95, repo.currentState().coolantTempC.value)
        assertEquals(SignalQuality.VALID, repo.currentState().coolantTempC.quality)
        assertEquals(92, repo.currentState().coolantSecondaryC.value)
    }
}

package com.c207.drive.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleTripCacheTest {
    @Test
    fun encodesAndRestoresFullTripSnapshotWithoutWaitingForBroadcasts() {
        val original = VehicleStatus(
            speed = null,
            speedFromGps = false,
            rpm = 640,
            coolantTempC = 86,
            outsideTempC = 3.5f,
            batteryVoltage = 14.3f,
            gearLabel = "P",
            fuelPercent = 85,
            parkGear = true,
            seatbeltAlert = false,
            driverDoorOpen = true,
            passengerDoorOpen = true,
            lowBeam = true,
            highBeam = false,
            frontFogOn = true,
            rearFogOn = false,
            steeringAngleDeg = -12.0f,
            gasPedalPercent = 24,
            ignitionState = "ON",
            climate = ClimateState(leftTempC = 22f, rightTempC = 22f, fanLevel = 4, autoOn = true, acOn = true, verified = true)
        )

        val raw = VehicleTripCache.encode(original, bootCount = 42)
        val parsed = VehicleTripCache.parse(raw)
        assertEquals("42", parsed["boot"])

        val repo = VehicleStateRepository(clockMs = { 5000L })
        VehicleTripCache.applyTo(parsed, repo)

        val restored = VehicleStatus.from(repo.currentState(), 5000L)
        assertTrue(restored.hasCarReadings)
        assertEquals("P", restored.gearLabel)
        assertEquals(640, restored.rpm)
        assertEquals(86, restored.coolantTempC)
        assertEquals(3.5f, restored.outsideTempC)
        assertEquals(14.3f, restored.batteryVoltage!!, 0.01f)
        assertEquals(85, restored.fuelPercent)
        assertEquals(true, restored.parkGear)
        assertEquals(false, restored.seatbeltAlert)
        assertEquals(true, restored.driverDoorOpen)
        assertEquals(true, restored.passengerDoorOpen)
        assertEquals(true, restored.lowBeam)
        assertEquals(true, restored.frontFogOn)
        assertEquals(false, restored.rearFogOn)
        assertEquals(-12.0f, restored.steeringAngleDeg!!, 0.5f)
        assertEquals(24, restored.gasPedalPercent)
        assertEquals("ON", restored.ignitionState)
        assertEquals(22f, restored.climate?.leftTempC)
        assertEquals(4, restored.climate?.fanLevel)
    }
}

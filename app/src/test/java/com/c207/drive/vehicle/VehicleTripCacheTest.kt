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
    @Test
    fun cachedValuesNeverBlockLiveCanAndVerifiedRawOriginCanUpdate() {
        val repo = VehicleStateRepository(clockMs = { 5000L })
        repo.restoreSnapshot(VehicleStatus(speed = null, speedFromGps = false, rpm = null, batteryVoltage = 14.3f, fuelPercent = 85,
            highBeam = true, lowBeam = false, coolantTempC = 80, steeringAngleDeg = 15f))
        assertEquals(com.c207.drive.core.model.SignalQuality.PROVISIONAL, repo.currentState().batteryVoltage.quality)
        repo.onDecodedCanFrame(0x205, RawCanC207Decoder.Reading.BatteryVoltage(14.8f))
        repo.onDecodedCanFrame(0x205, RawCanC207Decoder.Reading.BatteryVoltage(12.5f))
        repo.onDecodedCanFrame(0x10c, RawCanC207Decoder.Reading.Fuel(100, 0, 66))
        repo.onDecodedCanFrame(0x10c, RawCanC207Decoder.Reading.Fuel(86, 0, 57))
        repo.onDecodedCanFrame(0x006, RawCanC207Decoder.Reading.HighBeamAndPark(false, false))
        repo.onDecodedCanFrame(0x045, RawCanC207Decoder.Reading.DriverControls(false, true, true, true, 0, 0))
        repo.onDecodedCanFrame(0x069, RawCanC207Decoder.Reading.Lights(true, true, false, false))
        repo.onDecodedCanFrame(0x105, RawCanC207Decoder.Reading.Engine(640, 86, 0, 0, 0))
        repo.onDecodedCanFrame(0x003, RawCanC207Decoder.Reading.Steering(-12f, 0f))
        val state = repo.currentState()
        assertEquals(12.5f, state.batteryVoltage.value!!, 0.01f)
        assertEquals(86, state.fuelPercent.value)
        assertEquals(false, state.highBeam.value)
        assertEquals(true, state.lowBeam.value)
        assertEquals(true, state.rightTurn.value)
        assertEquals(86, state.coolantTempC.value)
        assertEquals(-12f, state.steeringAngleDeg.value!!, 0.01f)
        repo.resetVehicleReadings()
        assertEquals(null, repo.currentState().batteryVoltage.value)
    }
}
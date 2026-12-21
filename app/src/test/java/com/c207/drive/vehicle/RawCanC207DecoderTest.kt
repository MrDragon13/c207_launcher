package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RawCanC207DecoderTest {
    private fun bytes(vararg values: Int): ByteArray = values.map { it.toByte() }.toByteArray()

    @Test
    fun decodesSeatbeltsAndHighBeamParkFromW204Refs() {
        // Empty passenger seat (b1=0x17, bit 0x10 set) -> no false passenger alert
        val emptyPass = RawCanC207Decoder.decode(0x375, bytes(0x03, 0x17, 0x35, 0x3f, 0x3f, 0x07, 0x00, 0x00))
            as RawCanC207Decoder.Reading.Seatbelts
        assertTrue(emptyPass.driverAlert)
        assertFalse(emptyPass.passengerAlert)

        // Passenger seated, unbuckled (b1=0x07, b2=0x35) -> passenger alert ON
        val passUnbuckled = RawCanC207Decoder.decode(0x375, bytes(0x03, 0x07, 0x35, 0x3f, 0x3f, 0x07, 0x00, 0x00))
            as RawCanC207Decoder.Reading.Seatbelts
        assertTrue(passUnbuckled.driverAlert)
        assertTrue(passUnbuckled.passengerAlert)

        // Passenger seated, buckled (b1=0x07, b2=0x31) -> passenger alert OFF
        val passBuckled = RawCanC207Decoder.decode(0x375, bytes(0x03, 0x07, 0x31, 0x3f, 0x3f, 0x07, 0x00, 0x00))
            as RawCanC207Decoder.Reading.Seatbelts
        assertTrue(passBuckled.driverAlert)
        assertFalse(passBuckled.passengerAlert)

        val driverBuckled = RawCanC207Decoder.decode(0x375, bytes(0x03, 0x07, 0x34, 0x3f, 0x3f, 0x07, 0x00, 0x00))
            as RawCanC207Decoder.Reading.Seatbelts
        assertFalse(driverBuckled.driverAlert)
        assertTrue(driverBuckled.passengerAlert)

        val highBeam = RawCanC207Decoder.decode(0x006, bytes(0xc3, 0x00, 0x00, 0x62, 0xc0, 0x20, 0x81, 0x01))
            as RawCanC207Decoder.Reading.HighBeamAndPark
        assertTrue(highBeam.highBeam)
        assertFalse(highBeam.parkEngaged)

        val parkOn = RawCanC207Decoder.decode(0x006, bytes(0x83, 0x00, 0x00, 0x62, 0xc2, 0x20, 0x81, 0x01))
            as RawCanC207Decoder.Reading.HighBeamAndPark
        assertFalse(parkOn.highBeam)
        assertTrue(parkOn.parkEngaged)
    }

    @Test
    fun decodesIgnitionSteeringControlsLightsAndDoors() {
        val ign = RawCanC207Decoder.decode(0x001, bytes(0xcc, 0x81, 0x1f, 0xae, 0xaa, 0x03, 0x10, 0xd6))
            as RawCanC207Decoder.Reading.Ignition
        assertEquals(RawCanC207Decoder.IgnitionState.ON, ign.state)

        val crankC4 = RawCanC207Decoder.decode(0x001, bytes(0xc4, 0x81, 0x1f, 0xae, 0xaa, 0x03, 0x10, 0xd6))
            as RawCanC207Decoder.Reading.Ignition
        assertEquals(RawCanC207Decoder.IgnitionState.CRANK, crankC4.state)

        val crankC5 = RawCanC207Decoder.decode(0x001, bytes(0xc5, 0x81, 0x1f, 0xae, 0xaa, 0x03, 0x10, 0xd6))
            as RawCanC207Decoder.Reading.Ignition
        assertEquals(RawCanC207Decoder.IgnitionState.CRANK, crankC5.state)

        val door = RawCanC207Decoder.decode(0x002, bytes(0x01, 0x80, 0xc0, 0x00, 0x0f))
            as RawCanC207Decoder.Reading.DoorSummary
        assertFalse(door.anyOpen)

        val steer = RawCanC207Decoder.decode(0x003, bytes(0x10, 0x18, 0x10, 0x11, 0x04, 0xff, 0x50, 0x62))
            as RawCanC207Decoder.Reading.Steering
        assertEquals(12.0f, steer.angleDeg, 0.01f)
        assertEquals(8.5f, steer.rateDegPerSec, 0.01f)

        val ctrl = RawCanC207Decoder.decode(0x045, bytes(0x40, 0xff, 0x08, 0x00, 0x00, 0x00, 0xd0, 0x25))
            as RawCanC207Decoder.Reading.DriverControls
        assertTrue(ctrl.highBeamMomentary)
        assertFalse(ctrl.leftBlinker)
        assertFalse(ctrl.rightBlinker)

        val lights = RawCanC207Decoder.decode(0x069, bytes(0x4c, 0x44, 0x00, 0x00, 0x00, 0x00, 0xe0, 0x88))
            as RawCanC207Decoder.Reading.Lights
        assertTrue(lights.backlightOn)
        assertTrue(lights.mainLightsOn)
        assertFalse(lights.frontFogOn)
        assertFalse(lights.rearFogOn)

        val hoodOpen = RawCanC207Decoder.decode(0x41e, bytes(0xfd, 0x1f, 0x04, 0x0f, 0xf0, 0x09, 0x00, 0x06))
            as RawCanC207Decoder.Reading.Hood
        assertTrue(hoodOpen.open)
        val hoodClosed = RawCanC207Decoder.decode(0x41e, bytes(0xfd, 0x1f, 0x04, 0x0f, 0x70, 0x09, 0x00, 0x06))
            as RawCanC207Decoder.Reading.Hood
        assertFalse(hoodClosed.open)
    }

    @Test
    fun decodesRealCapturedEngineWithoutPollutingVoltage() {
        val repo = VehicleStateRepository(clockMs = { 1000L })
        val state = repo.onRawCanFrame(0x105, bytes(0x02, 0x77, 0x7e, 0x00, 0x00, 0x8e, 0xa3, 0x15))

        assertEquals(631, state.rpm.value)
        assertEquals(SignalQuality.PROVISIONAL, state.rpm.quality)
        assertEquals(86, state.coolantTempC.value)
        assertEquals(SignalQuality.PROVISIONAL, state.coolantTempC.quality)
        // 0x105.b5 is inversely correlated with RPM (r=-0.738) and must NOT become batteryVoltage.
        assertNull(state.batteryVoltage.value)
    }

    @Test
    fun decodesOutsideTempFuelVoltageDoorAndWheelSpeeds() {
        val repo = VehicleStateRepository(clockMs = { 2000L })
        repo.onRawCanFrame(0x19f, bytes(0x00, 0x00, 0x57, 0xf0, 0x1e, 0x12, 0x6a, 0xcf))
        // 0x10c.b1 = fuel liters (0x39 = 57 L -> ~86%, 0x42 = 66 L -> 100%; 0xFF sentinel ignored).
        assertNull(RawCanC207Decoder.decode(0x10c, bytes(0x00, 0xff, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f)))
        repo.onRawCanFrame(0x10c, bytes(0x00, 0x42, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f))
        // 0x321 is disproved as fuel % (0x55 earlier vs 0x0a on a full 66 L tank).
        assertNull(RawCanC207Decoder.decode(0x321, bytes(0x55, 0x00, 0x0a, 0x00)))
        assertNull(RawCanC207Decoder.decode(0x321, bytes(0x0a, 0x00, 0x0a, 0x00)))
        // 0x388 is disproved as battery voltage (dropped to 0x0f when engine stopped).
        assertNull(RawCanC207Decoder.decode(0x388, bytes(0x08, 0xff, 0x07, 0x30, 0x00, 0x8f, 0x07, 0xff)))
        // 0x205.b1 * 0.1 V is confirmed from 19:01:55 crank capture (0x94 = 14.8 V idle, 0x6f = 11.1 V crank).
        val crankV = RawCanC207Decoder.decode(0x205, bytes(0x00, 0x6f, 0x00, 0x00, 0x3f, 0x00, 0x00, 0x00))
            as RawCanC207Decoder.Reading.BatteryVoltage
        assertEquals(11.1f, crankV.volts, 0.01f)
        assertEquals(0x3f, crankV.chargingStateRaw)
        repo.onRawCanFrame(0x205, bytes(0x00, 0x94, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
        repo.onRawCanFrame(0x02f, bytes(0x00, 0x30, 0x64, 0x3c, 0x04, 0x02, 0x02))
        val state = repo.onRawCanFrame(0x203, bytes(0x00, 0x00, 0x00, 0x00, 0xc0, 0x00, 0xc0, 0x00))

        assertEquals(3.5f, state.outsideTempC.value)
        assertEquals(120699.1f, state.odometerKm.value!!, 0.05f)
        assertEquals(100, state.fuelPercent.value) // 0x10c.b1 = 66 L full tank
        assertEquals(14.8f, state.batteryVoltage.value!!, 0.01f)
        assertEquals(true, state.doorPassenger.value)
        assertEquals(0, state.speedKmh.value)

        val status = VehicleStatus.from(state, 2000L)
        assertTrue(status.hasCarReadings)
        assertEquals(3.5f, status.outsideTempC)
        assertEquals(120699.1f, status.odometerKm!!, 0.05f)
        assertEquals(100, status.fuelPercent)
        assertEquals(14.8f, status.batteryVoltage!!, 0.01f)
        assertEquals(true, status.passengerDoorOpen)
    }

    @Test
    fun provisionalRawCanNeverOverwritesValidOemSignal() {
        val repo = VehicleStateRepository(clockMs = { 5000L })
        repo.onCanReading(CanReading.Dashboard(speedKmh = 12, rpm = 650, outsideTempC = 4.0f))
        repo.onRawCanFrame(0x203, bytes(0x00, 0x00, 0x00, 0x00, 0xc0, 0x00, 0xc0, 0x00))
        val after = repo.onRawCanFrame(0x105, bytes(0x02, 0x77, 0x7e, 0x00, 0x00, 0x8e, 0xa3, 0x15))

        assertEquals(12, after.speedKmh.value)
        assertEquals(SignalQuality.VALID, after.speedKmh.quality)
        assertEquals(650, after.rpm.value)
        assertEquals(SignalQuality.VALID, after.rpm.quality)
        assertEquals(86, after.coolantTempC.value)
        assertEquals(SignalQuality.PROVISIONAL, after.coolantTempC.quality)
    }

    @Test
    fun decodesRawCan1DEnvelopeFromMcuSerialLog() {
        // 0xF2 0x00 0xA1 <len=0x10> 0x1D <b5=0> <b6=0> <id=0x02 0x05> <b9=0 data> <b10=0 std> <dlc=8> <8 bytes> <csum>
        val body = intArrayOf(
            0xF2, 0x00, 0xA1, 0x10, 0x1D,
            0x00, 0x00,
            0x02, 0x05, // CAN ID 0x205 (battery voltage)
            0x00,       // data frame
            0x00,       // standard 11-bit ID
            0x08,       // DLC = 8
            0x00, 0x94, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00 // b1=0x94 -> 14.8 V
        )
        val csum = 0xFF - (body.drop(1).sum() and 0xFF)
        val frame = (body + csum).map { it.toByte() }.toByteArray()
        val parsed = FactoryMcuFrame.rawCan1D(frame)!!
        assertEquals(0x205, parsed.first)
        assertEquals(8, parsed.second.size)

        val decoded = RawCanC207Decoder.decode(parsed.first, parsed.second) as RawCanC207Decoder.Reading.BatteryVoltage
        assertEquals(14.8f, decoded.volts, 0.01f)
    }
}

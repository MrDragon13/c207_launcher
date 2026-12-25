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

        val bodyOpen = RawCanC207Decoder.decode(0x007, bytes(0xf0, 0x09, 0x38, 0x00, 0x3a, 0xd4, 0xaf, 0x7f))
            as RawCanC207Decoder.Reading.BodyStatus
        assertEquals(true, bodyOpen.hoodOpen)
        assertFalse(bodyOpen.rearDefrost)
        assertFalse(bodyOpen.brakeLightsOn)
        val bodyRearBrake = RawCanC207Decoder.decode(0x007, bytes(0xf0, 0x05, 0x7a, 0x00, 0x3a, 0xd4, 0xaf, 0x7f))
            as RawCanC207Decoder.Reading.BodyStatus
        assertEquals(false, bodyRearBrake.hoodOpen)
        assertTrue(bodyRearBrake.rearDefrost)
        assertTrue(bodyRearBrake.brakeLightsOn)
        assertNull(RawCanC207Decoder.decode(0x007, bytes(0xf0, 0x0f, 0x38, 0x00, 0x3f, 0xfc, 0xff, 0x7f)))

        // Seat comfort 0x369 (driver & passenger heat/vent 0..3)
        val seatOff = RawCanC207Decoder.decode(0x369, bytes(0x03, 0xc0)) as RawCanC207Decoder.Reading.SeatComfort
        assertEquals(0, seatOff.driverHeat); assertEquals(0, seatOff.driverVent)
        assertEquals(0, seatOff.passengerHeat); assertEquals(0, seatOff.passengerVent)
        val seatDrvHeat3 = RawCanC207Decoder.decode(0x369, bytes(0x1b, 0xc0)) as RawCanC207Decoder.Reading.SeatComfort
        assertEquals(3, seatDrvHeat3.driverHeat); assertEquals(0, seatDrvHeat3.driverVent)
        val seatDrvVent3 = RawCanC207Decoder.decode(0x369, bytes(0x63, 0xc0)) as RawCanC207Decoder.Reading.SeatComfort
        assertEquals(0, seatDrvVent3.driverHeat); assertEquals(3, seatDrvVent3.driverVent)
        val seatPassHeat3 = RawCanC207Decoder.decode(0x369, bytes(0x03, 0xc3)) as RawCanC207Decoder.Reading.SeatComfort
        assertEquals(3, seatPassHeat3.passengerHeat); assertEquals(0, seatPassHeat3.passengerVent)
        val seatPassVent3 = RawCanC207Decoder.decode(0x369, bytes(0x03, 0xcc)) as RawCanC207Decoder.Reading.SeatComfort
        assertEquals(0, seatPassVent3.passengerHeat); assertEquals(3, seatPassVent3.passengerVent)

        // Climate airflow 0x0bb (7 directions per side + AUTO + MAX Defrost)
        val airGlassAutoMax = RawCanC207Decoder.decode(0x0bb, bytes(0xcc, 0x8c, 0x6f, 0x57, 0x00)) as RawCanC207Decoder.Reading.ClimateAirflow
        assertEquals(0xC, airGlassAutoMax.driverDirCode); assertEquals(0xC, airGlassAutoMax.passengerDirCode)
        assertTrue(airGlassAutoMax.autoOn); assertTrue(airGlassAutoMax.maxDefrost)
        val airFaceFeet = RawCanC207Decoder.decode(0x0bb, bytes(0x88, 0x80, 0x6d, 0x27, 0x00)) as RawCanC207Decoder.Reading.ClimateAirflow
        assertEquals(0x8, airFaceFeet.driverDirCode); assertEquals(0x8, airFaceFeet.passengerDirCode)
        assertFalse(airFaceFeet.autoOn); assertFalse(airFaceFeet.maxDefrost)
        val airAll3 = RawCanC207Decoder.decode(0x0bb, bytes(0x33, 0x80, 0x6d, 0x27, 0x00)) as RawCanC207Decoder.Reading.ClimateAirflow
        assertEquals(0x3, airAll3.driverDirCode); assertEquals(0x3, airAll3.passengerDirCode)
        val asym = RawCanC207Decoder.decode(0x0bb, bytes(0x36, 0x80, 0x6d, 0x27, 0x00)) as RawCanC207Decoder.Reading.ClimateAirflow
        assertEquals(0x3, asym.driverDirCode); assertEquals(0x6, asym.passengerDirCode)

        // Climate ZONE 0x0bc
        assertTrue((RawCanC207Decoder.decode(0x0bc, bytes(0xff, 0xff, 0xff, 0x11, 0x1f, 0x02, 0x2d)) as RawCanC207Decoder.Reading.ClimateZone).zoneSplit)
        assertFalse((RawCanC207Decoder.decode(0x0bc, bytes(0xff, 0xff, 0xff, 0x11, 0x1f, 0x06, 0x2d)) as RawCanC207Decoder.Reading.ClimateZone).zoneSplit)

        // Drive dynamics 0x388 (E vs S/M/A, brake pedal, HOLD)
        val dynE = RawCanC207Decoder.decode(0x388, bytes(0x08, 0xff, 0x07, 0x30, 0x00, 0x8f, 0x07, 0xff)) as RawCanC207Decoder.Reading.DriveDynamics
        assertFalse(dynE.brakePedal); assertTrue(dynE.economyMode); assertFalse(dynE.holdActive)
        val dynSBrake = RawCanC207Decoder.decode(0x388, bytes(0x18, 0xff, 0x03, 0x33, 0xfa, 0x8f, 0x07, 0xff)) as RawCanC207Decoder.Reading.DriveDynamics
        assertTrue(dynSBrake.brakePedal); assertFalse(dynSBrake.economyMode); assertFalse(dynSBrake.holdActive)
        val dynHold = RawCanC207Decoder.decode(0x388, bytes(0x05, 0xff, 0x07, 0x32, 0x7f, 0x8f, 0x17, 0xff)) as RawCanC207Decoder.Reading.DriveDynamics
        assertFalse(dynHold.brakePedal); assertTrue(dynHold.economyMode); assertTrue(dynHold.holdActive)
    }

    @Test
    fun decodesRealCapturedEngineWithoutPollutingVoltage() {
        val repo = VehicleStateRepository(clockMs = { 1000L })
        val state = repo.onRawCanFrame(0x105, bytes(0x02, 0x77, 0x7e, 0x00, 0x00, 0x8e, 0xa3, 0x15))

        assertEquals(631, state.rpm.value)
        assertEquals(SignalQuality.PROVISIONAL, state.rpm.quality)
        // 0x105.b2 is a constant 0x80/0x7F on this C207, not coolant.
        assertNull(state.coolantTempC.value)
        // 0x105.b5 is inversely correlated with RPM (r=-0.738) and must NOT become batteryVoltage.
        assertNull(state.batteryVoltage.value)
    }

    @Test
    fun decodesRealCoolantOilAndParkingLightFrames() {
        val coolant = RawCanC207Decoder.decode(0x231, bytes(0x49, 0x5c, 0xff, 0x04, 0x06, 0xff, 0xff, 0xff))
            as RawCanC207Decoder.Reading.CoolantTemp
        assertEquals(92, coolant.tempC)
        val temps = RawCanC207Decoder.decode(0x355, bytes(0x87, 0x4f, 0x81, 0x81, 0x64, 0x64, 0x01, 0x9a))
            as RawCanC207Decoder.Reading.EngineTemperatures
        assertEquals(89, temps.oilTempC)
        assertEquals(95, temps.coolantSecondaryC)
        assertNull(RawCanC207Decoder.decode(0x355, bytes(0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff)))
        assertEquals(0x04, RawCanC207Decoder.decode(0x04b, bytes(0x04, 0x00, 0x0c, 0x06, 0xff, 0x04))?.let {
            val p = it as RawCanC207Decoder.Reading.ParkingLights
            if (p.leftOnly) 0x04 else 0
        })
        assertTrue((RawCanC207Decoder.decode(0x04b, bytes(0x02, 0x00, 0x0c, 0x06, 0xff, 0x04))
            as RawCanC207Decoder.Reading.ParkingLights).rightOnly)

        var now = 1000L
        val repo = VehicleStateRepository { now }
        repo.onRawCanFrame(0x231, bytes(0x49, 0x5c, 0xff, 0x04, 0x06, 0xff, 0xff, 0xff))
        // 0x231 is secondary (not primary coolant).
        assertEquals(92, repo.currentState().coolantSecondaryC.value)
        // First oil sample is accepted; a single +3 C glitch is rejected; sustained change is accepted.
        repo.onRawCanFrame(0x355, bytes(0x87, 0x4f, 0x81, 0x81, 0x64, 0x64, 0x01, 0x9a))
        assertEquals(89, repo.currentState().oilTempC.value)
        // 0x355.b0 is primary coolant (0x87-40 = 95).
        assertEquals(95, repo.currentState().coolantTempC.value)
        now += 500L
        repo.onRawCanFrame(0x355, bytes(0x87, 0x4f, 0x84, 0x81, 0x64, 0x64, 0x01, 0x9a))
        assertEquals(89, repo.currentState().oilTempC.value)
        repo.onRawCanFrame(0x355, bytes(0x87, 0x4f, 0x81, 0x81, 0x64, 0x64, 0x01, 0x9a))
        assertEquals(89, repo.currentState().oilTempC.value)
        now += 500L
        repeat(2) { repo.onRawCanFrame(0x355, bytes(0x8a, 0x4f, 0x84, 0x81, 0x64, 0x64, 0x01, 0x9a)) }
        assertEquals(92, repo.currentState().oilTempC.value)
        val status = VehicleStatus.from(repo.currentState(), now)
        // Primary coolant now comes from 0x355.b0 (0x8a-40 = 98).
        assertEquals(98, status.coolantTempC)
        assertEquals(92, status.oilTempC)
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
        // 0x388 is NOT battery voltage; it is confirmed as DriveDynamics (E vs S/M/A, brake pedal, HOLD).
        val dynCheck = RawCanC207Decoder.decode(0x388, bytes(0x08, 0xff, 0x07, 0x30, 0x00, 0x8f, 0x07, 0xff))
        assertTrue(dynCheck is RawCanC207Decoder.Reading.DriveDynamics)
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

    @Test fun `fuel liters from 0x10c use explicit 66L tank percent model`() {
        val reading = RawCanC207Decoder.decode(0x10c, bytes(0x00, 0x37, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f)) as RawCanC207Decoder.Reading.Fuel
        assertEquals(55, reading.liters)
        assertEquals(83, reading.percent) // 55/66*100 = 83.33 -> 83 (Xentry showed 55L)
    }

    @Test
    fun provisionalRawCanNeverOverwritesValidOemSignal() {
        val repo = VehicleStateRepository(clockMs = { 5000L })
        repo.onCanReading(CanReading.Dashboard(speedKmh = 12, rpm = 650, outsideTempC = 4.0f))
        repo.onCoolantTemp(91)
        repo.onRawCanFrame(0x203, bytes(0x00, 0x00, 0x00, 0x00, 0xc0, 0x00, 0xc0, 0x00))
        repo.onRawCanFrame(0x231, bytes(0x49, 0x5c, 0xff, 0x04, 0x06, 0xff, 0xff, 0xff))
        val after = repo.onRawCanFrame(0x105, bytes(0x02, 0x77, 0x7e, 0x00, 0x00, 0x8e, 0xa3, 0x15))

        assertEquals(12, after.speedKmh.value)
        assertEquals(SignalQuality.VALID, after.speedKmh.quality)
        assertEquals(650, after.rpm.value)
        assertEquals(SignalQuality.VALID, after.rpm.quality)
        assertEquals(91, after.coolantTempC.value)
        assertEquals(SignalQuality.VALID, after.coolantTempC.quality)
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

        // 0x0204 VIN fragment arrives inside the same 0x1D raw CAN envelope.
        val vinBody = intArrayOf(
            0xF2, 0x00, 0xA1, 0x10, 0x1D,
            0x00, 0x00,
            0x02, 0x04, // CAN ID 0x204 (VIN part 0)
            0x00, 0x00, 0x08,
            0x00, 0x57, 0x44, 0x44, 0x32, 0x30, 0x37, 0x33 // b0=0, "WDD2073"
        )
        val vinCsum = 0xFF - (vinBody.drop(1).sum() and 0xFF)
        val vinFrame = (vinBody + vinCsum).map { it.toByte() }.toByteArray()
        val vinParsed = FactoryMcuFrame.rawCan1D(vinFrame)!!
        assertEquals(0x204, vinParsed.first)
        assertEquals(
            RawCanC207Decoder.Reading.VinFragment(0, "WDD2073"),
            RawCanC207Decoder.decode(vinParsed.first, vinParsed.second)
        )
    }

    @Test
    fun decodesWindowsMirrorsWipersInteriorLightPdcAndSunroof() {
        // Passenger front window 0x004: closed c0 00 vs open 80 76 (position 118)
        assertFalse((RawCanC207Decoder.decode(0x004, bytes(0x01, 0x00, 0xc0, 0x00, 0x0f))
            as RawCanC207Decoder.Reading.WindowPosition).legacyOpen)
        assertTrue((RawCanC207Decoder.decode(0x004, bytes(0x01, 0x00, 0x80, 0x76, 0x0f))
            as RawCanC207Decoder.Reading.WindowPosition).legacyOpen)
        assertEquals(118, (RawCanC207Decoder.decode(0x004, bytes(0x01, 0x00, 0x80, 0x76, 0x0f))
            as RawCanC207Decoder.Reading.WindowPosition).position)
        // Passenger rear window 0x010e: closed 80 00 vs open a1 54 / a2 0e
        assertFalse((RawCanC207Decoder.decode(0x010e, bytes(0x00, 0x80, 0x00, 0x00))
            as RawCanC207Decoder.Reading.WindowPosition).legacyOpen)
        assertTrue((RawCanC207Decoder.decode(0x010e, bytes(0x00, 0xa1, 0x54, 0x00))
            as RawCanC207Decoder.Reading.WindowPosition).legacyOpen)
        assertEquals(340, (RawCanC207Decoder.decode(0x010e, bytes(0x00, 0xa1, 0x54, 0x00))
            as RawCanC207Decoder.Reading.WindowPosition).position)
        assertEquals(526, (RawCanC207Decoder.decode(0x010e, bytes(0x00, 0xa2, 0x0e, 0x00))
            as RawCanC207Decoder.Reading.WindowPosition).position)
        // Driver rear window 0x010d: closed c0 00 vs open a0 e1 (position 225)
        assertFalse((RawCanC207Decoder.decode(0x010d, bytes(0x00, 0xc0, 0x00, 0x02))
            as RawCanC207Decoder.Reading.WindowPosition).legacyOpen)
        assertTrue((RawCanC207Decoder.decode(0x010d, bytes(0x00, 0xa0, 0xe1, 0x00))
            as RawCanC207Decoder.Reading.WindowPosition).legacyOpen)
        assertEquals(225, (RawCanC207Decoder.decode(0x010d, bytes(0x00, 0xa0, 0xe1, 0x00))
            as RawCanC207Decoder.Reading.WindowPosition).position)
        // Mirrors in 0x03d1
        val drvClosed = RawCanC207Decoder.decode(0x03d1, bytes(0xc9, 0x08, 0x00, 0x00))
            as RawCanC207Decoder.Reading.MirrorsFolded
        assertFalse(drvClosed.folded)
        val drvFolded = RawCanC207Decoder.decode(0x03d1, bytes(0xc9, 0x04, 0x00, 0x00))
            as RawCanC207Decoder.Reading.MirrorsFolded
        assertTrue(drvFolded.folded)
        // 0x002 driver front legacy flag (b3 > 1) and position
        assertTrue((RawCanC207Decoder.decode(0x002, bytes(0x01, 0x80, 0x80, 0x77, 0x0f))
            as RawCanC207Decoder.Reading.DoorSummary).driverFrontWindowLegacyOpen)
        assertFalse((RawCanC207Decoder.decode(0x002, bytes(0x01, 0x80, 0x80, 0x01, 0x0f))
            as RawCanC207Decoder.Reading.DoorSummary).driverFrontWindowLegacyOpen)
        // Interior light 0x031f: b7 >= 0x08 = bright/lit, low PWM pulses are not "on"
        val interiorOn = RawCanC207Decoder.decode(0x031f, bytes(0x2e, 0x03, 0x00, 0x36, 0xff, 0xfe, 0x0d, 0x0e))
            as RawCanC207Decoder.Reading.InteriorLight
        assertTrue(interiorOn.on)
        assertEquals(0x0e, interiorOn.level)
        val interiorLow = RawCanC207Decoder.decode(0x031f, bytes(0x2e, 0x03, 0x00, 0x36, 0xff, 0xfe, 0x0d, 0x02))
            as RawCanC207Decoder.Reading.InteriorLight
        assertFalse(interiorLow.on)
        assertNull(RawCanC207Decoder.decode(0x031f, bytes(0x00, 0x00, 0xff, 0xfe, 0xff, 0xfe, 0x00, 0xe0)))
        // PDC 0x02ee levels (nibble - 2), R baseline and extremes
        val pdcR = RawCanC207Decoder.decode(0x02ee, bytes(0x0c, 0x78, 0x05, 0x22, 0x00, 0x04, 0x22, 0x00))
            as RawCanC207Decoder.Reading.ParkingSensors
        assertFalse(pdcR.pdcOff); assertEquals(0, pdcR.rearRight); assertEquals(0, pdcR.rearLeft)
        assertEquals(0, pdcR.frontRight); assertEquals(0, pdcR.frontLeft)
        val pdcMax = RawCanC207Decoder.decode(0x02ee, bytes(0x0c, 0x79, 0x05, 0x22, 0x00, 0x04, 0x69, 0x0f))
            as RawCanC207Decoder.Reading.ParkingSensors
        assertEquals(4, pdcMax.rearRight); assertEquals(7, pdcMax.rearLeft)
        val pdcFront3 = RawCanC207Decoder.decode(0x02ee, bytes(0x0c, 0x79, 0x05, 0x55, 0x0b, 0x04, 0x00, 0x00))
            as RawCanC207Decoder.Reading.ParkingSensors
        assertEquals(3, pdcFront3.frontRight); assertEquals(3, pdcFront3.frontLeft)
        // Real 2026-12-23 14:44:30 odd frame (b3=0x92 b4=0xF0): not a self-test, coherent sequence -> decode by nibbles.
        val odd92f0 = RawCanC207Decoder.decode(0x02ee, bytes(0x0c, 0x79, 0x05, 0x92, 0xf0, 0x04, 0x00, 0x00))
            as RawCanC207Decoder.Reading.ParkingSensors
        assertFalse(odd92f0.pdcOff)
        assertEquals(7, odd92f0.frontRight)  // b3 high nibble 0x9 -> 7
        assertEquals(0, odd92f0.frontLeft)   // b3 low nibble 0x2  -> 0
        assertNull(odd92f0.rearRight)        // b6 0x00 inactive
        assertNull(odd92f0.rearLeft)
        // True MCU self-test frame stays null (evidence-backed guard only).
        assertNull(RawCanC207Decoder.decode(0x02ee, bytes(0x0c, 0x78, 0x05, 0x99, 0x00, 0x04, 0x99, 0x00)))
        val pdcOff = RawCanC207Decoder.decode(0x02ee, bytes(0x8c, 0x7a, 0x05, 0x00, 0x00, 0x04, 0x00, 0x00))
            as RawCanC207Decoder.Reading.ParkingSensors
        assertTrue(pdcOff.pdcOff); assertNull(pdcOff.frontLeft)
        // Sunroof 0x034d: 0 closed, 1 open, 2 vent
        assertEquals(1, (RawCanC207Decoder.decode(0x034d, bytes(0x01, 0x00)) as RawCanC207Decoder.Reading.Sunroof).state)
        assertEquals(2, (RawCanC207Decoder.decode(0x034d, bytes(0x02, 0x00)) as RawCanC207Decoder.Reading.Sunroof).state)
        assertEquals(0, (RawCanC207Decoder.decode(0x034d, bytes(0x00, 0x00)) as RawCanC207Decoder.Reading.Sunroof).state)
        // Wipers + LIM in 0x045 (b6 low nibble codes 0,1,2,5,6 -> stages 0..4)
        val ctrlWiperLim = RawCanC207Decoder.decode(0x045, bytes(0x40, 0xff, 0x00, 0x00, 0x00, 0x00, 0x35, 0x00))
            as RawCanC207Decoder.Reading.DriverControls
        assertTrue(ctrlWiperLim.limActive); assertEquals(3, ctrlWiperLim.wiperStage)
        val ctrlOff = RawCanC207Decoder.decode(0x045, bytes(0x00, 0xff, 0x00, 0x00, 0x00, 0x00, 0x70, 0x00))
            as RawCanC207Decoder.Reading.DriverControls
        assertFalse(ctrlOff.limActive); assertEquals(0, ctrlOff.wiperStage)
        // ECO Start/Stop in 0x388.b3 & 0x40; auto high beam in 0x069.b1 & 0x08
        val dynEco = RawCanC207Decoder.decode(0x388, bytes(0x08, 0xff, 0x07, 0x70, 0x00, 0x8f, 0x07, 0xff))
            as RawCanC207Decoder.Reading.DriveDynamics
        assertTrue(dynEco.ecoStartStop)
        val lightsAhb = RawCanC207Decoder.decode(0x069, bytes(0x4c, 0x4c, 0x00, 0x00, 0x00, 0x00, 0xe0, 0x88))
            as RawCanC207Decoder.Reading.Lights
        assertTrue(lightsAhb.autoHighBeam)
    }

    @Test fun decodesGearboxTempFrom0355b1() {
        fun temps(vararg v: Int) = RawCanC207Decoder.decode(0x355, bytes(*v)) as RawCanC207Decoder.Reading.EngineTemperatures
        val a = temps(0x85, 0x5f, 0x81, 0x81, 0x64, 0x64, 0x01, 0x6a)
        assertEquals(89, a.oilTempC); assertEquals(93, a.coolantSecondaryC); assertEquals(55, a.gearboxTempC)
        val b = temps(0x85, 0xff, 0x81, 0x81, 0x64, 0x64, 0x01, 0x6a)
        assertNull(b.gearboxTempC); assertEquals(89, b.oilTempC)
        val c = temps(0xff, 0xfe, 0x81, 0x81, 0x64, 0x64, 0x01, 0x6a)
        assertNull(c.gearboxTempC); assertNull(c.coolantSecondaryC); assertEquals(89, c.oilTempC)
        val d = temps(0xff, 0x00, 0x81, 0x81, 0x64, 0x64, 0x01, 0x6a)
        assertEquals(-40, d.gearboxTempC)
        assertNull(RawCanC207Decoder.decode(0x355, bytes(0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff)))
    }

    @Test fun decodesFanAutoAndLevelFrom00bb() {
        fun air(vararg v: Int) = RawCanC207Decoder.decode(0x0bb, bytes(*v)) as RawCanC207Decoder.Reading.ClimateAirflow
        val a = air(0xff, 0x8c, 0x6d, 0x37, 0x00)
        assertTrue(a.autoOn); assertEquals(true, a.fanAuto); assertEquals(3, a.fanLevel); assertFalse(a.maxDefrost)
        val b = air(0xff, 0x0c, 0x6d, 0x27, 0x00)
        assertTrue(b.autoOn); assertEquals(false, b.fanAuto); assertEquals(2, b.fanLevel)
        val c = air(0xff, 0x8c, 0x6d, 0x07, 0x00)
        assertEquals(true, c.fanAuto); assertNull(c.fanLevel)
        val d = air(0xff, 0x8c, 0x6d, 0x67, 0x00)
        assertNull(d.fanLevel)
        val e = air(0xff, 0x9c, 0x6d, 0x07, 0x00)
        assertEquals(true, e.fanAuto)
        val f = air(0xff, 0x8c, 0x6c, 0x27, 0x00)
        assertFalse(f.maxDefrost)
    }

    @Test fun decodesWindowPositionsAndMirrors() {
        fun pos(id: Int, vararg v: Int) = RawCanC207Decoder.decode(id, bytes(*v)) as RawCanC207Decoder.Reading.WindowPosition
        val d47 = RawCanC207Decoder.decode(0x002, bytes(0x02, 0x80, 0xa0, 0x2f, 0x4f)) as RawCanC207Decoder.Reading.DoorSummary
        assertEquals(47, d47.driverFrontWindowPosition)
        assertTrue(d47.driverFrontWindowFrameValid)
        assertTrue(d47.driverFrontWindowLegacyOpen)
        val d323 = RawCanC207Decoder.decode(0x002, bytes(0x01, 0x80, 0x81, 0x43, 0x4f)) as RawCanC207Decoder.Reading.DoorSummary
        assertEquals(323, d323.driverFrontWindowPosition)
        val d238 = RawCanC207Decoder.decode(0x002, bytes(0x01, 0x80, 0x80, 0xee, 0x0f)) as RawCanC207Decoder.Reading.DoorSummary
        assertEquals(238, d238.driverFrontWindowPosition)
        val dSent = RawCanC207Decoder.decode(0x002, bytes(0x01, 0x80, 0x8f, 0xfc, 0x4f)) as RawCanC207Decoder.Reading.DoorSummary
        assertNull(dSent.driverFrontWindowPosition)
        assertFalse(dSent.driverFrontWindowFrameValid)

        assertEquals(0, pos(0x004, 0x01, 0x00, 0xc0, 0x00, 0x0f).position)
        assertFalse(pos(0x004, 0x01, 0x00, 0xc0, 0x00, 0x0f).legacyOpen)
        assertEquals(46, pos(0x004, 0x02, 0x00, 0xa0, 0x2e, 0x4f).position)
        assertTrue(pos(0x004, 0x02, 0x00, 0xa0, 0x2e, 0x4f).legacyOpen)
        assertEquals(380, pos(0x004, 0x01, 0x00, 0x81, 0x7c, 0x4f).position)
        assertFalse(pos(0x004, 0x01, 0x00, 0x8f, 0xfc, 0x4f).frameValid)

        assertEquals(0, pos(0x010d, 0x00, 0xc0, 0x00, 0x42).position)
        assertEquals(61, pos(0x010d, 0x00, 0xa0, 0x3d, 0x40).position)
        assertEquals(60, pos(0x010d, 0x00, 0xa0, 0x3c, 0x40).position)
        assertEquals(468, pos(0x010d, 0x00, 0xa1, 0xd4, 0x40).position)
        assertFalse(pos(0x010d, 0x00, 0x8f, 0xff, 0x40).frameValid)
        assertEquals(63, pos(0x010e, 0x00, 0xa0, 0x3f, 0x40).position)
        assertEquals(517, pos(0x010e, 0x00, 0xa2, 0x05, 0x40).position)
        assertFalse(pos(0x010e, 0x00, 0x8f, 0xff, 0x40).frameValid)

        val mirrors = RawCanC207Decoder.decode(0x03d1, bytes(0xc9, 0x08, 0x00, 0x00)) as RawCanC207Decoder.Reading.MirrorsFolded
        assertFalse(mirrors.folded)
        val folded = RawCanC207Decoder.decode(0x03d1, bytes(0xc9, 0x04, 0x00, 0x00)) as RawCanC207Decoder.Reading.MirrorsFolded
        assertTrue(folded.folded)
    }

    @Test fun decodesModeButtonPulses() {
        assertFalse((RawCanC207Decoder.decode(0x03fc, bytes(0xcc, 0x0f)) as RawCanC207Decoder.Reading.ModeButton).pressed)
        assertTrue((RawCanC207Decoder.decode(0x03fc, bytes(0xec, 0x0f)) as RawCanC207Decoder.Reading.ModeButton).pressed)
    }

    @Test fun decodesDoorFlagsFrom002f() {
        fun flags(vararg v: Int) = RawCanC207Decoder.decode(0x02f, bytes(*v)) as RawCanC207Decoder.Reading.DoorFlags
        val drv = flags(0x00, 0x30, 0x64, 0x3c, 0x04, 0x01, 0x01)
        assertTrue(drv.driverOpen); assertFalse(drv.passengerOpen)
        val pass = flags(0x00, 0x30, 0x64, 0x3c, 0x04, 0x02, 0x02)
        assertFalse(pass.driverOpen); assertTrue(pass.passengerOpen)
        val closed = flags(0x00, 0x30, 0x64, 0x3c, 0x04, 0x00, 0x00)
        assertFalse(closed.driverOpen); assertFalse(closed.passengerOpen)
        val b530 = flags(0x00, 0x30, 0x64, 0x3c, 0x04, 0x30, 0x00)
        assertFalse(b530.driverOpen); assertFalse(b530.passengerOpen)
        val b504 = flags(0x00, 0x30, 0x64, 0x3c, 0x00, 0x04, 0x00)
        assertFalse(b504.driverOpen); assertFalse(b504.passengerOpen)
    }

    @Test fun decodesCentralLockPulsesFrom012dAnd0002() {
        assertEquals(
            RawCanC207Decoder.CentralLockCommand.LOCK,
            (RawCanC207Decoder.decode(0x012d, bytes(0x01, 0x07, 0x20, 0xaa, 0xf0, 0x25, 0xb7, 0x7c)) as RawCanC207Decoder.Reading.CentralLockPulse).command
        )
        assertEquals(
            RawCanC207Decoder.CentralLockCommand.LOCK,
            (RawCanC207Decoder.decode(0x012d, bytes(0x01, 0x07, 0x20, 0x00, 0xf0, 0x25, 0xb7, 0x7c)) as RawCanC207Decoder.Reading.CentralLockPulse).command
        )
        assertEquals(
            RawCanC207Decoder.CentralLockCommand.UNLOCK,
            (RawCanC207Decoder.decode(0x012d, bytes(0x01, 0x07, 0x50, 0x55, 0xf0, 0x25, 0xb7, 0x7c)) as RawCanC207Decoder.Reading.CentralLockPulse).command
        )
        assertNull(RawCanC207Decoder.decode(0x012d, bytes(0x01, 0x0f, 0x00, 0x00, 0xf0, 0x25, 0xb7, 0x7c)))
        val lock2 = RawCanC207Decoder.decode(0x002, bytes(0x21, 0x80, 0xc0, 0x00, 0x0f)) as RawCanC207Decoder.Reading.DoorSummary
        assertEquals(RawCanC207Decoder.CentralLockCommand.LOCK, lock2.lockCommand)
        assertFalse(lock2.anyOpen)
        val unlock2 = RawCanC207Decoder.decode(0x002, bytes(0x11, 0x80, 0xc0, 0x00, 0x0f)) as RawCanC207Decoder.Reading.DoorSummary
        assertEquals(RawCanC207Decoder.CentralLockCommand.UNLOCK, unlock2.lockCommand)
        val base = RawCanC207Decoder.decode(0x002, bytes(0x01, 0x80, 0xc0, 0x00, 0x0f)) as RawCanC207Decoder.Reading.DoorSummary
        assertNull(base.lockCommand)
        val door = RawCanC207Decoder.decode(0x002, bytes(0x02, 0x80, 0xc0, 0x00, 0x0f)) as RawCanC207Decoder.Reading.DoorSummary
        assertTrue(door.anyOpen)
        assertNull(door.lockCommand)
    }

    @Test
    fun driverRearWindowFromDirectPosition() {
        val repo = VehicleStateRepository(clockMs = { 7000L })
        // Front closed via 0x002 position 0; rear open directly via 0x010d position 225.
        repo.onRawCanFrame(0x002, bytes(0x01, 0x80, 0xc0, 0x00, 0x0f))
        var state = repo.onRawCanFrame(0x010d, bytes(0x00, 0xa0, 0xe1, 0x00))
        assertEquals(false, state.windowDriverFront.value)
        assertEquals(true, state.windowDriverRear.value)
        // Front opens via 0x002 position 323; rear stays independently known.
        state = repo.onRawCanFrame(0x002, bytes(0x01, 0x80, 0x81, 0x43, 0x4f))
        assertEquals(true, state.windowDriverFront.value)
        assertEquals(true, state.windowDriverRear.value)
        // Rear closes directly; front is untouched.
        state = repo.onRawCanFrame(0x010d, bytes(0x00, 0xc0, 0x00, 0x02))
        assertEquals(true, state.windowDriverFront.value)
        assertEquals(false, state.windowDriverRear.value)
        // Passenger windows + mirrors + status mapping
        repo.onRawCanFrame(0x004, bytes(0x01, 0x00, 0x80, 0x76, 0x0f))
        repo.onRawCanFrame(0x010e, bytes(0x00, 0xa2, 0x0e, 0x00))
        repo.onRawCanFrame(0x03d1, bytes(0xc9, 0x04, 0x00, 0x00))
        state = repo.onRawCanFrame(0x031f, bytes(0x2e, 0x03, 0x00, 0x36, 0xff, 0xfe, 0x0d, 0x0e))
        assertEquals(true, state.windowPassengerFront.value)
        assertEquals(true, state.windowPassengerRear.value)
        assertEquals(true, state.mirrorsFolded.value)
        assertEquals(true, state.interiorLightOn.value)
        val status = VehicleStatus.from(state, 7000L)
        assertEquals(true, status.windowPassengerFrontOpen)
        assertEquals(true, status.mirrorsFolded)
        assertEquals(true, status.interiorLightOn)
    }

    @Test
    fun decodesClimateSetpointsBrakePedalAndGearFromCan1() {
        val cl20 = RawCanC207Decoder.decode(0x020b, bytes(0x5a, 0x5a, 0xff, 0xff, 0x03, 0x00, 0xff))
            as RawCanC207Decoder.Reading.ClimateTempSetpoints
        assertEquals(20.0f, cl20.driverTempC, 0.01f)
        assertEquals(20.0f, cl20.passengerTempC, 0.01f)
        assertTrue(cl20.autoOn)
        assertFalse(cl20.maxDefrost)

        val clSplitManual = RawCanC207Decoder.decode(0x020b, bytes(0x5a, 0x6e, 0xff, 0xff, 0x00, 0x00, 0xff))
            as RawCanC207Decoder.Reading.ClimateTempSetpoints
        assertEquals(20.0f, clSplitManual.driverTempC, 0.01f)
        assertEquals(22.0f, clSplitManual.passengerTempC, 0.01f)
        assertFalse(clSplitManual.autoOn)
        assertFalse(clSplitManual.maxDefrost)

        val clAutoMax = RawCanC207Decoder.decode(0x020b, bytes(0x5a, 0x6e, 0xff, 0xff, 0x07, 0x00, 0xff))
            as RawCanC207Decoder.Reading.ClimateTempSetpoints
        assertTrue(clAutoMax.autoOn)
        assertTrue(clAutoMax.maxDefrost)

        val brakeOn = RawCanC207Decoder.decode(0x041f, bytes(0xfd, 0x20, 0x04, 0x0f, 0x20, 0x90, 0x01, 0x06))
            as RawCanC207Decoder.Reading.BrakePedalCan1
        assertTrue(brakeOn.pressed)
        val brakeOff = RawCanC207Decoder.decode(0x041f, bytes(0xfd, 0x20, 0x04, 0x0f, 0x20, 0x10, 0x01, 0x06))
            as RawCanC207Decoder.Reading.BrakePedalCan1
        assertFalse(brakeOff.pressed)

        val repo = VehicleStateRepository(clockMs = { 3000L })
        repo.onRawCanFrame(0x020b, bytes(0x5a, 0x6e, 0xff, 0xff, 0x03, 0x00, 0xff))
        var state = repo.onRawCanFrame(0x041f, bytes(0xfd, 0x20, 0x04, 0x0f, 0x20, 0x90, 0x01, 0x06))
        assertEquals(20.0f, state.climateTempDriverC.value!!, 0.01f)
        assertEquals(22.0f, state.climateTempPassengerC.value!!, 0.01f)
        assertEquals(true, state.climateAutoCan1.value)
        assertEquals(true, state.brakePedalCan1.value)
        // Brake pedal also comes from 0x0388 (10 Hz) and 0x001; a lower-rate source must be able to update it.
        state = repo.onRawCanFrame(0x0388, bytes(0x08, 0xff, 0x07, 0x30, 0x00, 0x8f, 0x07, 0xff))
        assertEquals(false, state.brakePedalCan1.value)

        // 0x010c.b0 gear: D 21, R 49, P 00, P+brake 01; gear is provisional until confirmed.
        state = repo.onRawCanFrame(0x10c, bytes(0x21, 0x42, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f))
        assertEquals("D", state.gearFromCan1.value)
        assertEquals(SignalQuality.PROVISIONAL, state.gearFromCan1.quality)
        state = repo.onRawCanFrame(0x10c, bytes(0x49, 0x42, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f))
        assertEquals("R", state.gearFromCan1.value)
        state = repo.onRawCanFrame(0x10c, bytes(0x00, 0x42, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f))
        assertEquals("P", state.gearFromCan1.value)
        val pBrake = RawCanC207Decoder.decode(0x10c, bytes(0x01, 0x42, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f))
            as RawCanC207Decoder.Reading.Fuel
        assertEquals("P", pBrake.gear)
        assertTrue(pBrake.brakePressed)
        state = repo.onRawCanFrame(0x10c, bytes(0x01, 0x42, 0xff, 0x07, 0x01, 0xc8, 0x03, 0x7f))
        assertEquals("P", state.gearFromCan1.value)

        val status = VehicleStatus.from(state, 3000L)
        assertEquals(20.0f, status.climateTempDriverC!!, 0.01f)
        assertEquals(22.0f, status.climateTempPassengerC!!, 0.01f)
        assertEquals(true, status.climateAutoCan1)
        assertEquals(false, status.brakePedalCan1)
        assertEquals("P", status.gearFromCan1)
    }

    @Test
    fun hoodFromCan0007KeepsPriorityOverMcuOpeningsAndClearsOnRealClose() {
        fun mcu12(flags: Int): ByteArray {
            val body = intArrayOf(0xF2, 0x00, 0xA1, 0x02, 0x12, flags)
            val csum = 0xFF - (body.drop(1).sum() and 0xFF)
            return (body + csum).map { it.toByte() }.toByteArray()
        }
        val repo = VehicleStateRepository(clockMs = { 9000L })
        var state = repo.onRawCanFrame(0x007, bytes(0xf0, 0x09, 0x38, 0x00, 0x3a, 0xd4, 0xaf, 0x7f))
        assertEquals(true, state.hood.value)
        assertEquals(SignalQuality.VALID, state.hood.quality)
        // MCU 0x12 does not carry the hood on C207; its "closed" must not overwrite CAN 0x0007.
        state = repo.onRawCanBytes(mcu12(0x00))
        assertEquals(true, state.hood.value)
        assertEquals(SignalQuality.VALID, state.hood.quality)
        assertEquals(false, state.trunk.value)
        assertEquals(false, state.doorDriver.value)
        // Real 0x0007 closed frame clears the state.
        state = repo.onRawCanFrame(0x007, bytes(0xf0, 0x05, 0x7a, 0x00, 0x3a, 0xd4, 0xaf, 0x7f))
        assertEquals(false, state.hood.value)
        assertEquals(SignalQuality.VALID, state.hood.quality)
    }

    @Test
    fun parkingSensorsClearOnNullByteAndPdcOff() {
        val repo = VehicleStateRepository(clockMs = { 8000L })
        var state = repo.onRawCanFrame(0x02ee, bytes(0x0c, 0x78, 0x05, 0x22, 0x00, 0x04, 0x69, 0x0f))
        assertEquals(7, state.pdcRearLeft.value)
        assertEquals(4, state.pdcRearRight.value)
        // R -> P/D: rear nibbles become 0x00 (inactive) -> levels must clear, not linger.
        state = repo.onRawCanFrame(0x02ee, bytes(0x0c, 0x78, 0x05, 0x00, 0x00, 0x04, 0x00, 0x00))
        assertNull(state.pdcRearLeft.value)
        assertNull(state.pdcRearRight.value)
        assertNull(VehicleStatus.from(state, 8000L).pdcRearLeft)
        // Obstacle again, then PDC OFF (b0 & 0x80) -> all levels clear.
        state = repo.onRawCanFrame(0x02ee, bytes(0x0c, 0x78, 0x05, 0x22, 0x00, 0x04, 0x69, 0x0f))
        assertEquals(7, state.pdcRearLeft.value)
        state = repo.onRawCanFrame(0x02ee, bytes(0x8c, 0x7a, 0x05, 0x00, 0x00, 0x04, 0x00, 0x00))
        assertEquals(true, state.pdcOff.value)
        assertNull(state.pdcFrontLeft.value)
        assertNull(state.pdcFrontRight.value)
        assertNull(state.pdcRearLeft.value)
        assertNull(state.pdcRearRight.value)
    }

    @Test
    fun decodesMultiplexedVinFragmentsAndKeepsFullVinOutOfState() {
        // Real capture payloads (2026-12-21): b0 selects the 7+7+3 character chunk, 0xFF pads part 2.
        val part0 = RawCanC207Decoder.decode(0x204, bytes(0x00, 0x57, 0x44, 0x44, 0x32, 0x30, 0x37, 0x33))
        val part1 = RawCanC207Decoder.decode(0x204, bytes(0x01, 0x35, 0x35, 0x31, 0x46, 0x32, 0x33, 0x37))
        val part2 = RawCanC207Decoder.decode(0x204, bytes(0x02, 0x34, 0x32, 0x36, 0xff, 0xff, 0xff, 0xff))
        assertEquals(RawCanC207Decoder.Reading.VinFragment(0, "WDD2073"), part0)
        assertEquals(RawCanC207Decoder.Reading.VinFragment(1, "551F237"), part1)
        assertEquals(RawCanC207Decoder.Reading.VinFragment(2, "426"), part2)
        assertNull(RawCanC207Decoder.decode(0x204, bytes(0x03, 0x57, 0x44, 0x44, 0x32, 0x30, 0x37, 0x33)))
        assertNull(RawCanC207Decoder.decode(0x204, bytes(0x00, 0x57, 0x44)))
        assertNull(RawCanC207Decoder.decode(0x204, bytes(0x02, 0x34, 0x32, 0xff, 0xff, 0xff, 0xff, 0xff)))

        val repo = VehicleStateRepository(clockMs = { 11_000L })
        var state = repo.onRawCanFrame(0x204, bytes(0x02, 0x34, 0x32, 0x36, 0xff, 0xff, 0xff, 0xff))
        assertNull(state.vinMasked.value)
        state = repo.onRawCanFrame(0x204, bytes(0x00, 0x57, 0x44, 0x44, 0x32, 0x30, 0x37, 0x33))
        assertNull(state.vinMasked.value)
        state = repo.onRawCanFrame(0x204, bytes(0x01, 0x35, 0x35, 0x31, 0x46, 0x32, 0x33, 0x37))
        assertEquals("WDD…237426", state.vinMasked.value)
        assertEquals(SignalQuality.VALID, state.vinMasked.quality)
        assertEquals(true, state.vinMatchesHistory.value)
        assertEquals(SignalQuality.VALID, state.vinMatchesHistory.quality)
        // The full 17-character VIN must never be stored in UI state.
        val asText = state.toString()
        assertTrue(asText.contains("WDD…237426"))
        assertFalse(asText.contains("WDD2073" + "551F237" + "426"))
        assertEquals("WDD…237426", state.vinMasked.value)

        // A different valid VIN is still masked (first 3 + last 6) and flagged as not matching history.
        val other = VehicleStateRepository(clockMs = { 12_000L })
        other.onRawCanFrame(0x204, bytes(0x00, 0x57, 0x44, 0x42, 0x31, 0x32, 0x33, 0x34))
        other.onRawCanFrame(0x204, bytes(0x01, 0x35, 0x36, 0x37, 0x38, 0x39, 0x30, 0x31))
        val mismatch = other.onRawCanFrame(0x204, bytes(0x02, 0x32, 0x33, 0x34, 0xff, 0xff, 0xff, 0xff))
        assertEquals("WDB…901234", mismatch.vinMasked.value)
        assertEquals(false, mismatch.vinMatchesHistory.value)
    }

    @Test fun `lock variant with b2 A0 is surfaced as unknown instead of being dropped`() {
        val payload = byteArrayOf(0x01, 0x62, 0xA0.toByte(), 0xAA.toByte(), 0xF0.toByte(), 0x25, 0xB7.toByte(), 0x7C)
        val reading = RawCanC207Decoder.decode(0x12d, payload)
        assertEquals(RawCanC207Decoder.Reading.LockFrameUnknown("0162a0aaf025b77c"), reading)
    }
}

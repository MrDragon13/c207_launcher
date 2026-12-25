package com.c207.drive.vehicle

import com.c207.drive.core.model.SignalQuality
import org.junit.Assert.*
import org.junit.Test

class FactoryDashboardTest {
    @org.junit.Test
    fun `epoch source timing comes from logcat line`() {
        org.junit.Assert.assertEquals(1797838863123L, McuLogObserver.sourceTimestampMs("1797838863.123 3147 3150 D SerialPortData: receiveData: 0xf2"))
        org.junit.Assert.assertNull(McuLogObserver.sourceTimestampMs("D/SerialPortData: receiveData: 0xf2"))
    }
    @Test
    fun factoryOpeningBitsAreIndependentAndCloseAgain() {
        fun frame(bits: Int) = byteArrayOf(0xf2.toByte(), 0, 0xa1.toByte(), 2, 0x12, bits.toByte(), (0x4a-bits).toByte())
        val repo = VehicleStateRepository { 1000L }
        val open = VehicleStatus.from(repo.onCanReading(CanReading.Raw(frame(0x1c))))
        assertEquals(true, open.driverDoorOpen)
        assertEquals(false, open.passengerDoorOpen)
        assertEquals(true, open.hoodOpen)
        assertEquals(true, open.trunkOpen)
        assertEquals(SignalQuality.PROVISIONAL, repo.currentState().trunk.quality)
        val closed = VehicleStatus.from(repo.onCanReading(CanReading.Raw(frame(0x20))))
        assertEquals(false, closed.driverDoorOpen)
        assertEquals(true, closed.passengerDoorOpen)
        assertEquals(false, closed.hoodOpen)
        assertEquals(false, closed.trunkOpen)
    }

    @Test
    fun liveDriverDoorFramesAreValidatedAndRetained() {
        val open = McuLogObserver.parseReceived("D/SerialPortData( 3147): receiveData: 0xf2 0x00 0xa1 0x02 0x12 0x10 0x3a")!!
        val closed = McuLogObserver.parseReceived("D/SerialPortData( 3147): receiveData: 0xf2 0x00 0xa1 0x02 0x12 0x00 0x4a")!!
        assertEquals(true, FactoryMcuFrame.driverDoor(open))
        assertEquals(false, FactoryMcuFrame.driverDoor(closed))
        assertNull(McuLogObserver.parseReceived("D/SerialPortData: receiveData: 0xf2 0x00 0xa1 0x02 0x12 0x00 0x00"))
        assertNull(McuLogObserver.parseReceived("D/SerialPortData: sendData: 0xf2 0x00 0xa1 0x02 0x12 0x10 0x3a"))
        val repo = VehicleStateRepository { 1000L }
        repo.onCanReading(CanReading.Raw(open))
        assertEquals(true, VehicleStatus.from(repo.currentState()).driverDoorOpen)
        repo.onCanReading(CanReading.Raw(closed))
        assertEquals(false, VehicleStatus.from(repo.currentState()).driverDoorOpen)
    }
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

    @Test
    fun capturedGearFramesAndTypedFieldsUseOemMapping() {
        fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()
        var now = 1000L
        val repo = VehicleStateRepository { now }
        assertNull(repo.currentState().gearLabel.value)
        val neutral = hex("F2 00 A1 03 10 09 02 40")
        val park = hex("F2 00 A1 03 10 09 00 42")
        val reverse = hex("F2 00 A1 03 10 09 06 3C")
        repo.onCanReading(CanReading.Raw(neutral))
        assertEquals("N", repo.currentState().gearLabel.value)
        assertEquals(true, repo.currentState().lights.value)
        assertEquals(com.c207.drive.core.model.SignalQuality.UNVERIFIED, repo.currentState().parkGear.quality)
        repo.onCanReading(CanReading.Raw(park))
        assertEquals("P", repo.currentState().gearLabel.value)
        repo.onCanReading(CanReading.Raw(reverse))
        assertEquals("R", repo.currentState().gearLabel.value)
        repo.onCanReading(CanReading.Gear(2))
        assertEquals("D", repo.currentState().gearLabel.value)
        repo.onCanReading(CanReading.Gear(8))
        assertEquals("D", repo.currentState().gearLabel.value)
        neutral[6] = 0  // corrupted checksum cannot change the gear
        repo.onCanReading(CanReading.Raw(neutral))
        assertEquals("D", repo.currentState().gearLabel.value)
        // No update for two minutes is not a change: the last gear is kept.
        now += 121000L
        assertEquals("D", VehicleStatus.from(repo.currentState(), now).gearLabel)
        repo.resetVehicleReadings()
        assertNull(repo.currentState().gearLabel.value)
    }

    @Test
    fun liveSubtype16UsesVerifiedBrakeAndBeltPolarityAndSuppressesAmbiguousLight() {
        val repo = VehicleStateRepository { 1000L }
        repo.onCanReading(CanReading.Controls(belt = false, park = true, smallLight = true, verifiedSubtype16 = true))
        val first = VehicleStatus.from(repo.currentState())
        assertEquals(true, first.parkGear)
        assertEquals(true, first.seatbeltAlert)
        assertNull(first.smallLight)
        assertEquals(true, repo.currentState().lights.value)
        repo.onCanReading(CanReading.Controls(belt = true, park = false, smallLight = true, verifiedSubtype16 = true))
        repo.onCanReading(CanReading.Controls(belt = false, park = true))
        val second = VehicleStatus.from(repo.currentState())
        assertEquals(false, second.parkGear)
        assertEquals(false, second.seatbeltAlert)
    }
    @Test
    fun rangeRequiresPositiveExplicitUnitsAndFuelStaysDiagnostic() {
        val repo = VehicleStateRepository { 1000L }
        val reading = FactoryDashboard.decode(25, 0, false, 636, "6,0℃", "420km", "0", "0m/L")!!
        repo.onCanReading(reading)
        assertEquals(420, repo.currentState().rangeKm.value)
        assertNull(repo.currentState().fuelPercent.value)
        assertEquals(com.c207.drive.core.model.SignalQuality.UNVERIFIED, repo.currentState().rawFuel.quality)
        repo.onCanReading(FactoryDashboard.decode(25, 0, false, 636, "6,0℃", "0km")!!)
        assertNull(repo.currentState().rangeKm.value)
        assertEquals(161, FactoryDashboard.decodeRange("100mile"))
        assertNull(FactoryDashboard.decodeRange("100"))
    }

    @Test
    fun capturedRawDashboardCannotOverrideLiveTypedRpmAndTemperature() {
        var now = 1000L
        val repo = VehicleStateRepository { now }
        val raw = "F2 00 A1 13 19 00 00 00 00 00 00 00 00 02 7C 00 00 00 3C 00 00 00 00 78"
            .split(" ").map { it.toInt(16).toByte() }.toByteArray()
        repo.onCanReading(CanReading.Raw(raw))
        assertEquals(636, repo.currentState().rpm.value)
        assertEquals(6f, repo.currentState().outsideTempC.value)
        assertNull(repo.currentState().speedKmh.value)
        repo.onCanReading(CanReading.Dashboard(10, 800, 8f))
        now += 1000L
        repo.onCanReading(CanReading.Raw(raw))
        assertEquals(800, repo.currentState().rpm.value)
        assertEquals(8f, repo.currentState().outsideTempC.value)
        // Once the typed sample expires, a fresh decoded frame can replace its RPM.
        now += 16000L
        repo.onCanReading(CanReading.Raw(raw))
        assertEquals(636, repo.currentState().rpm.value)
        assertEquals(8f, repo.currentState().outsideTempC.value)
        assertEquals("zxw_mcu_dashboard", repo.currentState().rpm.source)
    }

    @Test
    fun subtype25ZeroRangeAndFuelNeverCreateFalseEmptyUi() {
        val repo = VehicleStateRepository { 1000L }
        // Real fuel from CAN 0x10C: 63 L of 66 L -> 95%.
        repo.onRawCanFrame(0x10c, byteArrayOf(0x01, 0x3f))
        assertEquals(95, repo.currentState().fuelPercent.value)
        // OEM subtype-25 always sends range=0km / fuel=0; the app must ignore both for UI.
        repo.onCanReading(FactoryDashboard.decode(25, 0, false, 636, "6,0°", "0km", "0", "0m/L")!!)
        assertEquals(95, repo.currentState().fuelPercent.value)
        assertNull(repo.currentState().rangeKm.value)
        assertEquals("0", repo.currentState().rawFuel.value)
        assertEquals(com.c207.drive.core.model.SignalQuality.UNVERIFIED, repo.currentState().rawFuel.quality)
        assertEquals(95, VehicleStatus.from(repo.currentState(), 1000L).fuelPercent)
        // OEM 0x27 low-fuel glitch frame and unconfirmed IDs are never decoded/supported.
        assertNull(RawCanC207Decoder.decode(0x27, byteArrayOf(0x04, 0x00, 0x00)))
        assertFalse(McuLogObserver.isSupportedCanId(0x339))
        assertFalse(McuLogObserver.isSupportedCanId(0x00c))
        assertFalse(McuLogObserver.isSupportedCanId(0x1e9))
        assertFalse(McuLogObserver.isSupportedCanId(0x37b))
        assertFalse(McuLogObserver.isSupportedCanId(0x62f))
    }
}

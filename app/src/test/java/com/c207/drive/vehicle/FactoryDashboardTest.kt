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
        // The typed value never expires, so the raw MCU frame cannot replace it.
        now += 16000L
        repo.onCanReading(CanReading.Raw(raw))
        assertEquals(800, repo.currentState().rpm.value)
        assertEquals(8f, repo.currentState().outsideTempC.value)
        assertEquals("zxw_8902_dashboard", repo.currentState().rpm.source)
    }
}

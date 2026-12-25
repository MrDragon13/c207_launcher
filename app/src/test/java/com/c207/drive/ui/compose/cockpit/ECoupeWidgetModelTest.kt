package com.c207.drive.ui.compose.cockpit

import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ECoupeWidgetModelTest {

    private fun sampleVehicle(): VehicleState = VehicleState(
        speedKmh = VehicleSignal.valid(120, "can_speed", 1L),
        rpm = VehicleSignal.valid(3200, "can_rpm", 1L),
        fuelPercent = VehicleSignal.valid(50, "can_fuel", 1L),
        fuelLiters = VehicleSignal.valid(33, "can_fuel", 1L),
        rangeKm = VehicleSignal.valid(420, "can_range", 1L),
        coolantTempC = VehicleSignal.valid(90, "0x355.b0", 1L),
        oilTempC = VehicleSignal.valid(85, "can_oil", 1L),
        temp355B1C = VehicleSignal.unavailable("0x355.b1_candidate")
    )

    @Test
    fun ecoupeModel_mapsFuelAndRangeWithoutGearboxTemp() {
        val ui = CockpitReducer.reduce(sampleVehicle(), DriveSettings(showFuelLiters = false), null)
        assertEquals("50%", ui.ecoupe.fuelValueText)
        assertNull(ui.ecoupe.gearboxTempC)
    }
}

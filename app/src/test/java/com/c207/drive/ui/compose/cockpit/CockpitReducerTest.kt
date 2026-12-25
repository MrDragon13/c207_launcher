package com.c207.drive.ui.compose.cockpit

import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitReducerTest {
    @Test
    fun fuelLabel_usesPercentByDefault_andLitersWhenEnabled() {
        val vehicle = VehicleState(fuelPercent = VehicleSignal.valid(50, "s", 1), fuelLiters = VehicleSignal.valid(33, "s", 1))
        val pct = CockpitReducer.reduce(vehicle, DriveSettings(showFuelLiters = false), null)
        val liters = CockpitReducer.reduce(vehicle, DriveSettings(showFuelLiters = true), null)
        assertEquals("50%", pct.fuelValueText)
        assertEquals("33 л", liters.fuelValueText)
    }

    @Test
    fun diagnostics_shows0355b1AsNotGearbox_andLimAsMode() {
        val vehicle = VehicleState(
            coolantTempC = VehicleSignal.valid(90, "0x355.b0", 1),
            coolantSecondaryC = VehicleSignal.valid(88, "0x231.b1", 1),
            temp355B1C = VehicleSignal.unavailable("0x355.b1_candidate"), // diagnostic-only; never gearbox
            limActive = VehicleSignal.valid(true, "0x0045_lim_mode", 1)
        )
        val ui = CockpitReducer.reduce(vehicle, DriveSettings(), null)
        assertTrue(ui.diagnostics.items.any { it.source.contains("0x355.b1") && !it.label.contains("gearbox", ignoreCase = true) && !it.label.contains("АКПП", ignoreCase = true) })
        assertEquals("mode LIM", ui.limLabel) // UI may localize; semantic contract is mode (not active)
        assertTrue(ui.diagnostics.items.none { it.label.contains("gearbox", ignoreCase = true) && it.source.contains("0x355.b1") })
    }

    @Test
    fun reducer_stillMarksLimAsMode_afterLegacyRemoval() {
        val ui = CockpitReducer.reduce(VehicleState(limActive = VehicleSignal.valid(false, "0x0045_tempo", 1)), DriveSettings(), null)
        assertEquals("mode TEMPO", ui.limLabel)
    }
}

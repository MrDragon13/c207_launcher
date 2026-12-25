package com.c207.drive.ui.compose.diagnostics

import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.compose.cockpit.CockpitPanel
import com.c207.drive.ui.compose.cockpit.CockpitReducer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsMappingTest {
    @Test
    fun diagnostics_marks0355b1AsDiagnosticOnly() {
        val ui = CockpitReducer.reduce(vehicleWith0355b1Candidate(), DriveSettings(), CockpitPanel.DIAGNOSTICS)
        val row = ui.diagnostics.items.first { it.source == "0x355.b1" }
        assertEquals("Темп. 0x355.b1 (не КПП)", row.label)
        assertTrue(row.diagnosticOnly)
    }

    private fun vehicleWith0355b1Candidate(): VehicleState = VehicleState(
        temp355B1C = VehicleSignal.unavailable("0x355.b1_candidate")
    )
}

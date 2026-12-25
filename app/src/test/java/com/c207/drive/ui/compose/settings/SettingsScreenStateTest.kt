package com.c207.drive.ui.compose.settings

import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.compose.cockpit.CockpitPanel
import com.c207.drive.ui.compose.cockpit.CockpitReducer
import org.junit.Assert.assertFalse
import org.junit.Test

class SettingsScreenStateTest {
    @Test
    fun settingsState_containsFuelToggleDefaultPercent() {
        val ui = CockpitReducer.reduce(VehicleState(), DriveSettings(), CockpitPanel.SETTINGS)
        assertFalse(ui.settings.showFuelLiters)
    }
}

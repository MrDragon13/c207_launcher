package com.c207.drive.ui.controllers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleHudControllerTest {
    @Test
    fun fuelLabel_respectsPercentDefaultAndLitersToggle() {
        assertEquals("43%", VehicleHudController.fuelLabel(showLiters = false, liters = 28.0f, percent = 43f))
        assertTrue(VehicleHudController.fuelLabel(showLiters = true, liters = 28.0f, percent = 43f).contains("28"))
    }

    @Test
    fun blinkerVisible_requiresSignalAndPhase() {
        assertTrue(VehicleHudController.blinkerVisible(isOn = true, phaseOn = true))
        assertFalse(VehicleHudController.blinkerVisible(isOn = true, phaseOn = false))
        assertFalse(VehicleHudController.blinkerVisible(isOn = false, phaseOn = true))
    }
}

package com.c207.drive.ui.controllers

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickControlsControllerTest {
    @Test
    fun clampBrightnessPercent_boundsValues() {
        assertEquals(0, QuickControlsDefaults.clampBrightnessPercent(-1))
        assertEquals(100, QuickControlsDefaults.clampBrightnessPercent(140))
        assertEquals(35, QuickControlsDefaults.clampBrightnessPercent(35))
    }

    @Test
    fun brightnessLabel_includesValueForAllModes() {
        assertEquals("День: 42%", QuickControlsDefaults.brightnessLabel(0, 42))
        assertEquals("Ночь: 17%", QuickControlsDefaults.brightnessLabel(1, 17))
        assertEquals("55%", QuickControlsDefaults.brightnessLabel(null, 55))
    }
}

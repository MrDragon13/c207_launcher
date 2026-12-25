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
}

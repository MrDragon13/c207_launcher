package com.c207.drive.ui.controllers

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoneWindowControllerTest {
    @Test
    fun zonesToRefocus_returnsBothZonesWhenMaximizedChanges() {
        val zones = ZoneWindowController.zonesToRefocus(
            previousMaximized = "left",
            currentMaximized = null,
            previousSceneId = "scene_a",
            currentSceneId = "scene_a",
            zoneIds = setOf("left", "right"),
        )
        assertEquals(setOf("left", "right"), zones)
    }
}

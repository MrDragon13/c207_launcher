package com.c207.drive.ui.controllers

import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.core.model.ZoneSpec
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

    @Test
    fun presentedProfile_synthesizesNavZoneForGestureFallback() {
        val profile = WorkspaceProfile(
            id = "media_100",
            title = "Media",
            zones = listOf(
                ZoneSpec(id = "media", fractionPercent = 100, content = ContentSpec.AndroidApp("ru.yandex.music"))
            )
        )

        val presented = ZoneWindowController.presentedProfile(profile, "nav", "ru.yandex.yandexnavi")

        assertEquals(listOf("nav"), presented.zones.map { it.id })
        assertEquals(100, presented.zones.single().fractionPercent)
        assertEquals(
            "ru.yandex.yandexnavi",
            (presented.zones.single().content as ContentSpec.AndroidApp).packageName
        )
    }

    @Test
    fun presentedProfile_withoutNavFallback_doesNotSynthesizeMissingNavZone() {
        val profile = WorkspaceProfile(
            id = "media_100",
            title = "Media",
            zones = listOf(
                ZoneSpec(id = "media", fractionPercent = 100, content = ContentSpec.AndroidApp("ru.yandex.music"))
            )
        )

        val presented = ZoneWindowController.presentedProfile(profile, "nav", null)

        assertEquals(listOf("media"), presented.zones.map { it.id })
    }
}

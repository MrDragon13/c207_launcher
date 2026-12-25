package com.c207.drive.ui.controllers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.core.model.ZoneSpec
import com.c207.drive.settings.DriveSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VdHostControllerTest {

    private fun context(): Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `city 70_30 uses exact GT7 inset and outer padding geometry`() {
        val controller = VdHostController(
            context = context(),
            settingsProvider = {
                DriveSettings(defaultNavPackage = "ru.yandex.yandexnavi")
            },
            layoutProvider = { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE }
        )
        val profile = WorkspaceProfile(
            id = "city_70_30",
            title = "Город 70/30",
            zones = listOf(
                ZoneSpec("nav", 70, ContentSpec.AndroidApp("ru.yandex.yandexnavi")),
                ZoneSpec("media", 30, ContentSpec.MiniMedia("com.yandex.music"))
            )
        )

        val windows = controller.computeExpectedWindows(profile)
        assertEquals(setOf("nav"), windows.keys)
        val rect = windows.getValue("nav").second
        assertEquals(14, rect.left)
        assertEquals(126, rect.top)
        assertEquals(882, rect.bottom)
        assertTrue("Expected left zone width around 1651px, got ${rect.width()}", rect.width() in 1645..1655)
    }

    @Test
    fun `supports 3 zone info_50_25_25 layout when all zones are android apps`() {
        val controller = VdHostController(
            context = context(),
            settingsProvider = { DriveSettings() },
            layoutProvider = { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE }
        )
        val profile = WorkspaceProfile(
            id = "info_50_25_25",
            title = "Инфо 50/25/25",
            zones = listOf(
                ZoneSpec("nav", 50, ContentSpec.AndroidApp("pkg.nav")),
                ZoneSpec("media", 25, ContentSpec.AndroidApp("pkg.media")),
                ZoneSpec("info", 25, ContentSpec.AndroidApp("pkg.info"))
            )
        )

        val windows = controller.computeExpectedWindows(profile)
        assertEquals(setOf("nav", "media", "info"), windows.keys)
        assertTrue(windows.getValue("nav").second.right < windows.getValue("media").second.left)
        assertTrue(windows.getValue("media").second.right < windows.getValue("info").second.left)
    }

    @Test
    fun `createContainer returns same attached host container on recreate`() {
        val controller = VdHostController(
            context = context(),
            settingsProvider = { DriveSettings() },
            layoutProvider = { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE }
        )
        val first = controller.createContainer()
        val second = controller.createContainer()
        assertSame(first, second)
        controller.release()
    }

    @Test
    fun `restoreCurrentScene prefers explicit pending profile id`() {
        val controller = VdHostController(
            context = context(),
            settingsProvider = { DriveSettings(activeProfileId = "city_70_30") },
            layoutProvider = { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE }
        )
        controller.createContainer()
        controller.requestExplicitProfile(BuiltInProfiles.byId("focus_100").id)
        val genBeforeRestore = controller.currentGeneration()
        controller.restoreCurrentScene(pendingIntentProfileId = "media_100")
        assertTrue("Expected restoreCurrentScene to advance generation", controller.currentGeneration() > genBeforeRestore)
        assertEquals("media_100", controller.activeProfileId)
        controller.release()
    }
}

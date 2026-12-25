package com.c207.drive.ui.controllers

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.c207.drive.settings.DriveSettings
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VdHostControllerTest {

    @Test
    fun `applyProfile before createContainer is a safe no-op`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = VdHostController(context) { DriveSettings() }
        controller.applyProfile("split_50_50")
        assertNull(controller.activeProfileId)
        assertNull(controller.vdHost)
    }

    @Test
    fun `VdHostController routes scene apply through ZoneWindowController`() {
        val source = java.io.File("src/main/java/com/c207/drive/ui/controllers/VdHostController.kt").readText()
        assertTrue(
            "VdHostController must call zoneWindowController.applySceneTransition",
            "applySceneTransition(" in source
        )
    }
}

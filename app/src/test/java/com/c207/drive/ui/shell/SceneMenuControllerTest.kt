package com.c207.drive.ui.shell

import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.R
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SceneMenuControllerTest {

    @Test
    fun scenePickerBindsFiveDynamicIconsAndHighlightsActiveScene() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val events = mutableListOf<String>()
        val controller = SceneMenuController(
            root,
            { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE },
            object : SceneMenuController.Callbacks {
                override fun onSelectScene(profileId: String) { events += "select:$profileId" }
                override fun onOpenWorkspaceStudio() { events += "studio" }
                override fun onCloseSceneMenu() { events += "close" }
                override fun onRetryScene() { events += "retry" }
                override fun onRestoreScene() { events += "restore" }
                override fun onApplyCustomSplit(profileId: String, leftPercent: Int) { events += "apply:$profileId:$leftPercent" }
                override fun onChooseNavApp() { events += "nav_app" }
                override fun onChooseMediaApp() { events += "media_app" }
                override fun onZoneMaximizeToggle(zoneId: String) { events += "max:$zoneId" }
                override fun onZoneChooseApp(zoneId: String) { events += "choose:$zoneId" }
                override fun onZoneRestartApp(zoneId: String) { events += "restart:$zoneId" }
                override fun onZoneSwap(zoneId: String, otherZoneId: String) { events += "swap:$zoneId:$otherZoneId" }
                override fun onOpenZoneActions(zoneId: String) { events += "actions:$zoneId" }
            }
        )

        controller.bindActiveScene(BuiltInProfiles.byId("info_50_25_25"), "Яндекс", "Музыка")
        val ids = listOf(R.id.btnSceneMedia, R.id.btnSceneFocus, R.id.btnSceneCity, R.id.btnScene5050, R.id.btnSceneInfo)
        ids.forEach { id ->
            val btn = root.findViewById<Button>(id)
            assertNotNull("Expected compound SceneLayoutDrawable on $id", btn.compoundDrawablesRelative[0])
        }
        assertTrue(root.findViewById<Button>(R.id.btnSceneInfo).isSelected)
        assertFalse(root.findViewById<Button>(R.id.btnSceneCity).isSelected)

        // Custom split preserves BuiltInProfiles.ID_CUSTOM, shows studioRatioControls, and formats "60 %"
        controller.updateStudioDraft(BuiltInProfiles.ID_CUSTOM, 60)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.studioRatioControls).visibility)
        assertTrue(root.findViewById<View>(R.id.btnStudioApply).isEnabled)
        assertEquals("60 %", root.findViewById<TextView>(R.id.tvPreviewZone1Dims).text.toString())
        assertTrue(root.findViewById<Button>(R.id.btnPresetCustom).isSelected)
        root.findViewById<View>(R.id.btnStudioApply).performClick()
        assertEquals(listOf("apply:${BuiltInProfiles.ID_CUSTOM}:60"), events)

        // Non-custom preset hides studioRatioControls
        controller.updateStudioDraft(BuiltInProfiles.ID_CITY_70_30, 70)
        assertEquals(View.GONE, root.findViewById<View>(R.id.studioRatioControls).visibility)

        // Zone actions swap routes target zoneId
        controller.bindZoneActions("nav", "NAV", "desc", false, listOf("media" to "MEDIA"))
        root.findViewById<View>(R.id.btnZoneSwapFirst).performClick()
        assertEquals("swap:nav:media", events.last())
        controller.updateStudioDraft(BuiltInProfiles.ID_INFO_50_25_25, 50)
        root.findViewById<View>(R.id.previewZone3).performLongClick()
        assertEquals("actions:vehicle", events.last())
        controller.bindZoneActions("vehicle", "Автомобиль", "", false, emptyList())
        assertEquals(View.GONE, root.findViewById<View>(R.id.btnZoneChooseApp).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.btnRestartZoneApp).visibility)
        controller.updateStudioDraft(BuiltInProfiles.ID_CUSTOM, 85)
        assertEquals("80 %", root.findViewById<TextView>(R.id.tvPreviewZone1Dims).text.toString())
    }

    @Test
    fun studioResetRestoresDefaultNavAndClearsMediaPackage() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        var applied: String? = null
        val controller = SceneMenuController(
            root,
            { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE },
            object : SceneMenuController.Callbacks {
                override fun onSelectScene(profileId: String) = Unit
                override fun onOpenWorkspaceStudio() = Unit
                override fun onCloseSceneMenu() = Unit
                override fun onRetryScene() = Unit
                override fun onRestoreScene() = Unit
                override fun onApplyCustomSplit(profileId: String, leftPercent: Int) = Unit
                override fun onApplyCustomSplitWithApps(profileId: String, leftPercent: Int, navPackage: String, mediaPackage: String?) {
                    applied = "$profileId:$leftPercent:$navPackage:$mediaPackage"
                }
                override fun onChooseNavApp() = Unit
                override fun onChooseMediaApp() = Unit
                override fun onZoneMaximizeToggle(zoneId: String) = Unit
                override fun onZoneChooseApp(zoneId: String) = Unit
                override fun onZoneRestartApp(zoneId: String) = Unit
                override fun onZoneSwap(zoneId: String, otherZoneId: String) = Unit
                override fun onOpenZoneActions(zoneId: String) = Unit
            }
        )
        controller.bindActiveScene(BuiltInProfiles.byId(BuiltInProfiles.ID_CUSTOM), "com.custom.nav", "com.custom.media", 60)
        root.findViewById<View>(R.id.btnStudioReset).performClick()
        root.findViewById<View>(R.id.btnStudioApply).performClick()
        assertEquals("${BuiltInProfiles.ID_CITY_70_30}:70:ru.yandex.yandexnavi:null", applied)
    }
}

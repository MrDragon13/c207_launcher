package com.c207.drive.ui.shell

import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.R
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.controllers.VdHostController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ZoneSceneCoordinatorTest {

    private fun createCoordinator(): Pair<ZoneSceneCoordinator, MutableList<String>> {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        var settings = DriveSettings(activeProfileId = BuiltInProfiles.ID_CITY_70_30, customPrimaryPercent = 70)
        val events = mutableListOf<String>()
        val shellHost = CockpitShellHost(activity, object : CockpitShellHost.Callbacks {
            override fun onBack() = Unit
            override fun onBackLongPress() = Unit
            override fun onApps() = Unit
            override fun onScene() = Unit
            override fun onComand() = Unit
            override fun onQuickControls() = Unit
            override fun onVehicleCenter() = Unit
            override fun onSystemShade() = Unit
            override fun onScrimDismiss() = Unit
            override fun onCatalogSearchToggle() = Unit
            override fun onMediaPrev() = Unit
            override fun onMediaPlayPause() = Unit
            override fun onMediaNext() = Unit
            override fun onMediaOpen() = Unit
            override fun onStatusCapsuleClick() = Unit
            override fun onClockToggleSpeed() = Unit
        })
        val stage = WorkspaceStageController(root, object : WorkspaceStageController.Callbacks {
            override fun onLaunchNavigatorInZone() = Unit
            override fun onOpenNavigationZoneActions() = Unit
            override fun onOpenMediaPlayer() = Unit
            override fun onMediaPrev() = Unit
            override fun onMediaPlayPause() = Unit
            override fun onMediaNext() = Unit
            override fun onMediaLike() = Unit
            override fun onMediaDislike() = Unit
            override fun onMediaSeekTo(progressFraction: Float) = Unit
            override fun onOpenVehicleCenter() = Unit
            override fun onOpenBoardJournalCurrent() = Unit
        }, motion = shellHost.motion)
        val vdController = VdHostController(activity, { settings }, { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE })
        val coordinator = ZoneSceneCoordinator(
            activity = activity,
            settingsProvider = { settings },
            updateSettings = { transform -> settings = transform(settings) },
            vdHostController = vdController,
            shellHost = shellHost,
            stageController = stage,
            layoutProvider = { DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE },
            appLabelResolver = { pkg -> if (pkg == "ru.yandex.yandexnavi") "Навигатор" else pkg },
            onRecordRecentApp = { events += "recent:$it" },
            onToast = { events += "toast:$it" },
            onSceneApplied = { events += "scene:$it" },
            onMusicVisibilityChanged = { events += "musicVis:$it" },
        )
        return coordinator to events
    }

    @Test
    fun resolveVdProfileAppliesMaximizedZoneAndCustomLeftPercentOverride() {
        val (coordinator, _) = createCoordinator()
        val normal = coordinator.resolveVdProfile(BuiltInProfiles.ID_CUSTOM)
        assertEquals(70, normal.zones.first().fractionPercent)

        coordinator.applyActiveProfile(BuiltInProfiles.ID_CUSTOM, persist = false, customLeftPercent = 62)
        val overridden = coordinator.resolveVdProfile(BuiltInProfiles.ID_CUSTOM)
        assertEquals(62, overridden.zones.first().fractionPercent)

        coordinator.maximizedZoneId = "nav"
        val maximized = coordinator.resolveVdProfile(BuiltInProfiles.ID_CITY_70_30)
        assertEquals(1, maximized.zones.size)
        assertEquals("nav", maximized.zones.first().id)
        assertEquals(100, maximized.zones.first().fractionPercent)
    }

    @Test
    fun navigationGestureMaximizesAndRestoresAndZoneCloseClearsTemporaryMusic() {
        val (coordinator, events) = createCoordinator()
        coordinator.handleNavigationGesture(towardsMap = true)
        assertEquals("nav", coordinator.maximizedZoneId)
        assertTrue(events.contains("scene:${BuiltInProfiles.ID_CITY_70_30}"))

        coordinator.handleNavigationGesture(towardsMap = false)
        assertNull(coordinator.maximizedZoneId)

        coordinator.temporaryMusicSceneId = BuiltInProfiles.ID_CITY_70_30
        coordinator.onZoneClosed("media")
        assertNull(coordinator.temporaryMusicSceneId)
        assertEquals("musicVis:false", events.last())
        assertFalse(coordinator.clearMaximizeAndApply())
    }

    @Test
    fun friendlyZoneNamesMatchRussianUiLabels() {
        val (coordinator, _) = createCoordinator()
        assertEquals("Навигатор", coordinator.friendlyZoneName("nav"))
        assertEquals("Медиа", coordinator.friendlyZoneName("media"))
        assertEquals("Автомобиль", coordinator.friendlyZoneName("vehicle"))
        assertEquals("AUX", coordinator.friendlyZoneName("aux"))
    }
}

package com.c207.drive.ui.shell

import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.R
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.media.MediaUiState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.vehicle.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WorkspaceStageControllerTest {

    private fun makeCallbacks(events: MutableList<String>) = object : WorkspaceStageController.Callbacks {
        override fun onLaunchNavigatorInZone() { events += "nav_launch" }
        override fun onOpenNavigationZoneActions() { events += "nav_actions" }
        override fun onOpenMediaPlayer() { events += "media_open" }
        override fun onMediaPrev() { events += "prev" }
        override fun onMediaPlayPause() { events += "play" }
        override fun onMediaNext() { events += "next" }
        override fun onMediaLike() { events += "like" }
        override fun onMediaDislike() { events += "dislike" }
        override fun onMediaSeekTo(progressFraction: Float) { events += "seek:$progressFraction" }
        override fun onOpenVehicleCenter() { events += "vehicle" }
        override fun onOpenBoardJournalCurrent() { events += "journal" }
    }

    @Test
    fun layoutForProfileHidesStandbyWhenVdActiveAndPlacesZones() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val controller = WorkspaceStageController(root, makeCallbacks(mutableListOf()))

        controller.layoutForProfile(BuiltInProfiles.byId("info_50_25_25"), DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE, showNavStandby = false)
        assertEquals(View.GONE, controller.leftZonePlaceholder.visibility)
        assertEquals(View.VISIBLE, controller.musicCompanionPanel.visibility)
        assertEquals(View.VISIBLE, controller.vehicleZoneCard.visibility)

        controller.layoutForProfile(BuiltInProfiles.byId("city_70_30"), DisplayLayoutSnapshot.DEFAULT_GT7_BASELINE, showNavStandby = true)
        assertEquals(View.VISIBLE, controller.leftZonePlaceholder.visibility)
        assertEquals(View.VISIBLE, controller.musicCompanionPanel.visibility)
        assertEquals(View.GONE, controller.vehicleZoneCard.visibility)
    }

    @Test
    fun renderMediaAndVehiclePopulateViewsAndRouteCallbacks() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val events = mutableListOf<String>()
        val controller = WorkspaceStageController(root, makeCallbacks(events))

        controller.renderMedia(
            MediaUiState(
                title = "Track A",
                subtitle = "Artist B",
                isPlaying = true,
                durationMs = 180_000L,
                elapsedLabel = "01:00",
                durationLabel = "03:00",
                progressPermille = 333,
                hasLike = true,
                likeSelected = true
            ),
            DriveSettings()
        )
        assertEquals("Track A", root.findViewById<TextView>(R.id.tvTitle).text.toString())
        assertEquals("Artist B", root.findViewById<TextView>(R.id.tvArtist).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.btnLike).visibility)
        assertTrue(root.findViewById<View>(R.id.btnLike).isSelected)

        controller.renderVehicle(VehicleStatus(speed = 64, speedFromGps = false, rpm = 1800, gearLabel = "D4", fuelPercent = 50), DriveSettings())
        assertEquals(View.GONE, root.findViewById<View>(R.id.tvZone3EmptyStatus).visibility)

        root.findViewById<View>(R.id.btnPrev).performClick()
        root.findViewById<View>(R.id.btnPlayPause).performClick()
        root.findViewById<View>(R.id.btnNext).performClick()
        root.findViewById<View>(R.id.btnLike).performClick()
        root.findViewById<View>(R.id.vehicleZoneCard).performClick()
        root.findViewById<View>(R.id.tvZone3TripFooter).performClick()
        assertEquals(listOf("prev", "play", "next", "like", "vehicle", "journal"), events)
    }

    @Test
    fun reactionButtonsApplyAccentTintAlphaAndDisabledTransportWithoutActivePackage() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val controller = WorkspaceStageController(root, makeCallbacks(mutableListOf()))
        val btnLike = root.findViewById<android.widget.ImageButton>(R.id.btnLike)
        val btnDislike = root.findViewById<android.widget.ImageButton>(R.id.btnDislike)
        val btnPrev = root.findViewById<View>(R.id.btnPrev)
        val btnNext = root.findViewById<View>(R.id.btnNext)

        controller.renderMedia(
            MediaUiState(
                title = "Idle",
                activePackage = null,
                hasLike = true,
                likeSelected = false,
                hasDislike = true,
                dislikeSelected = true
            ),
            DriveSettings()
        )
        assertEquals(0.62f, btnLike.alpha, 0.01f)
        assertEquals(null, btnLike.imageTintList)
        assertEquals("Нравится", btnLike.contentDescription.toString())
        assertEquals(1f, btnDislike.alpha, 0.01f)
        assertTrue(btnDislike.imageTintList != null)
        assertEquals("Уже не нравится", btnDislike.contentDescription.toString())
        assertEquals(false, btnPrev.isEnabled)
        assertEquals(0.38f, btnPrev.alpha, 0.01f)
        assertEquals(false, btnNext.isEnabled)

        controller.renderMedia(
            MediaUiState(
                title = "Playing",
                activePackage = "ru.yandex.music",
                isPlaying = true,
                hasLike = true,
                likeSelected = true,
                hasDislike = true,
                dislikeSelected = false
            ),
            DriveSettings()
        )
        assertEquals(1f, btnLike.alpha, 0.01f)
        assertTrue(btnLike.imageTintList != null)
        assertEquals("Уже нравится", btnLike.contentDescription.toString())
        assertEquals(0.62f, btnDislike.alpha, 0.01f)
        assertEquals(true, btnPrev.isEnabled)
        assertEquals(1f, btnPrev.alpha, 0.01f)
        assertEquals("Пауза", root.findViewById<View>(R.id.btnPlayPause).contentDescription.toString())
    }

    @Test
    fun coverArtworkUsesDoubleTapToOpenAndHorizontalSwipeForPrevNext() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val events = mutableListOf<String>()
        WorkspaceStageController(root, makeCallbacks(events))
        val coverFrame = root.findViewById<View>(R.id.coverFrame)

        fun tap(timeMs: Long) {
            val down = android.view.MotionEvent.obtain(timeMs, timeMs, android.view.MotionEvent.ACTION_DOWN, 200f, 200f, 0)
            val up = android.view.MotionEvent.obtain(timeMs, timeMs + 40L, android.view.MotionEvent.ACTION_UP, 200f, 200f, 0)
            coverFrame.dispatchTouchEvent(down)
            coverFrame.dispatchTouchEvent(up)
            down.recycle(); up.recycle()
        }

        // Single tap must NOT open media player
        tap(1000L)
        assertTrue(events.isEmpty())

        // Double tap opens media player
        tap(1120L)
        assertEquals(listOf("media_open"), events)

        // Horizontal swipe left -> next, right -> prev
        events.clear()
        val s1d = android.view.MotionEvent.obtain(2000L, 2000L, android.view.MotionEvent.ACTION_DOWN, 400f, 200f, 0)
        val s1u = android.view.MotionEvent.obtain(2000L, 2080L, android.view.MotionEvent.ACTION_UP, 100f, 200f, 0)
        val s2d = android.view.MotionEvent.obtain(2200L, 2200L, android.view.MotionEvent.ACTION_DOWN, 100f, 200f, 0)
        val s2u = android.view.MotionEvent.obtain(2200L, 2280L, android.view.MotionEvent.ACTION_UP, 400f, 200f, 0)
        coverFrame.dispatchTouchEvent(s1d); coverFrame.dispatchTouchEvent(s1u)
        coverFrame.dispatchTouchEvent(s2d); coverFrame.dispatchTouchEvent(s2u)
        s1d.recycle(); s1u.recycle(); s2d.recycle(); s2u.recycle()
        assertEquals(listOf("next", "prev"), events)
    }
}

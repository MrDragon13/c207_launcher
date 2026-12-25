package com.c207.drive.ui.shell

import android.view.View
import android.widget.SeekBar
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.R
import com.c207.drive.vehicle.KnobAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KnobFocusControllerTest {

    private fun setup(): Triple<KnobFocusController, CockpitShellHost, MutableList<String>> {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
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
        activity.setContentView(shellHost.container)
        val events = mutableListOf<String>()
        val controller = KnobFocusController(
            activity = activity,
            shellHost = shellHost,
            isJournalVisible = { false },
            isNightDriveActive = { false },
            onTogglePlayPauseFallback = { events += "playpause_fallback" },
        )
        return Triple(controller, shellHost, events)
    }

    @Test
    fun claimDockSetsDockKeysActiveAndClearVisualsPreservesIt() {
        val (controller, _, _) = setup()
        assertFalse(controller.dockKeysActive)
        assertTrue(controller.claimDockKeyboard(fromTouch = true))
        assertTrue(controller.dockKeysActive)
        controller.clearKnobFocusVisuals()
        assertTrue(controller.dockKeysActive)
        controller.release()
    }

    @Test
    fun enterOnNewlyClaimedDockDoesNotTriggerClick() {
        val (controller, shellHost, events) = setup()
        shellHost.dockVehicle.setOnClickListener { events += "vehicle_click" }
        assertTrue(controller.rotateFocus(KnobAction.ENTER))
        assertTrue(controller.dockKeysActive)
        assertTrue(events.isEmpty())
        controller.release()
    }

    @Test
    fun rotateFocusDispatchesDpadToSeekArtworkMotionOnTilt() {
        val (controller, shellHost, _) = setup()
        val seek = shellHost.root.findViewById<SeekBar>(R.id.seekArtworkMotion)
        seek.max = 10
        seek.progress = 5
        shellHost.showOverlay(shellHost.root.findViewById<View>(R.id.settingsV3Panel), shellHost.dockQuickControls)
        var p: View? = seek
        while (p != null && p !== shellHost.root) {
            p.visibility = View.VISIBLE
            p = p.parent as? View
        }
        seek.isEnabled = true
        seek.isFocusable = true
        seek.isFocusableInTouchMode = true
        seek.requestFocusFromTouch()
        assertTrue(controller.rotateFocus(KnobAction.RIGHT))
        assertEquals(6, seek.progress)
        assertTrue(controller.rotateFocus(KnobAction.LEFT))
        assertEquals(5, seek.progress)
        controller.release()
    }
}

package com.c207.drive.ui.shell

import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.R
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.settings.AccentTheme
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CockpitShellHostTest {

    private fun makeCallbacks(events: MutableList<String>) = object : CockpitShellHost.Callbacks {
        override fun onBack() { events += "back" }
        override fun onBackLongPress() { events += "back_long" }
        override fun onApps() { events += "apps" }
        override fun onScene() { events += "scene" }
        override fun onComand() { events += "comand" }
        override fun onQuickControls() { events += "quick" }
        override fun onVehicleCenter() { events += "vehicle" }
        override fun onSystemShade() { events += "shade" }
        override fun onScrimDismiss() { events += "dismiss" }
        override fun onCatalogSearchToggle() { events += "search" }
        override fun onMediaPrev() { events += "prev" }
        override fun onMediaPlayPause() { events += "play" }
        override fun onMediaNext() { events += "next" }
        override fun onMediaOpen() { events += "open_media" }
        override fun onStatusCapsuleClick() { events += "capsule" }
        override fun onClockToggleSpeed() { events += "clock_toggle" }
    }

    @Test
    fun dockIsMovedToTopAndContextSlotsAreMutuallyExclusive() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val events = mutableListOf<String>()
        val host = CockpitShellHost(activity, makeCallbacks(events))

        val parent = host.shellDock.parent as ViewGroup
        assertEquals(0, parent.indexOfChild(host.shellDock))

        host.setContextSlot(CockpitShellHost.ContextSlotMode.CLOCK)
        assertEquals(View.VISIBLE, host.root.findViewById<View>(R.id.dockIdleClockBar).visibility)
        assertEquals(View.INVISIBLE, host.root.findViewById<View>(R.id.dockMediaPill).visibility)
        assertEquals(View.INVISIBLE, host.root.findViewById<View>(R.id.dockStatusCapsule).visibility)

        host.setContextSlot(CockpitShellHost.ContextSlotMode.MEDIA_PILL)
        assertEquals(View.INVISIBLE, host.root.findViewById<View>(R.id.dockIdleClockBar).visibility)
        assertEquals(View.VISIBLE, host.root.findViewById<View>(R.id.dockMediaPill).visibility)
        assertEquals(View.INVISIBLE, host.root.findViewById<View>(R.id.dockStatusCapsule).visibility)
    }

    @Test
    fun showAndDismissOverlayTogglesScrimAndFloatingClose() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val host = CockpitShellHost(activity, makeCallbacks(mutableListOf()))
        val panel = host.root.findViewById<View>(R.id.quickControlsPanel)

        host.applyTheme(CockpitTheme.MODERN, CockpitAppearance.NIGHT, AccentTheme.NTG_AMBER, MotionMode.OFF)
        val dockLp = host.shellDock.layoutParams as ViewGroup.MarginLayoutParams
        assertEquals(14, dockLp.leftMargin)
        assertEquals(14, dockLp.rightMargin)
        assertEquals(14, dockLp.topMargin)
        host.showOverlay(panel, host.dockQuickControls, floatingCloseFromLeft = true)

        assertTrue(host.isOverlayVisible())
        assertEquals(View.VISIBLE, host.overlayScrim.visibility)
        assertEquals(View.VISIBLE, host.root.findViewById<View>(R.id.btnPanelFloatingClose).visibility)
        assertTrue(host.dockQuickControls.isSelected)

        host.dismissOverlays()
        assertFalse(host.isOverlayVisible())
        assertEquals(View.GONE, host.overlayScrim.visibility)
        assertEquals(View.GONE, host.root.findViewById<View>(R.id.btnPanelFloatingClose).visibility)
        assertFalse(host.dockQuickControls.isSelected)
    }

    @Test
    fun updateSceneIconUsesDynamicDrawableForMultiZoneAndCallbacksFire() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val events = mutableListOf<String>()
        val host = CockpitShellHost(activity, makeCallbacks(events))

        host.updateSceneIcon(BuiltInProfiles.byId("info_50_25_25"))
        assertEquals("SceneLayoutDrawable", host.dockSceneIcon.drawable.javaClass.simpleName)

        host.dockComand.performClick()
        host.root.findViewById<View>(R.id.dockIdleClockBar).performClick()
        host.overlayScrim.performClick()
        assertEquals(listOf("comand", "clock_toggle", "dismiss"), events)

        // Removed Wi-Fi shade button must stay hidden (matches 8b17617 view_shell_dock.xml)
        host.updateNetworkBadgeFromContext(activity)
        assertEquals(View.GONE, host.dockSystemShade.visibility)
    }
}

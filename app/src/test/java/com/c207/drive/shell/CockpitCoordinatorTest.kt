package com.c207.drive.shell

import com.c207.drive.core.model.ShellOverlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CockpitCoordinatorTest {
    @Test
    fun overlayToggleAndBackPressedBehavePredictably() {
        val coord = CockpitCoordinator()
        assertEquals(ShellOverlay.NONE, coord.state.activeOverlay)
        assertFalse(coord.onBackPressed())

        coord.toggleOverlay(ShellOverlay.START_MENU)
        assertEquals(ShellOverlay.START_MENU, coord.state.activeOverlay)

        assertTrue(coord.onBackPressed())
        assertEquals(ShellOverlay.NONE, coord.state.activeOverlay)
    }

    @Test
    fun oemCameraPriorityBlocksOverlaysAndTriggersRestoreOnlyOnValidExit() {
        val coord = CockpitCoordinator()
        coord.openOverlay(ShellOverlay.QUICK_CONTROLS)

        // Camera starts -> clears overlay and blocks new ones
        assertFalse(coord.onOemCameraChanged(true))
        assertEquals(ShellOverlay.NONE, coord.state.activeOverlay)
        coord.openOverlay(ShellOverlay.START_MENU)
        assertEquals(ShellOverlay.NONE, coord.state.activeOverlay)

        // Camera closes -> returns true for restore
        assertTrue(coord.onOemCameraChanged(false))
        // Repeated false -> returns false (no spurious restore)
        assertFalse(coord.onOemCameraChanged(false))
    }
}

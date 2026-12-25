package com.c207.drive.ui.controllers

import com.c207.drive.shell.v3.ShellPanel
import org.junit.Assert.assertFalse
import org.junit.Test

class CockpitShellControllerTest {
    @Test
    fun shouldRestorePanelAfterBack_falseForNone() {
        assertFalse(CockpitShellController.shouldRestorePanelAfterBack(ShellPanel.NONE, historyNotEmpty = true))
    }
}

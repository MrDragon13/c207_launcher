package com.c207.drive.ui.compose

import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.c207.drive.ui.compose.cockpit.CockpitApp
import com.c207.drive.ui.compose.cockpit.previewState
import org.junit.Rule
import org.junit.Test

class CockpitAppSmokeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun cockpit_showsFuelToggle_andDiagnosticsPanel() {
        composeRule.setContent { CockpitApp(state = previewState(), onIntent = {}) }
        composeRule.onNodeWithTag("fuel_toggle").assertExists().performClick()
        composeRule.onNodeWithTag("panel_diagnostics").assertExists()
    }
}

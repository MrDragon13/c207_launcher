package com.c207.drive.ui.compose.theme

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import com.c207.drive.ui.theme.CockpitAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CockpitComposeThemeTest {

    private fun captureScheme(
        appearance: CockpitAppearance? = null,
    ): ColorScheme {
        var scheme: ColorScheme? = null
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            if (appearance == null) {
                CockpitComposeTheme {
                    scheme = MaterialTheme.colorScheme
                }
            } else {
                CockpitComposeTheme(appearance = appearance) {
                    scheme = MaterialTheme.colorScheme
                }
            }
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
        return requireNotNull(scheme) { "Expected CockpitComposeTheme content to compose" }
    }

    @Test
    fun defaultTheme_isModern_andNightUsesDarkSchemeWithCustomSurfaceContainerLow() {
        val scheme = captureScheme()
        // MODERN NightAccent is 0xFFE0BD87 (whereas CLASSIC NTG_AMBER is 0xFFC4A77A)
        assertEquals(Color(0xFFE0BD87), scheme.primary)
        assertEquals(Color(0xFF090A0C), scheme.background)
        // Night surfaceContainerLow must be overridden to NightPanel (0xFF141416), not Material3 baseline
        assertEquals(Color(0xFF141416), scheme.surfaceContainerLow)
        assertEquals(scheme.surfaceContainer, scheme.surfaceContainerLow)
    }

    @Test
    fun dayAppearance_usesLightColorScheme_andOverridesSurfaceContainerLow() {
        val dayScheme = captureScheme(CockpitAppearance.DAY)
        val nightScheme = captureScheme(CockpitAppearance.NIGHT)

        assertEquals(Color(0xFF765B34), dayScheme.primary)
        assertEquals(Color(0xFFDBE0E2), dayScheme.background)
        assertEquals(Color(0xFFF0F2F1), dayScheme.surfaceContainerLow)
        assertEquals(dayScheme.surfaceContainer, dayScheme.surfaceContainerLow)
        // Material3 lightColorScheme uses a light error color (0xFFB3261E) vs darkColorScheme (0xFFF2B8B5)
        assertNotEquals(nightScheme.error, dayScheme.error)
        assertTrue(luminance(dayScheme.error) < luminance(nightScheme.error))
    }

    private fun luminance(color: Color): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue
}

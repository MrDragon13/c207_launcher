package com.c207.drive.ui.compose.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.c207.drive.settings.AccentTheme
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme

private fun argb(value: Int): Color = Color(0xFF000000.toInt() or value)

private val NightBackground = argb(0x090A0C)
private val NightSurface = argb(0x171719)
private val NightSurfaceVariant = argb(0x2A2928)
private val NightPanel = argb(0x141416)
private val NightPrimaryText = argb(0xF1EFEB)
private val NightSecondaryText = argb(0xCBC7C0)
private val NightMutedText = argb(0x9A9690)
private val NightOutline = argb(0x48433C)
private val NightAccent = argb(0xE0BD87)

private val DayBackground = argb(0xDBE0E2)
private val DaySurface = argb(0xE4E8E8)
private val DaySurfaceVariant = Color(0xFFFFFFFF.toInt())
private val DayPanel = argb(0xF0F2F1)
private val DayPrimaryText = argb(0x27303A)
private val DaySecondaryText = argb(0x4F5B66)
private val DayMutedText = argb(0x626F79)
private val DayOutline = argb(0xADB6BE)
private val DayAccent = argb(0x765B34)

@Composable
fun CockpitComposeTheme(
    theme: CockpitTheme = CockpitTheme.MODERN,
    appearance: CockpitAppearance = CockpitAppearance.NIGHT,
    accent: AccentTheme = AccentTheme.NTG_AMBER,
    content: @Composable () -> Unit
) {
    val day = appearance == CockpitAppearance.DAY
    val paletteAccent = if (day) DayAccent else NightAccent
    val activeAccent = if (theme == CockpitTheme.CLASSIC || accent != AccentTheme.NTG_AMBER) {
        Color(0xFF000000.toInt() or accent.hexColor)
    } else {
        paletteAccent
    }
    val onPrimary = if (day) DayPrimaryText else NightBackground
    val secondary = if (day) DaySecondaryText else NightSecondaryText
    val onSecondary = if (day) DaySurface else NightBackground
    val background = if (day) DayBackground else NightBackground
    val onBackground = if (day) DayPrimaryText else NightPrimaryText
    val surface = if (day) DaySurface else NightSurface
    val onSurface = if (day) DayPrimaryText else NightPrimaryText
    val surfaceVariant = if (day) DaySurfaceVariant else NightSurfaceVariant
    val onSurfaceVariant = if (day) DaySecondaryText else NightSecondaryText
    val outline = if (day) DayOutline else NightOutline
    val onTertiary = if (day) DayPrimaryText else NightBackground
    val surfaceContainer = if (day) DayPanel else NightPanel
    val surfaceContainerLow = if (day) DayPanel else NightPanel
    val colorScheme = if (day) {
        lightColorScheme(
            primary = activeAccent,
            onPrimary = onPrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            outline = outline,
            tertiary = activeAccent,
            onTertiary = onTertiary,
            surfaceContainer = surfaceContainer,
            surfaceContainerLow = surfaceContainerLow
        )
    } else {
        darkColorScheme(
            primary = activeAccent,
            onPrimary = onPrimary,
            secondary = secondary,
            onSecondary = onSecondary,
            background = background,
            onBackground = onBackground,
            surface = surface,
            onSurface = onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = onSurfaceVariant,
            outline = outline,
            tertiary = activeAccent,
            onTertiary = onTertiary,
            surfaceContainer = surfaceContainer,
            surfaceContainerLow = surfaceContainerLow
        )
    }
    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}

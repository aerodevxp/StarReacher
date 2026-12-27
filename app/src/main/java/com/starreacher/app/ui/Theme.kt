package com.starreacher.app.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// Night-sky palette: deep navy, starlight gold, cold star blue. Text is pure white so nothing
// falls into low-contrast grey against the starfield. Surface containers are all navy rather than
// Material's default purple-grey so cards, dialogs and menus match the space theme instead of
// looking like grey slabs.
internal val Starlight = Color(0xFFF2C879)
internal val StarBlue = Color(0xFF9FBFFF)
internal val Nebula = Color(0xFFC9B6FF)
private val Night = Color(0xFF080C16)
private val Ink = Color(0xFFFFFFFF)

private val DarkScheme = darkColorScheme(
    primary = Starlight,
    onPrimary = Color(0xFF241A04),
    primaryContainer = Color(0xFF3A2C0C),
    onPrimaryContainer = Color(0xFFFFE9BF),
    secondary = StarBlue,
    onSecondary = Color(0xFF0A1730),
    secondaryContainer = Color(0xFF1E2E52),
    onSecondaryContainer = Color(0xFFD9E4FF),
    tertiary = Nebula,
    onTertiary = Color(0xFF1C1033),
    tertiaryContainer = Color(0xFF33265C),
    onTertiaryContainer = Color(0xFFEFE6FF),
    background = Night,
    onBackground = Ink,
    surface = Color(0xFF0F1728),
    onSurface = Ink,
    surfaceVariant = Color(0xFF1B2540),
    onSurfaceVariant = Ink,
    surfaceTint = StarBlue,
    inverseSurface = Color(0xFFE4E9F7),
    inverseOnSurface = Color(0xFF141C2E),
    inversePrimary = Color(0xFF7A5B1A),
    outline = Color(0xFF4A5A82),
    outlineVariant = Color(0xFF2A3859),
    error = Color(0xFFF29B9B),
    onError = Color(0xFF3A0A0C),
    errorContainer = Color(0xFF4A1F22),
    onErrorContainer = Color(0xFFFFDAD9),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF1C2740),
    surfaceDim = Color(0xFF060A13),
    surfaceContainerLowest = Color(0xFF0A0F1B),
    surfaceContainerLow = Color(0xFF0D1424),
    surfaceContainer = Color(0xFF101A2E),
    surfaceContainerHigh = Color(0xFF15203A),
    surfaceContainerHighest = Color(0xFF1A2746),
)

@Composable
fun StarReacherTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme) {
        CompositionLocalProvider(LocalContentColor provides DarkScheme.onBackground, content = content)
    }
}

package com.starreacher.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Night-sky palette: deep navy, starlight gold, cold star blue.
private val Starlight = Color(0xFFF2C879)
private val StarBlue = Color(0xFF9FBFFF)
private val Nebula = Color(0xFFC9B6FF)
private val Night = Color(0xFF080C16)

private val DarkScheme = darkColorScheme(
    primary = Starlight,
    onPrimary = Color(0xFF241A04),
    primaryContainer = Color(0xFF3A2C0C),
    onPrimaryContainer = Color(0xFFFFE9BF),
    secondary = StarBlue,
    onSecondary = Color(0xFF0A1730),
    tertiary = Nebula,
    background = Night,
    onBackground = Color(0xFFE9EEF8),
    surface = Color(0xFF101828),
    onSurface = Color(0xFFE9EEF8),
    surfaceVariant = Color(0xFF1B2540),
    onSurfaceVariant = Color(0xFFA9B6D0),
    outline = Color(0xFF36446A),
    error = Color(0xFFF29B9B),
)

@Composable
fun StarReacherTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}

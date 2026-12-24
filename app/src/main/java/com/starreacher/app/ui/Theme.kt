package com.starreacher.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Accent = Color(0xFF9CCC65)

private val DarkScheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF10160A),
    secondary = Color(0xFF80CBC4),
    onSecondary = Color(0xFF0A1A19),
    background = Color(0xFF0F1418),
    onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF141B21),
    onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF1E262E),
    onSurfaceVariant = Color(0xFFB4C0CC),
    outline = Color(0xFF3A4652),
    error = Color(0xFFEF9A9A),
)

@Composable
fun StarreacherTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkScheme, content = content)
}

package com.ameer.amizok.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// AMIZOK signature palette: midnight navy, electric coral and aqua.
private val AmizokColors = darkColorScheme(
    primary = Color(0xFFFF477E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4A1835),
    onPrimaryContainer = Color(0xFFFFD9E4),
    secondary = Color(0xFF55E4E8),
    onSecondary = Color(0xFF062A30),
    secondaryContainer = Color(0xFF123B45),
    onSecondaryContainer = Color(0xFFBDFBFA),
    tertiary = Color(0xFFB49AFF),
    onTertiary = Color(0xFF24144A),
    background = Color(0xFF080B14),
    onBackground = Color(0xFFF7F7FC),
    surface = Color(0xFF111522),
    onSurface = Color(0xFFF7F7FC),
    surfaceVariant = Color(0xFF202638),
    onSurfaceVariant = Color(0xFFB8C0D2),
    outline = Color(0xFF485168),
    error = Color(0xFFFF6B6B)
)

@Composable
fun AmizokTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AmizokColors, content = content)
}

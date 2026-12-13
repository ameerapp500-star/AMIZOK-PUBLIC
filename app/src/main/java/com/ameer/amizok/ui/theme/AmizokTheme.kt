package com.ameer.amizok.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// AMIZOK signature palette: deep charcoal with the original electric blue and green mark.
private val AmizokColors = darkColorScheme(
    primary = Color(0xFF25F4EE),
    onPrimary = Color(0xFF061011),
    primaryContainer = Color(0xFF12383A),
    onPrimaryContainer = Color(0xFFD8FFFF),
    secondary = Color(0xFFFE2C55),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF3B1722),
    onSecondaryContainer = Color(0xFFFFE1E8),
    tertiary = Color(0xFF35D6A2),
    onTertiary = Color(0xFF082B16),
    background = Color(0xFF08090D),
    onBackground = Color(0xFFF7F9FC),
    surface = Color(0xFF111820),
    onSurface = Color(0xFFF7F9FC),
    surfaceVariant = Color(0xFF202B35),
    onSurfaceVariant = Color(0xFFB8C6D2),
    outline = Color(0xFF405564),
    error = Color(0xFFFF6B6B)
)

@Composable
fun AmizokTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AmizokColors, content = content)
}

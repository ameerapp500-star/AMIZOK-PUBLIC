package com.ameer.amizok.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// AMIZOK signature palette: deep charcoal with the original electric blue and green mark.
private val AmizokColors = darkColorScheme(
    primary = Color(0xFF168CFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF123A58),
    onPrimaryContainer = Color(0xFFD9EEFF),
    secondary = Color(0xFF35D6A2),
    onSecondary = Color(0xFF062B24),
    secondaryContainer = Color(0xFF123F35),
    onSecondaryContainer = Color(0xFFC8FFEA),
    tertiary = Color(0xFF42E879),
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

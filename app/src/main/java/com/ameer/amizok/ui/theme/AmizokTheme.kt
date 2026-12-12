package com.ameer.amizok.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val AmizokColors = darkColorScheme(
    primary = Color(0xFFFF3158),
    secondary = Color(0xFF22D3EE),
    background = Color(0xFF08090D),
    surface = Color(0xFF11131A),
    onPrimary = Color.White,
    onBackground = Color.White,
    onSurface = Color.White
)

@Composable
fun AmizokTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AmizokColors, content = content)
}

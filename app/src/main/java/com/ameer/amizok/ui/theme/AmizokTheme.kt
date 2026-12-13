package com.ameer.amizok.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

// AMIZOK identity: midnight graphite, electric cyan, coral and soft mint.
private val AmizokColors = darkColorScheme(
    primary = Color(0xFF36E8E3),
    onPrimary = Color(0xFF052326),
    primaryContainer = Color(0xFF123B43),
    onPrimaryContainer = Color(0xFFD7FFFF),
    secondary = Color(0xFFFF5477),
    onSecondary = Color(0xFF2B0712),
    secondaryContainer = Color(0xFF421B2A),
    onSecondaryContainer = Color(0xFFFFE0E8),
    tertiary = Color(0xFF65E6B8),
    onTertiary = Color(0xFF06291D),
    background = Color(0xFF080B10),
    onBackground = Color(0xFFF4F7FA),
    surface = Color(0xFF111923),
    onSurface = Color(0xFFF4F7FA),
    surfaceVariant = Color(0xFF1B2935),
    onSurfaceVariant = Color(0xFFB5C5D1),
    outline = Color(0xFF354A59),
    outlineVariant = Color(0xFF263744),
    error = Color(0xFFFF7188),
    onError = Color(0xFF310611),
    surfaceTint = Color(0xFF36E8E3)
)

private val AmizokShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun AmizokTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AmizokColors,
        typography = Typography(),
        shapes = AmizokShapes,
        content = content
    )
}

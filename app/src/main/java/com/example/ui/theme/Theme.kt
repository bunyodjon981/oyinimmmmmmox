package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val StudioDarkColorScheme = darkColorScheme(
    primary = AccentCyan,
    onPrimary = Color(0xFF04131E),
    primaryContainer = Color(0xFF0E2F44),
    onPrimaryContainer = Color(0xFFBAE6FD),
    secondary = AccentIndigo,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFF20274A),
    onSecondaryContainer = Color(0xFFDDE2FF),
    tertiary = AccentGold,
    onTertiary = Color(0xFF1F1600),
    background = StudioVoid,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = StudioGlassBorder,
    error = AccentError,
    onError = Color(0xFF2D0606),
    errorContainer = AccentErrorContainer,
    onErrorContainer = Color(0xFFFECACA)
)

private val StudioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun MeshForgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioDarkColorScheme,
        typography = StudioTypography,
        shapes = StudioShapes,
        content = content
    )
}

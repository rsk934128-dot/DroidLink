package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldPrimary,
    onPrimary = EmeraldOnPrimary,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldPrimary,
    secondary = CyanSecondary,
    onSecondary = CyanOnSecondary,
    secondaryContainer = CyanContainer,
    onSecondaryContainer = CyanSecondary,
    tertiary = AmberTertiary,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberTertiary,
    error = CoralError,
    errorContainer = CoralContainer,
    onErrorContainer = CoralError,
    background = DeepCanvas,
    onBackground = TextPrimaryDark,
    surface = ElevatedSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = CardSurface,
    onSurfaceVariant = TextSecondaryDark,
    outline = BorderSlate
)

private val LightColorScheme = lightColorScheme(
    primary = EmeraldPrimaryLight,
    onPrimary = LightSurface,
    primaryContainer = EmeraldPrimary.copy(alpha = 0.16f),
    onPrimaryContainer = EmeraldPrimaryLight,
    secondary = CyanSecondaryLight,
    onSecondary = LightSurface,
    secondaryContainer = CyanSecondary.copy(alpha = 0.16f),
    onSecondaryContainer = CyanSecondaryLight,
    tertiary = AmberTertiary,
    error = CoralError,
    background = LightCanvas,
    onBackground = TextPrimaryLight,
    surface = LightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = LightCard,
    onSurfaceVariant = TextSecondaryLight,
    outline = BorderSlate.copy(alpha = 0.25f)
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun DroidLinkTheme(
    darkTheme: Boolean = true, // Tactical Midnight Console defaults to dark theme
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme || isSystemInDarkTheme()) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = scheme,
        typography = Typography,
        shapes = AppShapes,
        content = content
    )
}

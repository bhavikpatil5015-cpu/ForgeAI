package com.forge.ai.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ForgeDarkColors = darkColorScheme(
    primary = ElectricAmber,
    onPrimary = ForgeBackground,
    primaryContainer = ElectricAmberSoft,
    onPrimaryContainer = ForgeTextPrimary,
    secondary = ElectricAmber,
    onSecondary = ForgeBackground,
    secondaryContainer = ForgeSurfaceVariant,
    onSecondaryContainer = ForgeTextPrimary,
    background = ForgeBackground,
    onBackground = ForgeTextPrimary,
    surface = ForgeSurface,
    onSurface = ForgeTextPrimary,
    surfaceVariant = ForgeSurfaceVariant,
    onSurfaceVariant = ForgeTextSecondary,
    outline = ForgeHairline,
    error = ForgeError
)

@Composable
fun ForgeAITheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ForgeDarkColors,
        typography = ForgeTypography,
        content = content
    )
}

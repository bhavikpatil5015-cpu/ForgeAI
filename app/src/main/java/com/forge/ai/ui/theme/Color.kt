package com.forge.ai.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme

// Shared surfaces and foregrounds
val ForgeBackground: Color @Composable get() = MaterialTheme.colorScheme.background
val ForgeSurface: Color @Composable get() = MaterialTheme.colorScheme.surface
val ForgeSurfaceGlass = Color(0xC71C2631) // ~78% translucent
val ForgeComposerFill: Color @Composable get() = ForgeSurface
val ForgeUserBubble: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
val ForgeSurfaceVariant: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant

val ForgeHairline: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
val ForgeSpecular = Color(0x24FFFFFF)       // rgba(255, 255, 255, 0.14)
val ForgeBorder: Color @Composable get() = ForgeHairline

val ForgeBlue = Color(0xFF5B9EFF)
val ForgeBlueSoft = Color(0x245B9EFF)
val ForgeSuccess: Color @Composable get() = MaterialTheme.colorScheme.tertiary
val AgentCyan = ForgeBlue               // Unified accent with mode-specific iconography

val ForgeTextPrimary: Color @Composable get() = MaterialTheme.colorScheme.onSurface
val ForgeTextSecondary: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val ForgeTextMuted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

val ForgeError: Color @Composable get() = MaterialTheme.colorScheme.error
val ForgeWarning = Color(0xFFFBBF24)

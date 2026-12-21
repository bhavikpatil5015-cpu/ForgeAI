package com.forge.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

object ForgeAppearance {
    var showWelcome by mutableStateOf(true)
    var compact by mutableStateOf(false)
    var mode by mutableStateOf("Obsidian")
}
@Composable
fun ForgeAITheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("forge_appearance", 0) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ForgeAppearance.mode = prefs.getString("mode","Obsidian") ?: "Obsidian"
        ForgeAppearance.showWelcome = prefs.getBoolean("welcome",true)
        ForgeAppearance.compact = prefs.getBoolean("compact",false)
        loaded = true }
    LaunchedEffect(ForgeAppearance.mode, ForgeAppearance.showWelcome, ForgeAppearance.compact, loaded) { if (loaded) prefs.edit().putString("mode", ForgeAppearance.mode)
        .putBoolean("compact",ForgeAppearance.compact).putBoolean("welcome",ForgeAppearance.showWelcome).apply() }
    val dark = when (ForgeAppearance.mode) { "Obsidian" -> true; "Light" -> false; else -> isSystemInDarkTheme() }
    val colors = if (dark) darkColorScheme(
        primary = ForgeBlue, onPrimary = Color(0xFF07192E),
        background = Color(0xFF19212A), surface = Color(0xFF242D38),
        surfaceVariant = Color(0xFF303C49), onSurface = Color(0xFFF5F5F5),
        onBackground = Color(0xFFF5F5F5), onSurfaceVariant = Color(0xFFBEC9D7),
        outlineVariant = Color(0xFF485768), secondary = ForgeBlue, tertiary = Color(0xFF89E9A0)
    ) else lightColorScheme(
        primary = Color(0xFF2359A4), onPrimary = Color.White,
        background = Color(0xFFF7F7F8), surface = Color.White,
        surfaceVariant = Color(0xFFEDEDF0), onSurface = Color(0xFF202124),
        onBackground = Color(0xFF202124), onSurfaceVariant = Color(0xFF626267),
        outlineVariant = Color(0xFFE0E0E4), secondary = Color(0xFF2359A4), tertiary = Color(0xFF236836)
    )
    val view = androidx.compose.ui.platform.LocalView.current
    SideEffect {
        (context as? android.app.Activity)?.window?.let {
            androidx.core.view.WindowCompat.getInsetsController(it,view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    @Composable fun tint(color: Color) = androidx.compose.animation.animateColorAsState(
        color, androidx.compose.animation.core.tween(180), label = "Appearance").value
    MaterialTheme(colorScheme = colors.copy(background=tint(colors.background), surface=tint(colors.surface),
        surfaceVariant=tint(colors.surfaceVariant),onSurface=tint(colors.onSurface),onBackground=tint(colors.onBackground),
        onSurfaceVariant=tint(colors.onSurfaceVariant),outlineVariant=tint(colors.outlineVariant),
        secondaryContainer=ForgeBlue.copy(alpha=.13f), onSecondaryContainer=colors.onSurface,
        surfaceContainer=colors.surface, surfaceContainerHigh=colors.surfaceVariant,
        surfaceContainerLow=colors.surface, surfaceContainerHighest=colors.surfaceVariant,
        primaryContainer=ForgeBlue.copy(alpha=.15f),onPrimaryContainer=colors.onSurface), typography = ForgeTypography,
        shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(18.dp)), content = content)
}

package com.forge.ai.ui.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.platform.ForgePermissionType
import com.forge.ai.platform.PermissionHelper
import com.forge.ai.platform.PermissionRationaleSheet
import com.forge.ai.platform.PermissionRationaleState
import com.forge.ai.ui.components.ForgeCompactSwitch
import com.forge.ai.ui.theme.ElectricAmber
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: ForgeSettings,
    memoryCount: Int = 0,
    activeMcpCount: Int = 0,
    onBack: () -> Unit,
    onOpenMemory: () -> Unit = {},
    onOpenMcpServers: () -> Unit = {},
    onOpenHiddenAdvanced: () -> Unit,
    onToggleVoiceMode: (Boolean) -> Unit,
    onTogglePlanFirstMode: (Boolean) -> Unit = {},
    onUpdatePreferences: (
        language: String?,
        personalMemory: Boolean?,
        notificationsEnabled: Boolean?
    ) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val activity = context as? Activity
    var versionTapCount by remember { mutableIntStateOf(0) }
    var rationaleState by remember { mutableStateOf<PermissionRationaleState?>(null) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.values.any { it }
        if (granted) {
            onUpdatePreferences(null, null, true)
        } else {
            val permanent = !PermissionHelper.shouldShowRationale(activity, ForgePermissionType.NOTIFICATIONS)
            rationaleState = PermissionRationaleState(ForgePermissionType.NOTIFICATIONS, permanent)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = ForgeBackground,
                titleContentColor = ForgeTextPrimary
            ),
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            title = { Text("Settings", style = MaterialTheme.typography.titleLarge) }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Text(
                text = "PREFERENCES",
                style = MaterialTheme.typography.labelSmall,
                color = ForgeTextMuted,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
            )

            SettingSwitchRow(
                title = "Personal Memory",
                subtitle = "Remember preferences across conversations",
                checked = settings.personalMemory,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onUpdatePreferences(null, it, null)
                }
            )
            Hairline()

            SettingSwitchRow(
                title = "Plan-First Mode",
                subtitle = "Outline a short plan before multi-step tool or code tasks",
                checked = settings.planFirstMode,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTogglePlanFirstMode(it)
                }
            )
            Hairline()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenMemory()
                    }
                    .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Saved Memories", style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
                    Text("View, add, edit or clear remembered facts", style = MaterialTheme.typography.bodySmall, color = ForgeTextSecondary)
                }
                Text(
                    text = if (memoryCount > 0) "$memoryCount ›" else "Empty ›",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ElectricAmber
                )
            }
            Hairline()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenMcpServers()
                    }
                    .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("MCP Servers", style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
                    Text("Remote Streamable HTTP tool servers", style = MaterialTheme.typography.bodySmall, color = ForgeTextSecondary)
                }
                Text(
                    text = if (activeMcpCount > 0) "$activeMcpCount active ›" else "Configure ›",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ElectricAmber
                )
            }
            Hairline()

            SettingSwitchRow(
                title = "Voice Mode",
                subtitle = "Enable live voice input & read-aloud controls",
                checked = settings.liveVoiceMode,
                onCheckedChange = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleVoiceMode(it)
                }
            )
            Hairline()

            SettingSwitchRow(
                title = "Notifications",
                subtitle = "Notify when background tasks finish",
                checked = settings.notificationsEnabled,
                onCheckedChange = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (enabled && !PermissionHelper.isGranted(context, ForgePermissionType.NOTIFICATIONS)) {
                        notificationPermLauncher.launch(ForgePermissionType.NOTIFICATIONS.permissions)
                    } else {
                        onUpdatePreferences(null, null, enabled)
                    }
                }
            )
            Hairline()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val next = if (settings.language == "English") "Hinglish" else "English"
                        onUpdatePreferences(next, null, null)
                    }
                    .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Language", style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
                Text(settings.language, style = MaterialTheme.typography.bodyMedium, color = ElectricAmber)
            }
            Hairline()

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Appearance", style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
                Text("Obsidian", style = MaterialTheme.typography.bodyMedium, color = ForgeTextSecondary)
            }
            Hairline()

            Spacer(Modifier.weight(1f, fill = true))
            Spacer(Modifier.height(36.dp))

            // Secret 5-tap gesture on version footer opens hidden API/Model config
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        versionTapCount++
                        if (versionTapCount >= 5) {
                            versionTapCount = 0
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onOpenHiddenAdvanced()
                        }
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Forge AI v1.0",
                    style = MaterialTheme.typography.labelMedium,
                    color = ForgeTextMuted
                )
            }
        }
    }

    rationaleState?.let { state ->
        PermissionRationaleSheet(
            state = state,
            onDismiss = { rationaleState = null },
            onRetry = {
                rationaleState = null
                notificationPermLauncher.launch(ForgePermissionType.NOTIFICATIONS.permissions)
            },
            onOpenSettings = {
                rationaleState = null
                PermissionHelper.openAppSettings(context)
            }
        )
    }
}

@Composable
private fun Hairline() {
    HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ForgeTextSecondary)
        }
        ForgeCompactSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

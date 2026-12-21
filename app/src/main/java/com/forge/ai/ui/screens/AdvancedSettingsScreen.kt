package com.forge.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.forge.ai.domain.agent.AgentSkill
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.domain.model.McpServerRuntimeStatus
import com.forge.ai.ui.components.ForgeCompactSwitch
import com.forge.ai.ui.components.ForgeLabeledField
import com.forge.ai.ui.components.ForgeSlimSlider
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeError
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary
import com.forge.ai.ui.theme.ForgeWarning
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvancedSettingsScreen(
    settings: ForgeSettings,
    onBack: () -> Unit,
    onSave: (
        cdpEndpointUrl: String,
        googleMapsApiKey: String,
        systemPrompt: String,
        temperature: Float,
        maxAgentSteps: Int,
        googleCseApiKey: String,
        googleCseCx: String,
        onResult: (Boolean) -> Unit
    ) -> Unit,
    agentSkills: List<AgentSkill> = emptyList(),
    onToggleAgentSkill: (String) -> Unit = {},
    mcpServers: List<McpServerConfig> = emptyList(),
    mcpStatuses: Map<String, McpServerRuntimeStatus> = emptyMap(),
    onToggleMcpServer: (String, Boolean) -> Unit = { _, _ -> },
    onUpdateMcpToken: (String, String) -> Unit = { _, _ -> },
    onSaveGoogleCse: (apiKey: String, cx: String) -> Unit = { _, _ -> }
) {
    var googleCseApiKey by remember(settings.googleCseApiKey) { mutableStateOf(settings.googleCseApiKey) }
    var googleCseCx by remember(settings.googleCseCx) { mutableStateOf(settings.googleCseCx) }
    var systemPrompt by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }
    var temperature by remember(settings.temperature) { mutableFloatStateOf(settings.temperature) }
    var maxSteps by remember(settings.maxAgentSteps) { mutableIntStateOf(settings.maxAgentSteps) }
    var savedFlash by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current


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
            title = { Text("Agent settings", style = MaterialTheme.typography.titleLarge) },
            actions = {
                TextButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSave(
                            settings.cdpEndpointUrl,
                            settings.googleMapsApiKey,



                            systemPrompt,
                            temperature,
                            maxSteps,
                            googleCseApiKey,
                            googleCseCx,
                            { success -> savedFlash = success; saveFailed = !success }
                        )
                    }
                ) {
                    Text(if (savedFlash) "Saved" else if (saveFailed) "Save failed" else "Save", color = ForgeBlue)
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
        ) {
            if (agentSkills.isNotEmpty()) {
                var showSkillsSection by remember { mutableStateOf(false) }
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSkillsSection = !showSkillsSection }
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activeCount = agentSkills.count { it.enabled }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Agent Skills ($activeCount/${agentSkills.size} active)",
                            style = MaterialTheme.typography.bodyLarge,
                            color = ForgeTextPrimary
                        )
                        Text(
                            "Instructions matched to relevant requests",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForgeTextSecondary
                        )
                    }
                    Text(
                        text = if (showSkillsSection) "Hide" else "Expand",
                        style = MaterialTheme.typography.labelMedium,
                        color = ForgeBlue
                    )
                }
                if (showSkillsSection) {
                    agentSkills.forEach { skill ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(skill.name, style = MaterialTheme.typography.bodyMedium, color = ForgeTextPrimary)
                                Text(skill.description, style = MaterialTheme.typography.bodySmall, color = ForgeTextSecondary)
                            }
                            ForgeCompactSwitch(
                                checked = skill.enabled,
                                onCheckedChange = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleAgentSkill(skill.id)
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)

            var showConnectorsSection by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showConnectorsSection = !showConnectorsSection }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Internet & Connectors", style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
                    Text("Google CSE, DeepWiki, Tavily/Exa & GitHub MCP", style = MaterialTheme.typography.bodySmall, color = ForgeTextSecondary)
                }
                Text(
                    text = if (showConnectorsSection) "Hide" else "Expand",
                    style = MaterialTheme.typography.labelMedium,
                    color = ForgeBlue
                )
            }
            if (showConnectorsSection) {
                ForgeLabeledField(
                    label = "Google Custom Search API Key (Optional)",
                    value = googleCseApiKey,
                    onValueChange = { googleCseApiKey = it; savedFlash = false },
                    placeholder = "AIza...",
                    isPassword = true
                )
                Spacer(Modifier.height(10.dp))
                ForgeLabeledField(
                    label = "Google Search Engine ID (cx)",
                    value = googleCseCx,
                    onValueChange = { googleCseCx = it; savedFlash = false },
                    placeholder = "e.g. 0123456789abcdef"
                )
                Text(
                    text = "100 free queries/day; key-less fallback works automatically if blank.",
                    style = MaterialTheme.typography.labelSmall,
                    color = ForgeTextMuted,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)
                )

                val connectorOrder = listOf("deepwiki", "tavily_mcp", "exa_mcp", "github_official")
                connectorOrder.mapNotNull { id -> mcpServers.firstOrNull { it.id == id } }.forEach { server ->
                    val status = mcpStatuses[server.id]
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                val statusText = when {
                                    server.id == "deepwiki" && (status?.connected == true) ->
                                        "Auto-connected · ${status.toolCount} tools"
                                    server.id == "deepwiki" -> "Not connected · ${server.url}"
                                    status?.connected == true -> "Connected · ${status.toolCount} tools"
                                    else -> server.url
                                }
                                Text(server.name, style = MaterialTheme.typography.bodyMedium, color = ForgeTextPrimary)
                                Text(statusText, style = MaterialTheme.typography.bodySmall, color = ForgeTextSecondary)
                            }
                            ForgeCompactSwitch(
                                checked = server.enabled,
                                onCheckedChange = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleMcpServer(server.id, it)
                                }
                            )
                        }
                        if (server.requiresAuth) {
                            var tokenDraft by remember(server.id, server.encryptedToken) { mutableStateOf("") }
                            Spacer(Modifier.height(6.dp))
                            ForgeLabeledField(
                                label = if (server.encryptedToken.isNotBlank()) "${server.name} Key (Saved)" else "${server.name} API Key / PAT",
                                value = tokenDraft,
                                onValueChange = { tokenDraft = it },
                                placeholder = if (server.id == "github_official") "ghp_... (read-only PAT)" else "Paste API key",
                                isPassword = true,
                                trailing = {
                                    if (tokenDraft.isNotBlank()) {
                                        Text(
                                            text = "Apply",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ForgeBlue,
                                            modifier = Modifier.clickable {
                                                onUpdateMcpToken(server.id, tokenDraft)
                                                tokenDraft = ""
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
            Spacer(Modifier.height(14.dp))

            ForgeLabeledField(
                label = "Global context",
                value = systemPrompt,
                onValueChange = { systemPrompt = it; savedFlash = false },
                singleLine = false,
                minLines = 2,
                maxLines = 4
            )
            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Creativity (Temperature)", style = MaterialTheme.typography.labelMedium, color = ForgeTextSecondary)
                Text(String.format("%.2f", temperature), style = MaterialTheme.typography.labelMedium, color = ForgeBlue)
            }
            Spacer(Modifier.height(4.dp))
            ForgeSlimSlider(
                value = temperature,
                onValueChange = { temperature = it; savedFlash = false },
                valueRange = 0f..1.2f
            )
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Max Agent Steps", style = MaterialTheme.typography.labelMedium, color = ForgeTextSecondary)
                Text("$maxSteps", style = MaterialTheme.typography.labelMedium, color = ForgeBlue)
            }
            Spacer(Modifier.height(4.dp))
            ForgeSlimSlider(
                value = maxSteps.toFloat(),
                onValueChange = { maxSteps = it.roundToInt().coerceIn(2, 15); savedFlash = false },
                valueRange = 2f..15f
            )

            Spacer(Modifier.height(24.dp))
        }
    }
}

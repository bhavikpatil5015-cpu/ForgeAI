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
import com.forge.ai.data.remote.ConnectionTestResult
import com.forge.ai.domain.agent.AgentSkill
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.domain.model.McpServerRuntimeStatus
import com.forge.ai.domain.model.NvidiaModelPreset
import com.forge.ai.domain.model.ProviderCatalog
import com.forge.ai.ui.components.ForgeCompactSwitch
import com.forge.ai.ui.components.ForgeLabeledField
import com.forge.ai.ui.components.ForgeSlimSlider
import com.forge.ai.ui.theme.ElectricAmber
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
    availableModels: List<NvidiaModelPreset>,
    primaryTestResult: ConnectionTestResult?,
    isTestingPrimary: Boolean,
    backupTestResult: ConnectionTestResult?,
    isTestingBackup: Boolean,
    shellBridgeTestResult: ConnectionTestResult?,
    isTestingShellBridge: Boolean,
    onBack: () -> Unit,
    onRefreshModels: () -> Unit,
    onSave: (
        apiKey: String,
        baseUrl: String,
        autoFailoverEnabled: Boolean,
        failoverApiKey: String,
        failoverBaseUrl: String,
        failoverModel: String,
        agentBackendUrl: String,
        forgeIdeUrl: String,
        cdpEndpointUrl: String,
        googleMapsApiKey: String,
        shellBridgeEnabled: Boolean,
        shellBridgeUrl: String,
        shellBridgeToken: String,
        selectedModel: String,
        systemPrompt: String,
        temperature: Float,
        maxAgentSteps: Int
    ) -> Unit,
    onTestPrimaryConnection: (apiKey: String, baseUrl: String, model: String) -> Unit,
    onTestBackupConnection: (apiKey: String, baseUrl: String, model: String) -> Unit,
    onTestShellBridge: (url: String, token: String) -> Unit,
    onClearStatus: () -> Unit,
    agentSkills: List<AgentSkill> = emptyList(),
    onToggleAgentSkill: (String) -> Unit = {},
    mcpServers: List<McpServerConfig> = emptyList(),
    mcpStatuses: Map<String, McpServerRuntimeStatus> = emptyMap(),
    onToggleMcpServer: (String, Boolean) -> Unit = { _, _ -> },
    onUpdateMcpToken: (String, String) -> Unit = { _, _ -> },
    onSaveGoogleCse: (apiKey: String, cx: String) -> Unit = { _, _ -> }
) {
    var apiKey by remember(settings.apiKey) { mutableStateOf(settings.apiKey) }
    var googleCseApiKey by remember(settings.googleCseApiKey) { mutableStateOf(settings.googleCseApiKey) }
    var googleCseCx by remember(settings.googleCseCx) { mutableStateOf(settings.googleCseCx) }
    var baseUrl by remember(settings.baseUrl) { mutableStateOf(settings.baseUrl) }
    var autoFailover by remember(settings.autoFailoverEnabled) { mutableStateOf(settings.autoFailoverEnabled) }
    var failoverApiKey by remember(settings.failoverApiKey) { mutableStateOf(settings.failoverApiKey) }
    var failoverBaseUrl by remember(settings.failoverBaseUrl) { mutableStateOf(settings.failoverBaseUrl) }
    var failoverModel by remember(settings.failoverModel) { mutableStateOf(settings.failoverModel) }
    var shellBridgeEnabled by remember(settings.shellBridgeEnabled) { mutableStateOf(settings.shellBridgeEnabled) }
    var shellBridgeUrl by remember(settings.shellBridgeUrl) { mutableStateOf(settings.shellBridgeUrl) }
    var shellBridgeToken by remember(settings.shellBridgeToken) { mutableStateOf(settings.shellBridgeToken) }
    var showShellSection by remember { mutableStateOf(settings.shellBridgeEnabled) }
    var selectedModel by remember(settings.selectedModel) { mutableStateOf(settings.selectedModel) }
    var systemPrompt by remember(settings.systemPrompt) { mutableStateOf(settings.systemPrompt) }
    var temperature by remember(settings.temperature) { mutableFloatStateOf(settings.temperature) }
    var maxSteps by remember(settings.maxAgentSteps) { mutableIntStateOf(settings.maxAgentSteps) }
    var showKey by remember { mutableStateOf(false) }
    var savedFlash by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(Unit) { onClearStatus() }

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
            title = { Text("Advanced (Model & API)", style = MaterialTheme.typography.titleLarge) },
            actions = {
                TextButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onSave(
                            apiKey,
                            baseUrl,
                            autoFailover,
                            failoverApiKey,
                            failoverBaseUrl,
                            failoverModel,
                            settings.agentBackendUrl,
                            settings.forgeIdeUrl,
                            settings.cdpEndpointUrl,
                            settings.googleMapsApiKey,
                            shellBridgeEnabled,
                            shellBridgeUrl,
                            shellBridgeToken,
                            selectedModel,
                            systemPrompt,
                            temperature,
                            maxSteps
                        )
                        onSaveGoogleCse(googleCseApiKey, googleCseCx)
                        savedFlash = true
                    }
                ) {
                    Text(if (savedFlash) "Saved" else "Save", color = ElectricAmber)
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Text(
                text = "PRIMARY FREE AI PROVIDER",
                style = MaterialTheme.typography.labelSmall,
                color = ForgeTextMuted,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ProviderCatalog.presets.forEach { provider ->
                    val active = baseUrl.trimEnd('/') == provider.baseUrl
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (active) ElectricAmber.copy(alpha = 0.14f) else ForgeSurface,
                        border = BorderStroke(1.dp, if (active) ElectricAmber else ForgeHairline),
                        modifier = Modifier.clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            baseUrl = provider.baseUrl
                            selectedModel = provider.defaultModel
                            // Prevent same-provider failover confusion
                            if (failoverBaseUrl.trimEnd('/') == provider.baseUrl) {
                                val other = ProviderCatalog.presets.firstOrNull { it.baseUrl != provider.baseUrl }
                                if (other != null) {
                                    failoverBaseUrl = other.baseUrl
                                    failoverModel = other.defaultModel
                                }
                            }
                            savedFlash = false
                        }
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                            Text(
                                text = provider.displayName,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (active) ElectricAmber else ForgeTextPrimary
                            )
                            Text(
                                text = provider.freeTierNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = ForgeTextSecondary
                            )
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
            }
            if (baseUrl.trimEnd('/') == ProviderCatalog.OPENROUTER_BASE_URL) {
                val orPreset = ProviderCatalog.presets.firstOrNull { it.id == "openrouter" }
                if (orPreset != null) {
                    Text(
                        text = "OPENROUTER FREE MODELS",
                        style = MaterialTheme.typography.labelSmall,
                        color = ForgeTextMuted,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        orPreset.recommendedModels.forEach { modelId ->
                            val isSel = selectedModel == modelId
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSel) ElectricAmber.copy(alpha = 0.14f) else ForgeSurface,
                                border = BorderStroke(1.dp, if (isSel) ElectricAmber else ForgeHairline),
                                modifier = Modifier.clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedModel = modelId
                                    savedFlash = false
                                }
                            ) {
                                Text(
                                    text = modelId,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSel) ElectricAmber else ForgeTextPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
            ForgeLabeledField(
                label = "Primary API Key",
                value = apiKey,
                onValueChange = { apiKey = it; savedFlash = false },
                placeholder = "nvapi-xxxxxxxxxxxxxxxx",
                isPassword = !showKey,
                trailing = {
                    Icon(
                        imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = "Toggle key visibility",
                        tint = ForgeTextSecondary,
                        modifier = Modifier
                            .size(20.dp)
                            .clickable { showKey = !showKey }
                    )
                }
            )
            Spacer(Modifier.height(14.dp))
            ForgeLabeledField(
                label = "Base URL",
                value = baseUrl,
                onValueChange = { baseUrl = it; savedFlash = false },
                placeholder = "https://integrate.api.nvidia.com/v1"
            )
            Spacer(Modifier.height(10.dp))
            ConnectionTestRow(
                isTesting = isTestingPrimary,
                result = primaryTestResult,
                onClick = { onTestPrimaryConnection(apiKey, baseUrl, selectedModel) }
            )
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Automatic Failover", style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
                    Text("Switch to backup provider on rate-limit or error", style = MaterialTheme.typography.bodyMedium, color = ForgeTextSecondary)
                }
                ForgeCompactSwitch(
                    checked = autoFailover,
                    onCheckedChange = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        autoFailover = it
                        savedFlash = false
                    }
                )
            }
            if (autoFailover) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ProviderCatalog.presets.forEach { provider ->
                        val active = failoverBaseUrl.trimEnd('/') == provider.baseUrl
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (active) ElectricAmber.copy(alpha = 0.14f) else ForgeSurface,
                            border = BorderStroke(1.dp, if (active) ElectricAmber else ForgeHairline),
                            modifier = Modifier.clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                failoverBaseUrl = provider.baseUrl
                                failoverModel = provider.defaultModel
                                savedFlash = false
                            }
                        ) {
                            Text(
                                text = provider.displayName,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) ElectricAmber else ForgeTextPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(16.dp))
                }
                ForgeLabeledField(
                    label = "Backup API Key",
                    value = failoverApiKey,
                    onValueChange = { failoverApiKey = it; savedFlash = false },
                    placeholder = "sk-or-v1-... / nvapi-...",
                    isPassword = true
                )
                Spacer(Modifier.height(10.dp))
                ForgeLabeledField(
                    label = "Backup Base URL",
                    value = failoverBaseUrl,
                    onValueChange = { failoverBaseUrl = it; savedFlash = false },
                    placeholder = "https://integrate.api.nvidia.com/v1"
                )
                Spacer(Modifier.height(10.dp))
                ForgeLabeledField(
                    label = "Backup Model ID",
                    value = failoverModel,
                    onValueChange = { failoverModel = it; savedFlash = false },
                    placeholder = "moonshotai/kimi-k3.1-pro"
                )
                Spacer(Modifier.height(10.dp))
                ConnectionTestRow(
                    isTesting = isTestingBackup,
                    result = backupTestResult,
                    onClick = { onTestBackupConnection(failoverApiKey, failoverBaseUrl, failoverModel) }
                )
            }
            Spacer(Modifier.height(14.dp))
            HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showShellSection = !showShellSection }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Termux Shell Bridge", style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
                    Text("Optional local Termux runner (127.0.0.1:8765)", style = MaterialTheme.typography.bodySmall, color = ForgeTextSecondary)
                }
                Text(
                    text = if (showShellSection) "Hide" else "Expand",
                    style = MaterialTheme.typography.labelMedium,
                    color = ElectricAmber
                )
            }
            if (showShellSection) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Enable Shell Bridge", style = MaterialTheme.typography.bodyMedium, color = ForgeTextPrimary)
                    ForgeCompactSwitch(
                        checked = shellBridgeEnabled,
                        onCheckedChange = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            shellBridgeEnabled = it
                            savedFlash = false
                        }
                    )
                }
                ForgeLabeledField(
                    label = "Bridge URL",
                    value = shellBridgeUrl,
                    onValueChange = { shellBridgeUrl = it; savedFlash = false },
                    placeholder = "http://127.0.0.1:8765"
                )
                Spacer(Modifier.height(10.dp))
                ForgeLabeledField(
                    label = "Shared Auth Token",
                    value = shellBridgeToken,
                    onValueChange = { shellBridgeToken = it; savedFlash = false },
                    placeholder = "Generate or paste token",
                    isPassword = true,
                    trailing = {
                        Text(
                            text = "Generate",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricAmber,
                            modifier = Modifier.clickable {
                                val bytes = ByteArray(16)
                                java.security.SecureRandom().nextBytes(bytes)
                                shellBridgeToken = bytes.joinToString("") { "%02x".format(it) }
                                savedFlash = false
                            }
                        )
                    }
                )
                Spacer(Modifier.height(10.dp))
                ConnectionTestRow(
                    isTesting = isTestingShellBridge,
                    result = shellBridgeTestResult,
                    onClick = { onTestShellBridge(shellBridgeUrl, shellBridgeToken) }
                )
            }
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
                            "Auto-injected SKILL.md prompts matched by keyword",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForgeTextSecondary
                        )
                    }
                    Text(
                        text = if (showSkillsSection) "Hide" else "Expand",
                        style = MaterialTheme.typography.labelMedium,
                        color = ElectricAmber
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
                    color = ElectricAmber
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
                                    server.id == "deepwiki" -> "Auto-connected (${server.url})"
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
                                            color = ElectricAmber,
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Active Model (${availableModels.size} live)",
                    style = MaterialTheme.typography.bodyLarge,
                    color = ForgeTextPrimary
                )
                TextButton(onClick = onRefreshModels) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = ElectricAmber, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Refresh", color = ElectricAmber)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                availableModels.forEach { preset ->
                    val active = selectedModel == preset.id
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (active) ElectricAmber.copy(alpha = 0.14f) else ForgeSurface,
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (active) ElectricAmber else ForgeHairline
                        ),
                        modifier = Modifier.clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedModel = preset.id
                            savedFlash = false
                        }
                    ) {
                        Text(
                            text = preset.displayName,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (active) ElectricAmber else ForgeTextPrimary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
                Spacer(Modifier.width(20.dp))
            }

            Spacer(Modifier.height(10.dp))
            ForgeLabeledField(
                label = "Model ID",
                value = selectedModel,
                onValueChange = { selectedModel = it; savedFlash = false },
                placeholder = "moonshotai/kimi-k3.1-pro"
            )
            Spacer(Modifier.height(14.dp))
            ForgeLabeledField(
                label = "System Prompt",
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
                Text(String.format("%.2f", temperature), style = MaterialTheme.typography.labelMedium, color = ElectricAmber)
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
                Text("$maxSteps", style = MaterialTheme.typography.labelMedium, color = ElectricAmber)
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

@Composable
private fun ConnectionTestRow(
    isTesting: Boolean,
    result: ConnectionTestResult?,
    onClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ForgeSurface,
            border = BorderStroke(0.5.dp, ForgeHairline),
            modifier = Modifier.clickable(enabled = !isTesting, onClick = onClick)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = ElectricAmber
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Testing...", style = MaterialTheme.typography.labelMedium, color = ForgeTextSecondary)
                } else {
                    Text("Test Connection", style = MaterialTheme.typography.labelMedium, color = ElectricAmber)
                }
            }
        }
        if (result != null) {
            Spacer(Modifier.height(8.dp))
            val chipColor = when {
                result.isSuccess -> androidx.compose.ui.graphics.Color(0xFF34D399)
                result.statusCode == 429 -> ForgeWarning
                else -> ForgeError
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = chipColor.copy(alpha = 0.14f),
                border = BorderStroke(0.5.dp, chipColor.copy(alpha = 0.45f))
            ) {
                Text(
                    text = result.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = chipColor,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
    }
}

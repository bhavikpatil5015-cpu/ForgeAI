package com.forge.ai.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.forge.ai.domain.model.McpApprovalMode
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.domain.model.McpServerRuntimeStatus
import com.forge.ai.ui.components.ForgeCompactSwitch
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeError
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

private val ConnectedGreen = Color(0xFF34D399)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpServersScreen(
    servers: List<McpServerConfig>,
    statuses: Map<String, McpServerRuntimeStatus>,
    onBack: () -> Unit,
    onToggleServer: (id: String, enabled: Boolean) -> Unit,
    onToggleApproval: (id: String) -> Unit,
    onUpdateToken: (id: String, token: String) -> Unit,
    onOAuth:(McpServerConfig,String)->Unit,
    onRefreshTools: (id: String) -> Unit,
    onAddCustomServer: (name: String, url: String, token: String) -> Unit,
    onDeleteCustomServer: (id: String) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var showAddDialog by remember { mutableStateOf(false) }
    var editingTokenServer by remember { mutableStateOf<McpServerConfig?>(null) }
    var tokenBuffer by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ForgeBackground)
            .navigationBarsPadding()
    ) {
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
            title = { Text("MCP Servers", style = MaterialTheme.typography.titleLarge) },
            actions = {
                IconButton(
                    onClick = { showAddDialog = true },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Custom Server", tint = ForgeBlue)
                }
            }
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text(
                    text = "REMOTE STREAMABLE HTTP SERVERS",
                    style = MaterialTheme.typography.labelSmall,
                    color = ForgeTextMuted,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                )
            }

            items(servers, key = { it.id }) { server ->
                val status = statuses[server.id]
                val dotColor = when {
                    !server.enabled -> ForgeTextMuted
                    status?.connected == true -> ConnectedGreen
                    status?.lastError != null -> ForgeError
                    else -> ForgeBlue
                }
                val statusLabel = when {
                    !server.enabled -> "Disabled"
                    status?.connected == true -> "Connected • ${status.toolCount} tools • ${status.latencyMs} ms"
                    status?.lastError != null -> "Offline • ${status.lastError.take(36)}"
                    else -> "Connecting..."
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ForgeSurface,
                    border = BorderStroke(0.5.dp, ForgeHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(dotColor)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = server.name,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = ForgeTextPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = server.url,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = ForgeTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (status?.connected == true) ConnectedGreen else ForgeTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            ForgeCompactSwitch(
                                checked = server.enabled,
                                onCheckedChange = { enabled ->
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleServer(server.id, enabled)
                                }
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isAsk = server.approvalMode == McpApprovalMode.ASK_BEFORE_RUNNING
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isAsk) ForgeBlue.copy(alpha = 0.14f) else ForgeBackground,
                                border = BorderStroke(0.5.dp, if (isAsk) ForgeBlue.copy(alpha = 0.5f) else ForgeHairline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onToggleApproval(server.id)
                                    }
                            ) {
                                Text(
                                    text = if (isAsk) "Approval: Ask" else "Approval: Auto",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isAsk) ForgeBlue else ForgeTextSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }

                            if (server.requiresAuth || !server.isBuiltIn) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = ForgeBackground,
                                    border = BorderStroke(0.5.dp, ForgeHairline),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            editingTokenServer = server
                                            tokenBuffer = ""
                                        }
                                ) {
                                    Text(
                                        text = if (server.encryptedToken.isNotBlank()) "Token Saved" else "Add Token",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (server.encryptedToken.isNotBlank()) ConnectedGreen else ForgeBlue,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.weight(1f))

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ForgeBackground,
                                border = BorderStroke(0.5.dp, ForgeHairline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onRefreshTools(server.id)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = ForgeBlue, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Test Tools", style = MaterialTheme.typography.labelSmall, color = ForgeBlue, maxLines = 1, softWrap = false)
                                }
                            }

                            if (!server.isBuiltIn) {
                                IconButton(
                                    onClick = { onDeleteCustomServer(server.id) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = ForgeTextMuted, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("https://") }
        var token by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = ForgeSurface,
            title = { Text("Add Custom MCP Server", color = ForgeTextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    McpDialogField("Name", name, { name = it }, "My MCP Server")
                    McpDialogField("Streamable HTTP URL", url, { url = it }, "https://example.com/mcp")
                    McpDialogField("Bearer Token (Optional)", token, { token = it }, "ghp_... / secret", isSecret = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank() && url.isNotBlank()) {
                        onAddCustomServer(name, url, token)
                    }
                    showAddDialog = false
                }) {
                    Text("Add", color = ForgeBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text("Cancel", color = ForgeTextSecondary)
                }
            }
        )
    }

    editingTokenServer?.let { srv ->
        var client by remember(srv.id) { mutableStateOf(srv.publicClient) }
        AlertDialog(
            onDismissRequest = { editingTokenServer = null },
            containerColor = ForgeSurface,
            title = { Text("${srv.name} Token", color = ForgeTextPrimary) },
            text = {
                Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    McpDialogField("Bearer token · Keystore",tokenBuffer,{tokenBuffer=it},"Paste token...",isSecret=true)
                    if (srv.enabled) {
                        McpDialogField("OAuth public client ID",client,{client=it},"Registered client ID")
                        Text("Callback com.forge.ai:/mcp/oauth",color=ForgeTextSecondary)
                        TextButton(enabled=client.isNotBlank(),onClick={
                            onOAuth(srv,client.trim())
                            editingTokenServer=null
                            tokenBuffer=""
                        }) { Text("Connect with OAuth",color=ForgeBlue) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateToken(srv.id, tokenBuffer)
                    editingTokenServer = null
                }) {
                    Text("Save", color = ForgeBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTokenServer = null }) {
                    Text("Cancel", color = ForgeTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun McpDialogField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isSecret: Boolean = false
) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = ForgeTextMuted)
        Spacer(Modifier.height(4.dp))
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = ForgeBackground,
            border = BorderStroke(0.5.dp, ForgeHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(modifier = Modifier.padding(10.dp)) {
                if (value.isEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodySmall, color = ForgeTextMuted)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = ForgeTextPrimary),
                    cursorBrush = SolidColor(ForgeBlue),
                    visualTransformation = if (isSecret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

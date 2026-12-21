package com.forge.ai.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.forge.ai.data.remote.ForgeCloudAccount
import com.forge.ai.data.remote.ForgeCloudSync
import com.forge.ai.data.remote.SyncStatus
import com.forge.ai.ui.theme.ForgeSuccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountsSheet(
    account: ForgeCloudAccount,
    sync: ForgeCloudSync,
    displayName: String,
    online: Boolean,
    kadoStatus: String,
    kadoClientId: String,
    kadoNotice: String?,
    initialCard: String?,
    scope: CoroutineScope,
    onConnectKado: () -> Unit,
    onSaveKadoClientId: (String) -> Unit,
    onDisconnectKado: () -> Unit,
    onDismiss: () -> Unit
) {
    val identity by account.identity.collectAsStateWithLifecycle()
    val busy by account.busy.collectAsStateWithLifecycle()
    val syncState by sync.state.collectAsStateWithLifecycle()
    val owner = identity?.id
    val access by account.access.collectAsStateWithLifecycle()
    val currentSync = syncState.takeIf { it.owner == owner && owner != null }
    var expanded by rememberSaveable(initialCard) { mutableStateOf(initialCard) }
    var showSync by rememberSaveable { mutableStateOf(false) }
    val cloudStatus = when {
        !online || access.offlineVerified -> "Offline access"
        access.connected && access.owner == owner -> "Connected"
        else -> "Connecting"
    }
    val syncStatus = when {
        currentSync == null -> null
        !currentSync.enabled -> "Sync off"
        !online || !access.connected -> SyncStatus.OFFLINE.label
        else -> currentSync.status?.label
    }
    val connection = if (kadoStatus == "Not connected") "Disconnected"
        else kadoStatus.removePrefix("Kado ").replaceFirstChar { it.uppercase() }

    MaterialTheme(colorScheme = ForgeAccountColors, typography = MaterialTheme.typography) {
        ModalBottomSheet(onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                .padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showSync) IconButton({ showSync = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to accounts")
                    }
                    Text(if (showSync) "Cloud Sync" else "Accounts",
                        Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    IconButton(onDismiss) { Icon(Icons.Outlined.Close, "Close accounts") }
                }
    
                if (showSync) {
                    val enabled = currentSync?.enabled == true
                    Column(Modifier.fillMaxWidth().accountGlass(RoundedCornerShape(22.dp)).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(72.dp).accountGlass(CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Cloud, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(if (enabled) "Sync is on" else "Sync is off", style = MaterialTheme.typography.titleLarge)
                        if (enabled && syncStatus != null) AccountStatus("Status", syncStatus, syncStatus == SyncStatus.SYNCED.label)
                        currentSync?.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        if (owner == null || currentSync == null) Text("Connect Forge Cloud to manage sync.")
                    }
                    if (owner != null && currentSync != null) {
                        Column(Modifier.fillMaxWidth().accountGlass(RoundedCornerShape(20.dp)).padding(14.dp)) {
                            ConsentRow("Automatic sync", "Restore cloud history and sync new chat text and preferences. Existing device chats stay private.",
                                enabled) { value -> scope.launch { sync.setEnabled(owner, value) } }
                            if (enabled) {
                                HorizontalDivider()
                                ConsentRow("Sync memory", "Sync new saved memories and restore cloud memories for this account.",
                                    currentSync.memoryEnabled) { value -> scope.launch { sync.setMemoryEnabled(owner, value) } }
                            }
                        }
                    }
                } else {
                    AccountCard("Forge Cloud", Icons.Outlined.Cloud, cloudStatus, syncStatus, expanded == "cloud",
                        { expanded = if (expanded == "cloud") null else "cloud" },
                        initials = displayName.takeIf { owner != null }?.trim()?.firstOrNull()?.uppercase()) {
                        Text(displayName, style = MaterialTheme.typography.titleMedium)
                        identity?.email?.let { Text(it) }
                        access.message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        currentSync?.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        if (online && !access.connected) TextButton(account::retryConnection) { Text("Retry connection") }
                        var editing by rememberSaveable { mutableStateOf(false) }
                        var name by rememberSaveable(displayName) { mutableStateOf(displayName) }
                        if (editing && owner != null) {
                            OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(),
                                label = { Text("Display name") }, singleLine = true)
                            TextButton({
                                scope.launch { sync.setDisplayName(owner, name.trim()) }
                                editing = false
                            }, enabled = name.isNotBlank() && name.trim() != displayName) { Text("Save name") }
                        } else {
                            TextButton({ editing = true }, enabled = currentSync != null) { Text("Edit display name") }
                        }
                        TextButton({ scope.launch { account.logout(online) } }, enabled = !busy) {
                            Text("Sign out")
                        }
                    }
                    AccountCard("Kado", Icons.Outlined.Memory, connection,
                        null, expanded == "kado", { expanded = if (expanded == "kado") null else "kado" }) {
                        var settings by rememberSaveable { mutableStateOf(false) }
                        if (kadoStatus != "Connected") {
                            if (kadoStatus == "Not connected") {
                                Text("Connect Kado to send messages and use AI features.",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            Button(onConnectKado, enabled = online && kadoStatus != "Restoring session") { Text("Connect Kado") }
                        }
                        TextButton({ settings = !settings }) { Text(if (settings) "Hide settings" else "Settings") }
                        if (settings) {
                            var clientId by remember(kadoClientId) { mutableStateOf(kadoClientId) }
                            OutlinedTextField(clientId, { clientId = it }, Modifier.fillMaxWidth(),
                                label = { Text("Public Client ID") }, singleLine = true)
                            TextButton({ onSaveKadoClientId(clientId) }, enabled = clientId.trim() != kadoClientId) {
                                Text("Save Client ID")
                            }
                            kadoNotice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                        if (kadoStatus != "Not connected") TextButton(onDisconnectKado) { Text("Sign out") }
                    }
                    AccountShortcut("Cloud Sync", Icons.Outlined.Sync, Modifier.fillMaxWidth()) { showSync = true }
                }
            }
        }
    }
}

@Composable
private fun AccountCard(
    title: String, icon: ImageVector, status: String, sync: String?, expanded: Boolean,
    onToggle: () -> Unit, initials: String? = null, content: @Composable ColumnScope.() -> Unit
) {
    Box(Modifier.fillMaxWidth().accountGlass(RoundedCornerShape(20.dp))) {
        Column(Modifier.animateContentSize()) {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (expanded) "Collapse" else "Expand", onClick = onToggle)
                .padding(13.dp), horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = .15f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (initials == null) Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
                    else Text(initials, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(status, style = MaterialTheme.typography.bodySmall,
                        color = if (status == "Connected") ForgeSuccess else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            sync?.let {
                AccountStatus("Cloud sync", it, it == SyncStatus.SYNCED.label, Modifier.padding(horizontal = 14.dp))
            }
            if (expanded) {
                HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
            }
        }
    }
}

@Composable
private fun AccountStatus(label: String, value: String, positive: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.bodySmall,
                color = if (positive) ForgeSuccess else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AccountShortcut(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.accountGlass(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null)
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ConsentRow(label: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onChange, modifier = Modifier.semantics { contentDescription = label })
    }
}


@Composable
private fun Modifier.accountGlass(shape: Shape): Modifier = clip(shape)
    .background(Color(0xFF242424), shape)
    .border(1.dp, Color(0xFF383838), shape)

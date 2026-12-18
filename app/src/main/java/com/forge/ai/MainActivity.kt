package com.forge.ai

import android.animation.ObjectAnimator
import android.os.Bundle
import android.view.View
import android.view.animation.OvershootInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.forge.ai.domain.model.ChatHistoryHelper
import com.forge.ai.domain.model.ChatSession
import com.forge.ai.ui.screens.AdvancedSettingsScreen
import com.forge.ai.ui.screens.ChatScreen
import com.forge.ai.ui.screens.McpServersScreen
import com.forge.ai.ui.screens.MemoryScreen
import com.forge.ai.ui.screens.SettingsScreen
import com.forge.ai.ui.state.ForgeViewModel
import com.forge.ai.ui.theme.ElectricAmber
import com.forge.ai.ui.theme.ForgeAITheme
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        splashScreen.setOnExitAnimationListener { splashProvider ->
            val iconView = splashProvider.iconView
            val rootView = splashProvider.view
            val scaleX = ObjectAnimator.ofFloat(iconView, View.SCALE_X, 1f, 1.15f).apply {
                duration = 280L
                interpolator = OvershootInterpolator(1.2f)
            }
            val scaleY = ObjectAnimator.ofFloat(iconView, View.SCALE_Y, 1f, 1.15f).apply {
                duration = 280L
                interpolator = OvershootInterpolator(1.2f)
            }
            val fadeOut = ObjectAnimator.ofFloat(rootView, View.ALPHA, 1f, 0f).apply {
                duration = 320L
                doOnEnd { splashProvider.remove() }
            }
            scaleX.start()
            scaleY.start()
            fadeOut.start()
        }
        enableEdgeToEdge()
        setContent {
            ForgeAITheme {
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding(),
                    color = ForgeBackground
                ) {
                    ForgeRootApp()
                }
            }
        }
    }
}

@Composable
fun ForgeRootApp(vm: ForgeViewModel = viewModel()) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val uiState by vm.uiState.collectAsState()
    val agentSkills by vm.agentSkills.collectAsState()
    val settings by vm.settings.collectAsState()
    val availableModels by vm.liveModels.collectAsState()
    val sessions by vm.sessions.collectAsState()
    val memories by vm.memories.collectAsState()
    val mcpServers by vm.mcpServers.collectAsState()
    val mcpStatuses by vm.mcpStatuses.collectAsState()
    val pendingMcpApproval by vm.pendingMcpApproval.collectAsState()
    val isOnline by vm.isOnline.collectAsState()
    val activeWebView by vm.activeWebView.collectAsState()
    val pendingConfirmation by vm.pendingBrowserConfirmation.collectAsState()

    var drawerSearch by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<ChatSession?>(null) }
    var renameBuffer by remember { mutableStateOf("") }
    val drawerSnackbar = remember { SnackbarHostState() }

    val grouped = remember(sessions, drawerSearch) {
        ChatHistoryHelper.filterAndGroupSessions(sessions, drawerSearch)
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = ForgeSurface) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Forge AI",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = ForgeTextPrimary
                        )
                        IconButton(
                            onClick = {
                                vm.startNewChat()
                                scope.launch { drawerState.close() }
                            },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "New chat", tint = ElectricAmber)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ForgeBackground,
                        border = BorderStroke(0.5.dp, ForgeHairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = null,
                                tint = ForgeTextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(modifier = Modifier.weight(1f)) {
                                if (drawerSearch.isEmpty()) {
                                    Text(
                                        "Search chats...",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ForgeTextMuted
                                    )
                                }
                                BasicTextField(
                                    value = drawerSearch,
                                    onValueChange = { drawerSearch = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = ForgeTextPrimary),
                                    cursorBrush = SolidColor(ElectricAmber),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    LazyColumn(modifier = Modifier.weight(1f)) {
                        if (grouped.isEmpty) {
                            item {
                                DrawerSectionTitle("RECENT CHATS")
                                Row(
                                    modifier = Modifier.padding(vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Default.ChatBubbleOutline,
                                        contentDescription = null,
                                        tint = ForgeTextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        if (drawerSearch.isBlank()) "No saved chats yet" else "No matching chats",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = ForgeTextMuted
                                    )
                                }
                            }
                        } else {
                            val sections = listOf(
                                "PINNED" to grouped.pinned,
                                "TODAY" to grouped.today,
                                "YESTERDAY" to grouped.yesterday,
                                "PREVIOUS 7 DAYS" to grouped.previous7Days,
                                "OLDER" to grouped.older
                            )
                            sections.forEach { (sectionTitle, list) ->
                                if (list.isNotEmpty()) {
                                    item(key = "hdr_$sectionTitle") { DrawerSectionTitle(sectionTitle) }
                                    items(list, key = { it.id }) { session ->
                                        DrawerSessionRow(
                                            session = session,
                                            selected = session.id == uiState.currentSession.id,
                                            onClick = {
                                                vm.loadSession(session)
                                                scope.launch { drawerState.close() }
                                            },
                                            onTogglePin = { vm.togglePinSession(session.id) },
                                            onRename = {
                                                renameTarget = session
                                                renameBuffer = session.title
                                            },
                                            onDelete = {
                                                vm.deleteSession(session.id)
                                                scope.launch {
                                                    val res = drawerSnackbar.showSnackbar(
                                                        message = "Deleted \"${session.title}\"",
                                                        actionLabel = "Undo"
                                                    )
                                                    if (res == SnackbarResult.ActionPerformed) {
                                                        vm.restoreSession(session)
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SnackbarHost(hostState = drawerSnackbar)

                    HorizontalDivider(thickness = 0.5.dp, color = ForgeHairline)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch { drawerState.close() }
                                navController.navigate("settings")
                            }
                            .padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = null,
                            tint = ForgeTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Text("Settings", style = MaterialTheme.typography.bodyLarge, color = ForgeTextPrimary)
                    }
                }
            }
        }
    ) {
        NavHost(
            navController = navController,
            startDestination = "chat",
            enterTransition = {
                slideInHorizontally(initialOffsetX = { it / 4 }, animationSpec = tween(240)) +
                    fadeIn(animationSpec = tween(220))
            },
            exitTransition = {
                slideOutHorizontally(targetOffsetX = { -it / 6 }, animationSpec = tween(220)) +
                    fadeOut(animationSpec = tween(180))
            },
            popEnterTransition = {
                slideInHorizontally(initialOffsetX = { -it / 4 }, animationSpec = tween(240)) +
                    fadeIn(animationSpec = tween(220))
            },
            popExitTransition = {
                slideOutHorizontally(targetOffsetX = { it / 4 }, animationSpec = tween(220)) +
                    fadeOut(animationSpec = tween(180))
            }
        ) {
            composable("chat") {
                ChatScreen(
                    uiState = uiState,
                    settings = settings,
                    isOnline = isOnline,
                    activeWebView = activeWebView,
                    pendingConfirmation = pendingConfirmation,
                    onResolveConfirmation = { vm.resolveBrowserConfirmation(it) },
                    pendingMcpApproval = pendingMcpApproval,
                    onResolveMcpApproval = { vm.resolveMcpApproval(it) },
                    onToggleWebAccess = { vm.toggleWebAccess() },
                    onRememberMessage = { vm.addMemory(it) },
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onOpenSettings = { navController.navigate("settings") },
                    onConfigureApiKey = { navController.navigate("advanced_settings") },
                    onNewChat = { vm.startNewChat() },
                    onAttachFile = { name, content -> vm.attachFileToWorkspace(name, content) },
                    onSendMessage = { text, images -> vm.sendMessage(text, images) },
                    onToggleLiveVoiceMode = { vm.setLiveVoiceMode(it) },
                    onRegenerate = { vm.regenerateLastResponse() },
                    onStopGeneration = { vm.stopGeneration() }
                )
            }
            composable("settings") {
                SettingsScreen(
                    settings = settings,
                    memoryCount = memories.size,
                    activeMcpCount = mcpServers.count { it.enabled },
                    onBack = { navController.popBackStack() },
                    onOpenMemory = { navController.navigate("memory") },
                    onOpenMcpServers = { navController.navigate("mcp_servers") },
                    onOpenHiddenAdvanced = { navController.navigate("advanced_settings") },
                    onToggleVoiceMode = { vm.setLiveVoiceMode(it) },
                    onTogglePlanFirstMode = { vm.setPlanFirstMode(it) },
                    onUpdatePreferences = { lang, mem, notif ->
                        vm.updateProfileAndPreferences(null, lang, mem, notif)
                    }
                )
            }
            composable("memory") {
                MemoryScreen(
                    memories = memories,
                    memoryEnabled = settings.personalMemory,
                    onBack = { navController.popBackStack() },
                    onToggleEnabled = { vm.updateProfileAndPreferences(null, null, it, null) },
                    onAddMemory = { vm.addMemory(it) },
                    onUpdateMemory = { id, content -> vm.updateMemory(id, content) },
                    onDeleteMemory = { vm.deleteMemory(it) },
                    onClearAll = { vm.clearAllMemories() }
                )
            }
            composable("mcp_servers") {
                McpServersScreen(
                    servers = mcpServers,
                    statuses = mcpStatuses,
                    onBack = { navController.popBackStack() },
                    onToggleServer = { id, enabled -> vm.toggleMcpServer(id, enabled) },
                    onToggleApproval = { id -> vm.toggleMcpApproval(id) },
                    onUpdateToken = { id, token -> vm.updateMcpToken(id, token) },
                    onRefreshTools = { id -> vm.refreshMcpServerTools(id) },
                    onAddCustomServer = { name, url, token -> vm.addCustomMcpServer(name, url, token) },
                    onDeleteCustomServer = { id -> vm.deleteCustomMcpServer(id) }
                )
            }
            composable("advanced_settings") {
                AdvancedSettingsScreen(
                    settings = settings,
                    availableModels = availableModels,
                    primaryTestResult = uiState.primaryTestResult,
                    isTestingPrimary = uiState.isTestingPrimary,
                    backupTestResult = uiState.backupTestResult,
                    isTestingBackup = uiState.isTestingBackup,
                    shellBridgeTestResult = uiState.shellBridgeTestResult,
                    isTestingShellBridge = uiState.isTestingShellBridge,
                    onBack = { navController.popBackStack() },
                    onRefreshModels = { vm.refreshLiveModels() },
                    onSave = { key, url, autoFailover, fKey, fUrl, fModel, backendUrl, forgeIdeUrl, cdpUrl, mapsKey, shEnabled, shUrl, shToken, model, prompt, temp, steps ->
                        vm.saveSettings(
                            key, url, autoFailover, fKey, fUrl, fModel,
                            backendUrl, forgeIdeUrl, cdpUrl, mapsKey,
                            shEnabled, shUrl, shToken, model, prompt, temp, steps
                        )
                    },
                    onTestPrimaryConnection = { key, url, model ->
                        vm.testPrimaryConnection(key, url, model)
                    },
                    onTestBackupConnection = { key, url, model ->
                        vm.testBackupConnection(key, url, model)
                    },
                    onTestShellBridge = { url, token ->
                        vm.testShellBridge(url, token)
                    },
                    onClearStatus = { vm.clearConnectionStatus() },
                    agentSkills = agentSkills,
                    onToggleAgentSkill = { vm.toggleAgentSkill(it) },
                    mcpServers = mcpServers,
                    mcpStatuses = mcpStatuses,
                    onToggleMcpServer = { id, enabled -> vm.toggleMcpServer(id, enabled) },
                    onUpdateMcpToken = { id, token -> vm.updateMcpToken(id, token) },
                    onSaveGoogleCse = { key, cx -> vm.saveGoogleCseSettings(key, cx) }
                )
            }
        }
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = ForgeSurface,
            title = { Text("Rename Chat", color = ForgeTextPrimary) },
            text = {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = ForgeBackground,
                    border = BorderStroke(0.5.dp, ForgeHairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    BasicTextField(
                        value = renameBuffer,
                        onValueChange = { renameBuffer = it },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ForgeTextPrimary),
                        cursorBrush = SolidColor(ElectricAmber),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (renameBuffer.isNotBlank()) {
                        vm.renameSession(target.id, renameBuffer)
                    }
                    renameTarget = null
                }) {
                    Text("Save", color = ElectricAmber)
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = ForgeTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun DrawerSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = ForgeTextMuted,
        modifier = Modifier.padding(top = 16.dp, bottom = 6.dp)
    )
}

@Composable
private fun DrawerSessionRow(
    session: ChatSession,
    selected: Boolean,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0xFF171A21) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (session.isPinned) {
                Icon(
                    imageVector = Icons.Default.PushPin,
                    contentDescription = "Pinned",
                    tint = ElectricAmber,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(7.dp))
            } else if (selected) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(ElectricAmber)
                )
                Spacer(Modifier.width(9.dp))
            }
            Text(
                text = session.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = Color(0xFFE5E7EB),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box {
            IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(34.dp)) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = "Chat actions",
                    tint = ForgeTextMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text(if (session.isPinned) "Unpin" else "Pin") },
                    onClick = {
                        menuExpanded = false
                        onTogglePin()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Rename") },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Delete") },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

package com.forge.ai

import android.os.Bundle
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.forge.ai.ui.components.ForgeRoundAction
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import com.forge.ai.domain.model.ForgeMode
import com.forge.ai.ui.components.forgePress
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
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Groups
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
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.forge.ai.domain.model.ChatHistoryHelper
import com.forge.ai.domain.model.ChatSession
import com.forge.ai.ui.screens.AdvancedSettingsScreen
import com.forge.ai.ui.screens.ChatScreen
import com.forge.ai.ui.screens.ForgeTeamScreen
import com.forge.ai.ui.screens.McpServersScreen
import com.forge.ai.ui.screens.MemoryScreen
import com.forge.ai.ui.screens.SettingsScreen
import com.forge.ai.ui.screens.AccountsSheet
import com.forge.ai.data.remote.ForgeCloudAccount
import com.forge.ai.ui.state.ForgeViewModel
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeAITheme
import com.forge.ai.ui.theme.ForgeStar
import com.forge.ai.ui.theme.forgeBackdrop
import com.forge.ai.ui.theme.forgeGlass
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private var recovering = false

    private fun handleKadoCallback(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme=="com.forge.ai" && uri.path=="/mcp/oauth") {
            val app=application as ForgeApplication
            lifecycleScope.launch {
                try {
                    app.mcpClient.finishOAuth(uri,app.mcpServersRepository)
                    android.widget.Toast.makeText(app,"Connected. Tap Test Tools to refresh.",android.widget.Toast.LENGTH_LONG).show()
                } catch (cancel:kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_:Exception) { android.widget.Toast.makeText(app,"MCP connection failed",android.widget.Toast.LENGTH_SHORT).show() }
            }
            return
        }
        if (uri.scheme == "com.forge.ai") lifecycleScope.launch {
            (application as ForgeApplication).kadoAuth.completeCallback(uri)
        }
    }

    private fun handleCloudCallback(intent: Intent?) {
        if (intent?.data?.scheme != ForgeCloudAccount.SCHEME) return
        val app = application as ForgeApplication
        app.handleCloudCallback(intent)
        setIntent(Intent(this, MainActivity::class.java))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (recovering) return
        lifecycleScope.launch {
            (application as ForgeApplication).initialization.await()
            handleKadoCallback(intent)
            handleCloudCallback(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val trace = com.forge.ai.data.remote.StartupTrace
        val report = trace.pendingReport()
        if (report != null) {
            recovering = true
            setTheme(android.R.style.Theme_Material_NoActionBar)
            // Do not restore a potentially broken Compose hierarchy into the recovery screen.
            super.onCreate(null)
            showStartupRecovery(report) {
                if (trace.retry()) recreate()
                else android.widget.Toast.makeText(this, "Could not reset crash report", android.widget.Toast.LENGTH_LONG).show()
            }
            return
        }
        trace.stage("activity.create")
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        var ready = false
        splash.setKeepOnScreenCondition { !ready }
        val launchIntent = intent
        lifecycleScope.launch {
            (application as ForgeApplication).initialization.await()
            handleKadoCallback(launchIntent)
            handleCloudCallback(launchIntent)
            trace.stage("compose.start")
            setContent { ForgeAuthGate() }
            ready = true
        }
    }
}

@Composable
private fun ForgeAuthGate() {
    val application = androidx.compose.ui.platform.LocalContext.current.applicationContext as ForgeApplication
    val account = application.cloudAccount
    val session by account.startup.collectAsStateWithLifecycle()
    val verifiedOwner = (session as? com.forge.ai.data.remote.StartupSession.Authenticated)?.owner
    if (verifiedOwner == null) {
        val online by application.networkMonitor.isOnlineFlow.collectAsStateWithLifecycle(false)
        com.forge.ai.ui.screens.ForgeAuthScreen(account, session, online, application.applicationScope)
    } else androidx.compose.runtime.key(verifiedOwner) {
        ForgeAITheme {
            Surface(Modifier.fillMaxSize().systemBarsPadding(), color = ForgeBackground) {
                ForgeRootApp()
            }
        }
    }
}

@Composable
private fun ForgeRootApp(vm: ForgeViewModel = viewModel()) {
    androidx.compose.runtime.LaunchedEffect(Unit) { com.forge.ai.data.remote.StartupTrace.stage("chat.navigation") }
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val agentSkills by vm.agentSkills.collectAsStateWithLifecycle()
    val teamTasks by vm.teamTasks.collectAsStateWithLifecycle()
    val activeTeamTask by vm.activeTeamTask.collectAsStateWithLifecycle()
    val pendingTeamApproval by vm.pendingTeamApproval.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val application = androidx.compose.ui.platform.LocalContext.current.applicationContext as ForgeApplication
    var accountCard by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    fun openAccounts(card: String = "") {
        accountCard = card
        scope.launch { drawerState.close() }
    }
    val kadoStatus by application.kadoAuth.status.collectAsStateWithLifecycle()
    var kadoGuideShown by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val kadoClientId by application.kadoAuth.clientId.collectAsStateWithLifecycle()
    val sessions by vm.sessions.collectAsStateWithLifecycle()
    val memories by vm.memories.collectAsStateWithLifecycle()
    val mcpServers by vm.mcpServers.collectAsStateWithLifecycle()
    val mcpStatuses by vm.mcpStatuses.collectAsStateWithLifecycle()
    val pendingMcpApproval by vm.pendingMcpApproval.collectAsStateWithLifecycle()
    val isOnline by vm.isOnline.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(kadoStatus, isOnline) {
        val needsKado = kadoStatus == "Not connected" || kadoStatus == "Kado session expired"
        if (!kadoGuideShown && isOnline && needsKado) {
            kadoGuideShown = true
            if (accountCard == null) accountCard = "kado"
        }
    }
    val activeWebView by vm.activeWebView.collectAsStateWithLifecycle()
    val pendingConfirmation by vm.pendingBrowserConfirmation.collectAsStateWithLifecycle()

    var drawerSearch by remember { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    var searching by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    androidx.compose.runtime.LaunchedEffect(drawerState.currentValue) {
        if (drawerState.isClosed && searching) focusManager.clearFocus()
    }
    var renameTarget by remember { mutableStateOf<ChatSession?>(null) }
    var renameBuffer by remember { mutableStateOf("") }
    val drawerSnackbar = remember { SnackbarHostState() }

    var filter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("All") }
    var filterMenu by remember { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }
    fun openSettings(section:String="") {
        scope.launch { drawerState.close() }
        navController.navigate("settings?section="+android.net.Uri.encode(section)) { launchSingleTop=true }
    }
    val query = drawerSearch
    val category = filter
    val grouped by androidx.compose.runtime.produceState(
        com.forge.ai.domain.model.GroupedChatHistory(), sessions, query, category
    ) {
        val snapshot = sessions
        if (query.isNotBlank()) kotlinx.coroutines.delay(150)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            ChatHistoryHelper.filterAndGroupSessions(snapshot.filter {
                when(category) {
                    "Pinned" -> it.isPinned
                    "Agent" -> it.mode==ForgeMode.AGENT
                    "Assistant" -> it.mode==ForgeMode.ASSISTANT
                    else -> true
                }
            }, query)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        scrimColor=Color.Black.copy(alpha=.58f),
        drawerContent = {
            ModalDrawerSheet(modifier=Modifier.fillMaxWidth(.82f),drawerContainerColor=ForgeSurface,
                drawerShape=RoundedCornerShape(topEnd=24.dp,bottomEnd=24.dp)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .forgeBackdrop()
                        .navigationBarsPadding().imePadding()
                        .padding(horizontal=14.dp,vertical=8.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(bottom=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        ForgeStar(Modifier.size(28.dp))
                        Text("Forge AI", Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleLarge)
                        ForgeRoundAction(Icons.Outlined.EditNote,"New chat") {
                            vm.startNewChat()
                            navController.popBackStack("chat",false)
                            scope.launch { drawerState.close() }
                        }
                    }
                    Box(Modifier.fillMaxWidth().forgeGlass(RoundedCornerShape(16.dp))) {
                        Row(Modifier.heightIn(min=48.dp).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Search,null,Modifier.size(18.dp),tint=ForgeTextMuted)
                            BasicTextField(drawerSearch,{drawerSearch=it},singleLine=true,
                                modifier=Modifier.weight(1f).focusRequester(searchFocus).onFocusChanged { searching = it.isFocused }.padding(start=6.dp),
                                textStyle=MaterialTheme.typography.bodyMedium.copy(color=ForgeTextPrimary),
                                cursorBrush=SolidColor(ForgeBlue),decorationBox={ field ->
                                    Box(Modifier.fillMaxWidth().padding(vertical=10.dp)) {
                                        if(drawerSearch.isBlank()) Text("Search",color=ForgeTextMuted,style=MaterialTheme.typography.bodyMedium)
                                        field()
                                    }
                                })
                            if (searching || drawerSearch.isNotEmpty()) {
                                IconButton({
                                    drawerSearch = ""
                                    focusManager.clearFocus()
                                }) { Icon(Icons.Outlined.Close, "Close search", Modifier.size(20.dp)) }
                            }
                        }
                    }
                    if (!searching) Box(Modifier.padding(top = 10.dp).forgeGlass(RoundedCornerShape(18.dp))) {
                        Column {
                            listOf("Forge Dev Team" to Icons.Outlined.Groups,"Workspace" to Icons.Outlined.FolderOpen,
                                "Accounts" to Icons.Outlined.AccountCircle).forEachIndexed { i,(label,icon) ->
                                if(i>0) HorizontalDivider(Modifier.padding(start=50.dp),.5.dp,ForgeHairline)
                                Row(Modifier.fillMaxWidth().forgePress {
                                    when(i) {
                                        0 -> { scope.launch { drawerState.close() }; navController.navigate("forge_team") {launchSingleTop=true} }
                                        1 -> openSettings("Workspace & Files")
                                        else -> openAccounts()
                                    }
                                }.heightIn(min=48.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Icon(icon,null,Modifier.size(20.dp))
                                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (label == "Accounts") Text(settings.profileName,
                                            style = MaterialTheme.typography.labelSmall, color = ForgeTextMuted,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Icon(Icons.Outlined.ChevronRight,null,Modifier.size(18.dp),tint=ForgeTextMuted)
                                }
                            }
                        }
                    }
                    Box {
                        Row(Modifier.heightIn(min=48.dp).forgePress { filterMenu=true }.padding(horizontal=8.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(if(filter=="All") "All chats" else filter,style=MaterialTheme.typography.titleMedium)
                            Icon(Icons.Outlined.ExpandMore,"Conversation filters")
                        }
                        DropdownMenu(filterMenu,{filterMenu=false}) {
                            listOf("All","Pinned","Assistant","Agent").forEach { name ->
                                DropdownMenuItem({Text(if(name=="All") "All chats" else name)},
                                    {filter=name;filterMenu=false},trailingIcon={if(filter==name) Icon(Icons.Outlined.Check,null)})
                            }
                        }
                    }

                    LazyColumn(modifier = Modifier.weight(1f)) {
                        if (grouped.isEmpty) {
                            item {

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
                                        if (drawerSearch.isBlank() && filter=="All") "No saved chats yet" else "No matching chats",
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
                                                navController.popBackStack("chat",false)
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

                    if (!searching) Row(Modifier.fillMaxWidth().padding(top=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        val syncState by application.cloudSync.state.collectAsStateWithLifecycle()
                        Row(Modifier.weight(1f).heightIn(min = 48.dp).forgePress { openAccounts("cloud") },
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(36.dp).background(ForgeBlue.copy(alpha = .35f), CircleShape),
                                contentAlignment = Alignment.Center) {
                                Text(settings.profileName.trim().take(1).uppercase().ifEmpty { "F" })
                            }
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(settings.profileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (syncState.enabled) "Cloud sync on" else "Accounts",
                                    style = MaterialTheme.typography.labelSmall, color = ForgeTextMuted)
                            }
                        }
                        Box {
                            ForgeRoundAction(Icons.Outlined.MoreVert,"Sidebar options") {overflow=true}
                            DropdownMenu(overflow,{ overflow=false }) {
                                DropdownMenuItem({Text("Current chat")},{overflow=false;navController.popBackStack("chat",false);scope.launch {drawerState.close()} })
                                listOf("Appearance","Memory & History","MCP & Connections").forEach { name ->
                                    DropdownMenuItem({ Text(name) },{ overflow=false; openSettings(name) })
                                }
                            }
                        }
                        ForgeRoundAction(Icons.Outlined.Settings,"Settings") { openSettings() }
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
                    kadoConnected = kadoStatus == "Connected",
                    onSetMode = { vm.setMode(it) },
                    isOnline = isOnline,
                    activeWebView = activeWebView,
                    pendingConfirmation = pendingConfirmation,
                    onResolveConfirmation = { vm.resolveBrowserConfirmation(it) },
                    pendingMcpApproval = pendingMcpApproval,
                    onResolveMcpApproval = { requestId, approved -> vm.resolveMcpApproval(requestId, approved) },
                    onChooseCortex = vm::chooseCortex,
                    onCycleTools=vm::cycleToolsAccess,
                    onRenameChat = { renameTarget=uiState.currentSession; renameBuffer=uiState.currentSession.title },
                    onPinChat = { vm.togglePinSession(uiState.currentSession.id) },
                    onToggleWebAccess = { vm.toggleWebAccess() },
                    onRememberMessage = { vm.addMemory(it) },
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                    onSearchChats = {
                        scope.launch {
                            drawerState.open()
                            searchFocus.requestFocus()
                        }
                    },
                    onOpenSettings = { openSettings() },
                    onConfigureApiKey = { openAccounts("kado") },
                    onNewChat = { vm.startNewChat() },
                    onSendMessage = { text, images, files -> vm.sendMessage(text, images, files) },
                    onToggleLiveVoiceMode = { vm.setLiveVoiceMode(it) },
                    onRegenerate = { vm.regenerateLastResponse() },
                    onStopGeneration = { vm.stopGeneration() },
                    onPauseDevelopment = { vm.pauseDevelopment() },
                    onResumeDevelopment = { vm.resumeDevelopment() }
                )
            }
            composable("settings?section={section}",arguments=listOf(androidx.navigation.navArgument("section") {
                type=androidx.navigation.NavType.StringType
                defaultValue=""
            })) { entry ->
                val files by vm.workspaceFiles.collectAsStateWithLifecycle()
                SettingsScreen(
                    initialPage=entry.arguments?.getString("section").orEmpty().ifBlank { null },
                    files=files,
                    canResume=uiState.developmentPaused && !uiState.isGenerating,
                    onTools=vm::cycleToolsAccess,
                    onSpeed=vm::setReasoningSpeed,
                    onCortex=vm::chooseCortex,
                    webEnabled=uiState.webAccessEnabled,
                    onWeb=vm::toggleWebAccess,
                    onTeam={ navController.navigate("forge_team") },
                    onHistory={ navController.popBackStack("chat",false); scope.launch { drawerState.open() } },
                    session=uiState.currentSession,
                    onResume={ navController.popBackStack("chat",false); vm.resumeDevelopment() },
                    agentSkills = agentSkills,
                    onToggleSkill = vm::toggleAgentSkill,
                    settings = settings,
                    memoryCount = memories.size,
                    activeMcpCount = mcpServers.count { it.enabled },
                    onBack = { navController.popBackStack() },
                    onOpenAccounts = { openAccounts() },
                    onOpenMemory = { navController.navigate("memory") },
                    onOpenMcpServers = { navController.navigate("mcp_servers") },
                    onOpenHiddenAdvanced = { navController.navigate("advanced_settings") },
                    onToggleVoiceMode = vm::setLiveVoiceMode,
                    cortexSummary = uiState.cortexSummary,
                    onClearExperience = if (!uiState.isGenerating && uiState.currentSession.experiences.isNotEmpty()) vm::clearExperience else null,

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
                    onOAuth = { server,client ->
                        scope.launch {
                            try {
                                val login=application.mcpClient.beginOAuth(server,client)
                                application.startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse(login)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (cancel:kotlinx.coroutines.CancellationException) { throw cancel }
                            catch (_:Exception) { android.widget.Toast.makeText(application,"Same-origin OAuth with PKCE unavailable",android.widget.Toast.LENGTH_LONG).show() }
                        }
                    },
                    onRefreshTools = { id -> vm.refreshMcpServerTools(id) },
                    onAddCustomServer = { name, url, token -> vm.addCustomMcpServer(name, url, token) },
                    onDeleteCustomServer = { id -> vm.deleteCustomMcpServer(id) }
                )
            }
            composable("advanced_settings") {
                AdvancedSettingsScreen(
                    settings = settings,
                    onBack = { navController.popBackStack() },
                    onSave = { cdpUrl, mapsKey, prompt, temp, steps, cseKey, cseCx, onResult ->
                        vm.saveSettings(cdpUrl, mapsKey, prompt, temp, steps, cseKey, cseCx, onResult)
                    },
                    agentSkills = agentSkills,
                    onToggleAgentSkill = { vm.toggleAgentSkill(it) },
                    mcpServers = mcpServers,
                    mcpStatuses = mcpStatuses,
                    onToggleMcpServer = { id, enabled -> vm.toggleMcpServer(id, enabled) },
                    onUpdateMcpToken = { id, token -> vm.updateMcpToken(id, token) },
                    onSaveGoogleCse = { key, cx -> vm.saveGoogleCseSettings(key, cx) }
                )
            }
            composable("forge_team") {
                ForgeTeamScreen(
                    executionAvailable = application.forgeTeamOrchestrator.executionAvailable,
                    activeTask = activeTeamTask,
                    allTasks = teamTasks,
                    pendingApproval = pendingTeamApproval,
                    onBack = { navController.popBackStack() },
                    onStartTask = { req, overrides, parent -> vm.startTeamTask(req, parent, overrides) },
                    onResumeTask = { id -> vm.resumeTeamTask(id) },
                    onCancelTask = { vm.cancelTeamTask() },
                    onRollbackTask = { id -> vm.rollbackTeamTask(id) },
                    onSelectTask = { vm.selectTeamTask(it) },
                    onResolveApproval = { vm.resolveTeamApproval(it) }
                )
            }
        }
    }

    accountCard?.let { card ->
        AccountsSheet(application.cloudAccount, application.cloudSync, settings.profileName, isOnline,
            kadoStatus, kadoClientId, uiState.kadoTestStatus, card.ifEmpty { null }, application.applicationScope,
            onConnectKado = {
                val uri = application.kadoAuth.beginLogin()
                application.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            },
            onSaveKadoClientId = vm::saveKadoClientId,
            onDisconnectKado = vm::disconnectKado,
            onDismiss = { accountCard = null })
    }

    val cloudIdentity by application.cloudAccount.identity.collectAsStateWithLifecycle()
    val selectedOwner = cloudIdentity?.id
    renameTarget?.takeIf { it.cloudOwner == null || it.cloudOwner == selectedOwner }?.let { target ->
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
                        cursorBrush = SolidColor(ForgeBlue),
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
                    Text("Save", color = ForgeBlue)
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
            .then(if (selected) Modifier.forgeGlass(RoundedCornerShape(12.dp)).background(ForgeBlue.copy(alpha = .18f)) else Modifier)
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
                    tint = ForgeBlue,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(7.dp))
            } else if (selected) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(ForgeBlue)
                )
                Spacer(Modifier.width(9.dp))
            }
            Text(
                text = session.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = ForgeTextPrimary,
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

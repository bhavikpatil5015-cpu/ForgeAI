package com.forge.ai.ui.screens

import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.saveable.rememberSaveable
import com.forge.ai.ui.theme.ForgeAppearance
import com.forge.ai.ui.components.forgePress
import com.forge.ai.domain.model.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import com.forge.ai.ui.theme.forgeBackdrop
import com.forge.ai.ui.theme.forgeGlass
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: ForgeSettings,
    agentSkills: List<com.forge.ai.domain.agent.AgentSkill> = emptyList(),
    onToggleSkill: (String) -> Unit = {},
    memoryCount: Int = 0,
    activeMcpCount: Int = 0,
    onBack: () -> Unit,
    onOpenMemory: () -> Unit = {},
    onOpenAccounts: () -> Unit = {},
    onOpenMcpServers: () -> Unit = {},
    onOpenHiddenAdvanced: () -> Unit,
    onToggleVoiceMode: (Boolean) -> Unit,
    onClearExperience: (() -> Unit)? = null,
    cortexSummary: String = "",
    initialPage:String?,
    files:List<WorkspaceFileItem>,
    session:ChatSession,
    webEnabled:Boolean,
    canResume:Boolean,
    onCortex:(String)->Unit,
    onSpeed:(ReasoningSpeed)->Unit,
    onWeb:()->Unit,
    onTeam:()->Unit,
    onHistory:()->Unit,
    onResume:()->Unit,
    onTools:()->Unit,
    onTogglePlanFirstMode: (Boolean) -> Unit = {},
    onUpdatePreferences: (
        language: String?,
        personalMemory: Boolean?,
        notificationsEnabled: Boolean?
    ) -> Unit
) {
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialPage) }
    var trail by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var search by rememberSaveable { mutableStateOf("") }
    val keyboard=androidx.compose.ui.platform.LocalFocusManager.current
    fun go(name:String) {
        keyboard.clearFocus()
        when(name) {
            "Forge Dev Team" -> onTeam()
            "MCP & Connections" -> onOpenMcpServers()
            else -> { page?.let { trail=ArrayList(trail+it) }; page=name }
        }
    }
    fun back() {
        if(trail.isNotEmpty()) {
            page=trail.last()
            trail=ArrayList(trail.dropLast(1))
        } else if(page==null || page==initialPage) onBack() else page=null
    }
    androidx.activity.compose.BackHandler(page != null) { back() }
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    val activity = context as? Activity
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

    val collapse=TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    androidx.compose.runtime.LaunchedEffect(page) { collapse.state.heightOffset=0f; collapse.state.contentOffset=0f }
    Column(modifier = Modifier.fillMaxSize().nestedScroll(collapse.nestedScrollConnection).forgeBackdrop().imePadding(),horizontalAlignment=Alignment.CenterHorizontally) {
        LargeTopAppBar(
            scrollBehavior=collapse,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = ForgeSurface,
                titleContentColor = ForgeTextPrimary
            ),
            navigationIcon = {
                IconButton(onClick = { back() }, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            title = { Text(page ?: "Settings", maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
        )

        AnimatedContent(targetState=page, label="Settings page",modifier=Modifier.widthIn(max=760.dp).weight(1f)) { section ->
        val page=section
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp).padding(bottom=28.dp)) {
            if(page==null) {
                OutlinedTextField(search,{ search=it },Modifier.fillMaxWidth().padding(vertical=8.dp),
                    placeholder={ Text("Search settings") },singleLine=true,shape=RoundedCornerShape(24.dp),
                    leadingIcon={ Icon(Icons.Outlined.Search,null) },
                    trailingIcon={ if(search.isNotEmpty()) IconButton({search=""}) { Icon(Icons.Outlined.Close,"Clear search") } })
                val groups=listOf(
                    "Personalization" to listOf(
                        Triple("Accounts","Forge Cloud, Kado and sync",Icons.Outlined.Person),
                        Triple("Appearance","System, light and dark themes",Icons.Outlined.Palette),
                        Triple("Chat & Navigation","Voice and message spacing",Icons.Outlined.ChatBubbleOutline),
                        Triple("Languages","English and Hinglish",Icons.Outlined.Translate),
                        Triple("Home Screen","Welcome message",Icons.Outlined.Home),
                        Triple("Notifications","Task alerts",Icons.Outlined.Notifications)),
                    "Intelligence" to listOf(
                        Triple("Forge Cortex","Auto, Off, On and diagnostics",Icons.Outlined.Psychology),
                        Triple("Agent Configuration","Global context, tool permissions and approvals",Icons.Outlined.SmartToy),
                        Triple("Forge Dev Team","Specialists",Icons.Outlined.Groups)),
                    "Capabilities" to listOf(
                        Triple("Web & Browser","Search, research and links",Icons.Outlined.Language),
                        Triple("MCP & Connections","Servers and OAuth approvals",Icons.Outlined.Hub),
                        Triple("Skills & Extensions","Agent instructions",Icons.Outlined.Extension),
                        Triple("Workspace & Files","Projects and editor",Icons.Outlined.FolderOpen)),
                    "Privacy & Application" to listOf(
                        Triple("Memory & History","Saved memories and conversations",Icons.Outlined.BookmarkBorder),
                        Triple("Privacy & Security","Access, credentials and permissions",Icons.Outlined.Security),
                        Triple("Data & Recovery","Checkpoints and interrupted tasks",Icons.Outlined.Restore),
                        Triple("About & Help","Version and Forge AI support",Icons.Outlined.Info)))
                var count=0
                groups.forEach { (heading,items) ->
                    val matches=items.filter { (name,keys,_) -> matchesSetting(search,heading,name,keys) }
                    if(matches.isNotEmpty()) {
                        count+=matches.size
                        Text(heading,Modifier.padding(start=12.dp,top=20.dp,bottom=8.dp),style=MaterialTheme.typography.labelLarge,color=ForgeTextSecondary)
                        Box(Modifier.forgeGlass(RoundedCornerShape(22.dp))) {
                            Column {
                                matches.forEachIndexed { i,(name,description,icon) ->
                                    if(i>0) HorizontalDivider(Modifier.padding(start=58.dp),.5.dp,ForgeHairline)
                                    Row(Modifier.fillMaxWidth().forgePress { if (name == "Accounts") onOpenAccounts() else go(name) }.padding(horizontal=16.dp,vertical=15.dp),
                                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                                        Icon(icon, null, Modifier.size(22.dp), tint = ForgeTextPrimary)
                                        Column(Modifier.weight(1f)) {
                                            Text(name, style = MaterialTheme.typography.titleSmall)
                                            Text(description, style = MaterialTheme.typography.bodySmall, color = ForgeTextMuted)
                                        }
                                        val value=when(name) {
                                            "Languages" -> settings.language
                                            "Forge Cortex" -> settings.cortexMode.lowercase().replaceFirstChar { it.uppercase() }
                                            "MCP & Connections" -> if(activeMcpCount>0) "$activeMcpCount enabled" else ""
                                            else -> ""
                                        }
                                        if(value.isNotEmpty()) Text(value,color=ForgeTextMuted,style=MaterialTheme.typography.labelMedium)
                                        Icon(Icons.Outlined.ChevronRight,null,Modifier.size(18.dp),tint=ForgeTextMuted)
                                    }
                                }
                            }
                        }
                    }
                }
                if(count==0) Text("No matching settings",Modifier.padding(16.dp),color=ForgeTextSecondary)
            } else {
            Column(Modifier.fillMaxWidth().forgeGlass(RoundedCornerShape(22.dp)).padding(16.dp),
                verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if(page=="Home Screen") {
                SettingSwitchRow("Show welcome message","How can I help you today?",ForgeAppearance.showWelcome) { ForgeAppearance.showWelcome=it }
            }
            if(page=="Data & Recovery") {
                Text(session.title,style=MaterialTheme.typography.titleMedium)
                Text("Agent state · "+session.developmentState.replace('_',' '),color=ForgeTextSecondary)
                val logs=session.messages.lastOrNull()?.toolLogs.orEmpty()
                logs.takeLast(8).forEach { Text(it.toolName+" · "+it.status.name.lowercase(),style=MaterialTheme.typography.bodyMedium) }
                Text("Review file changes and unconfirmed actions before retrying an interrupted task.",color=ForgeTextSecondary)
                if(canResume) TextButton(onResume) { Text("Resume or review checkpoint") }
                TextButton(onHistory) { Text("Open chat history") }
                onClearExperience?.let { TextButton(it) { Text("Clear Cortex experience for this chat") } }
            }
            if(page=="Web & Browser") {
                SettingSwitchRow("Web access","Allow searches and public page retrieval. Turning this off stops active generation.",webEnabled) { onWeb() }
                Text("Browser actions in Agent Mode require confirmation. Private network targets are blocked.",color=ForgeTextSecondary)
                TextButton(onOpenMcpServers) { Text("Manage connections") }
            }
            if(page=="Workspace & Files") {
                com.forge.ai.workspace.Workspace((context.applicationContext as com.forge.ai.ForgeApplication).projects)
            }
            if (page == "Memory & History") {
            TextButton(onHistory) { Text("Search conversations") }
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

            }
            if(page=="Forge Cortex") {
                listOf("Auto" to "Recommended. Use advanced checks when needed.",
                    "Off" to "Direct model responses. Permissions still apply.",
                    "On" to "Apply advanced processing where relevant.").forEach { (label,description) ->
                    Row(Modifier.fillMaxWidth().forgePress { onCortex(label.uppercase()) }.padding(vertical=12.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(label,style=MaterialTheme.typography.titleMedium)
                            Text(description,color=ForgeTextSecondary,style=MaterialTheme.typography.bodyMedium)
                        }
                        RadioButton(settings.cortexMode==label.uppercase(),null)
                    }
                    Hairline()
                }
                var details by rememberSaveable { mutableStateOf(false) }
                TextButton({details=!details}) { Text(if(details) "Hide diagnostics" else "Advanced diagnostics") }
                AnimatedVisibility(details) { Column {
                    Text(cortexSummary.ifBlank { "No diagnostics for this chat yet." },color=ForgeTextSecondary)
                    onClearExperience?.let { TextButton(it) { Text("Clear experience for this chat") } }
                } }
            }
            if (page == "Agent Configuration") {
            Text("Execution preferences",style=MaterialTheme.typography.titleMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ReasoningSpeed.values().forEach { speed -> FilterChip(settings.reasoningSpeed==speed,{onSpeed(speed)},{Text(speed.label)}) }
            }
            Text("Configured step limit · ${settings.maxAgentSteps}",color=ForgeTextSecondary)
            TextButton(onTools) { Text("Tool permissions · ${settings.toolsAccess}") }
            Text("Workspace changes require approval. Set each server’s approval policy in MCP.",color=ForgeTextSecondary)
            TextButton(onOpenMcpServers) { Text("Server approvals") }
            TextButton({go("Memory & History")}) { Text("Memory & History") }
            TextButton({go("Data & Recovery")}) { Text("Recovery & checkpoints") }
            TextButton({go("Notifications")}) { Text("Notifications") }
            TextButton(onClick = onOpenHiddenAdvanced) { Text("Global context & advanced settings") }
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

            }
            if (page == "Memory & History") {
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
                    color = ForgeBlue
                )
            }
            Hairline()

            }
            if (page == "Skills & Extensions") {
                Text("Agent instructions", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(vertical = 16.dp))
                Text("Enabled skills are matched to relevant requests.", color = ForgeTextSecondary)
                agentSkills.forEach { skill ->
                    SettingSwitchRow(title = skill.name, subtitle = skill.description, checked = skill.enabled, onCheckedChange = { onToggleSkill(skill.id) })
                    Hairline()
                }
            }
            if (page == "Chat & Navigation") {
            SettingSwitchRow("Compact messages","Reduce spacing between messages",ForgeAppearance.compact) {ForgeAppearance.compact=it}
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

            }
            if(page=="Notifications") {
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

            }
            if (page == "Languages") {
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
                Text(settings.language, style = MaterialTheme.typography.bodyMedium, color = ForgeBlue)
            }
            Hairline()

            }
            if(page=="Appearance") ThemePreview()
            if (page == "Privacy & Security") {
                TextButton({ PermissionHelper.openAppSettings(context) }) { Text("Android app permissions") }
                TextButton({ go("Memory & History") }) { Text("Personal memory") }
                Text("Sensitive tool actions require approval. API credentials use the existing encrypted key store.", modifier = Modifier.padding(vertical = 16.dp), color = ForgeTextSecondary)
            }
            if (page == "About & Help") {
            Text("Start in Assistant for conversation. Choose Agent Mode in the composer capabilities menu to work with files and tools.",color=ForgeTextSecondary)
            TextButton(onOpenAccounts) { Text("Accounts") }
            Text("Forge AI ${com.forge.ai.BuildConfig.VERSION_NAME} · Android", color = ForgeTextSecondary, modifier = Modifier.padding(top = 20.dp))
            }
            }
            }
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

internal fun matchesSetting(query:String,group:String,name:String,keywords:String):Boolean {
    val haystack="$group $name $keywords"
    return query.trim().split(Regex("""\s+""")).all { haystack.contains(it,ignoreCase=true) }
}

@Composable
private fun ThemePreview() {
    Surface(shape=RoundedCornerShape(22.dp),color=ForgeSurface,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("Theme",style=MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                listOf("System","Light","Obsidian").forEach { mode ->
                    val selected=mode==ForgeAppearance.mode
                    val dark=mode=="Obsidian" || mode=="System" && androidx.compose.foundation.isSystemInDarkTheme()
                    val bg=if(dark) Color(0xFF19212A) else Color(0xFFF3F4F6)
                    val ink=if(dark) Color(0xFF465364) else Color(0xFFCFD1D6)
                    Column(Modifier.weight(1f).forgePress { ForgeAppearance.mode=mode },
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Surface(shape=RoundedCornerShape(14.dp),color=bg,border=androidx.compose.foundation.BorderStroke(
                            if(selected) 2.dp else .5.dp,if(selected) ForgeBlue else ForgeHairline)) {
                            Column(Modifier.fillMaxWidth().height(92.dp).padding(10.dp),verticalArrangement=Arrangement.SpaceBetween) {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                    Box(Modifier.size(10.dp).background(ink,RoundedCornerShape(8.dp)))
                                    Box(Modifier.width(22.dp).height(5.dp).background(ink,RoundedCornerShape(4.dp)))
                                }
                                Box(Modifier.align(Alignment.End).fillMaxWidth(.62f).height(12.dp).background(ForgeBlue,RoundedCornerShape(6.dp)))
                                Box(Modifier.fillMaxWidth(.8f).height(5.dp).background(ink,RoundedCornerShape(4.dp)))
                                Box(Modifier.fillMaxWidth(.54f).height(5.dp).background(ink,RoundedCornerShape(4.dp)))
                                Box(Modifier.fillMaxWidth().height(16.dp).background(ink,RoundedCornerShape(9.dp)))
                            }
                        }
                        Text(if(mode=="Obsidian") "Dark" else mode,style=MaterialTheme.typography.labelLarge,
                            color=if(selected) MaterialTheme.colorScheme.primary else ForgeTextSecondary)
                    }
                }
            }
        }
    }
}

package com.forge.ai.ui.screens

import androidx.compose.foundation.layout.widthIn

import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.Send
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.forge.ai.domain.team.AgentStepStatus
import com.forge.ai.domain.team.DevAgentRole
import com.forge.ai.domain.team.ForgeTeamTask
import com.forge.ai.domain.team.TeamApprovalRequest
import com.forge.ai.domain.team.TeamTaskStatus
import com.forge.ai.ui.components.ForgeMarkdownRenderer
import com.forge.ai.ui.components.ForgeDropdownMenu
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeComposerFill
import com.forge.ai.ui.theme.ForgeError
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgeTeamScreen(
    executionAvailable: Boolean,
    activeTask: ForgeTeamTask?,
    allTasks: List<ForgeTeamTask>,
    pendingApproval: TeamApprovalRequest?,
    onBack: () -> Unit,
    onStartTask: (request: String, modelOverrides: Map<String, String>, parent: String?) -> Unit,
    onResumeTask: (taskId: String) -> Unit,
    onCancelTask: () -> Unit,
    onRollbackTask: (taskId: String) -> Unit,
    onSelectTask: (ForgeTeamTask) -> Unit,
    onResolveApproval: (Boolean) -> Unit
) {
    var draft by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var history by remember { mutableStateOf(false) }
    var fresh by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val task = if (fresh) null else activeTask ?: allTasks.firstOrNull()
    val running = executionAvailable && task?.finalStatus in listOf(TeamTaskStatus.PLANNING, TeamTaskStatus.RUNNING, TeamTaskStatus.WAITING_APPROVAL)
    val overrides = remember { mutableStateMapOf<String, String>() }
    val scroll = rememberScrollState()
    val turns = generateSequence(task) { turn -> allTasks.find { it.taskId == turn.parentTaskId } }
        .take(25).toList().asReversed()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val attach = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) scope.launch {
            val file = com.forge.ai.platform.AttachmentHelper.readAttachment(context, uri)
            file.textSnippet?.let { draft += "\nFile: ${file.name}\n$it\n" }
        }
    }
    LaunchedEffect(task?.taskId, task?.executionEvents?.size, pendingApproval, task?.finalStatus) {
        androidx.compose.runtime.withFrameNanos { }
        scroll.animateScrollTo(scroll.maxValue)
    }
    Column(Modifier.fillMaxSize().background(ForgeBackground).navigationBarsPadding().imePadding()) {
        com.forge.ai.ui.components.ForgePageHeader("Forge Dev Team", if (running) "Team execution in progress" else "Plan · Build · Review", onBack,
            actions = {
                IconButton(enabled = !running, onClick = { history = true }) { Icon(Icons.Default.Restore, "History") }
                ForgeDropdownMenu(history, { history = false }) {
                    DropdownMenuItem(text = { Text("New chat") }, onClick = { fresh = true; history = false; draft = "" })
                    allTasks.forEach { item ->
                        DropdownMenuItem(text = { Text(item.userRequest.take(42)) }, onClick = {
                            history = false
                            fresh = false
                            onSelectTask(item)
                        })
                    }
                }
            }
        )
        Column(Modifier.weight(1f).fillMaxWidth().widthIn(max = 1000.dp).align(Alignment.CenterHorizontally).verticalScroll(scroll).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (task == null) {
                com.forge.ai.ui.components.ForgeEmptyState("Forge Dev Team", "Review saved plans, specialist activity and checkpoints.")
                DevAgentRole.entries.forEach { role ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("•", color = ForgeBlue)
                        Text(role.title, color = ForgeTextSecondary)
                    }
                }
            }
            turns.forEach { turn ->
                androidx.compose.runtime.key(turn.taskId) {
                    Surface(Modifier.align(Alignment.End).padding(start = 40.dp),
                        shape = RoundedCornerShape(18.dp), color = ForgeBlue.copy(alpha = .16f)) {
                        Text(turn.userRequest, Modifier.padding(14.dp), color = ForgeTextPrimary)
                    }
                    TeamReply(turn)
                }
            }
            if (pendingApproval != null) {
                Text(pendingApproval.title, color = ForgeBlue)
                Text(pendingApproval.detail, color = ForgeTextSecondary, fontFamily = FontFamily.Monospace)
                Row {
                    TextButton({ onResolveApproval(true) }) { Text("Approve") }
                    TextButton({ onResolveApproval(false) }) { Text("Reject", color = ForgeError) }
                }
            }
            if (task != null && !running) Row {
                if (executionAvailable && task.finalStatus != TeamTaskStatus.COMPLETED)
                    TextButton({ onResumeTask(task.taskId) }) { Text("Resume") }
                if (task.fileDiffs.isNotEmpty())
                    TextButton({ onRollbackTask(task.taskId) }) { Text("Rollback") }
            }
        }
        if (!executionAvailable) {
            Text(com.forge.ai.domain.team.ForgeTeamOrchestrator.EXECUTION_DISABLED,
                modifier = Modifier.padding(16.dp), color = ForgeTextSecondary)
        } else Surface(Modifier.fillMaxWidth().padding(8.dp), color = ForgeComposerFill, shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.padding(8.dp)) {
                BasicTextField(draft, { draft = it }, Modifier.fillMaxWidth().padding(10.dp),
                    maxLines = 5, cursorBrush = SolidColor(ForgeBlue),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = ForgeTextPrimary),
                    decorationBox = { inner ->
                        Box {
                            if (draft.isEmpty()) Text("Message Forge Team", color = ForgeTextMuted)
                            inner()
                        }
                    })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ attach.launch("text/*") }) { Icon(Icons.Default.Add, "Attach text file", tint = ForgeTextSecondary) }
                    Surface(Modifier.weight(1f), shape = CircleShape, color = ForgeSurface) {
                        Text("Forge Dev Team",
                            Modifier.padding(10.dp), color = ForgeBlue, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(enabled = running || draft.isNotBlank(), onClick = {
                        if (running) onCancelTask() else {
                            onStartTask(draft.trim(), emptyMap(), task?.taskId)
                            draft = ""
                            fresh = false
                        }
                    }) {
                        if (running) Icon(Icons.Default.Stop, "Stop", tint = ForgeError)
                        else Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = ForgeBlue)
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamReply(task: ForgeTeamTask) {
    var expanded by remember { mutableStateOf(task.finalStatus != TeamTaskStatus.COMPLETED) }
    val last = task.executionEvents.lastOrNull()
    Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Forge Team", color = ForgeTextPrimary, fontWeight = FontWeight.Bold)
        StatusBadge(task.finalStatus)
        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, "Trace", tint = ForgeTextMuted)
    }
    if (expanded) {
        DevAgentRole.entries.forEach { role ->
            val status = task.stepStatuses[role.id] ?: return@forEach
            if (status == AgentStepStatus.SKIPPED) return@forEach
            val result = task.agentResults[role.id]
            val leader = role == DevAgentRole.LEADER
            val label = if (leader) "Thinking & Planning" else role.title
            val events = task.executionEvents.filter { it.agentId == role.id }
            var details by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().padding(start = 6.dp)) {
                Row(Modifier.fillMaxWidth().clickable { details = !details }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AgentStepIndicator(status)
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        color = if (status == AgentStepStatus.RUNNING) ForgeBlue else ForgeTextSecondary)
                    Icon(if (details) Icons.Default.ExpandLess else Icons.Default.ExpandMore, status.name,
                        Modifier.size(16.dp), tint = ForgeTextMuted)
                }
                if (status == AgentStepStatus.FAILED) {
                    Text(result?.errors?.joinToString("\n").orEmpty().ifBlank {
                        events.lastOrNull { it.isError }?.message ?: result?.summary ?: task.finalReport
                    }, color = ForgeError)
                }
                if (details) {
                    if (leader) Text("Team Leader · ${task.taskType}", color = ForgeBlue)
                    Text(if (leader) task.planSummary.ifBlank { result?.summary.orEmpty() } else result?.summary.orEmpty(),
                        color = ForgeTextSecondary)
                    result?.toolCalls?.forEach { Text("${it.toolName} · ${it.status}\n${it.output.takeLast(1800)}",
                        color = ForgeTextSecondary, fontFamily = FontFamily.Monospace) }
                    if (role.isWriteCapable) task.fileDiffs.forEach {
                        Text("${it.path} · ${it.status}\n${it.preview}", color = ForgeTextSecondary, fontFamily = FontFamily.Monospace)
                    }
                }
                if (status == AgentStepStatus.RUNNING && last?.agentId == role.id) {
                    var output by remember { mutableStateOf(true) }
                    Text(last.message.substringBefore('\n'), Modifier.clickable { output = !output }, color = ForgeBlue)
                    val snippet = last.message.substringAfter('\n', "")
                    if (output && snippet.isNotBlank()) Text(snippet.takeLast(900), color = ForgeTextSecondary,
                        fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    if (task.finalReport.isNotBlank())
        ForgeMarkdownRenderer(rawMarkdown = task.finalReport, isError = task.finalStatus == TeamTaskStatus.FAILED)
}

@Composable
private fun AgentStepIndicator(status: AgentStepStatus) {
    when (status) {
        AgentStepStatus.RUNNING -> CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 1.8.dp,
            color = ForgeBlue
        )
        AgentStepStatus.COMPLETED -> Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = Color(0xFF34D399),
            modifier = Modifier.size(15.dp)
        )
        AgentStepStatus.FAILED -> Icon(
            imageVector = Icons.Default.ErrorOutline,
            contentDescription = null,
            tint = ForgeError,
            modifier = Modifier.size(15.dp)
        )
        else -> Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(if (status == AgentStepStatus.WAITING) ForgeBlue else Color(0xFF3A4150))
        )
    }
}

@Composable
private fun StatusBadge(status: TeamTaskStatus) {
    val (bg, fg) = when (status) {
        TeamTaskStatus.COMPLETED -> Color(0xFF34D399).copy(alpha = 0.16f) to Color(0xFF34D399)
        TeamTaskStatus.FAILED, TeamTaskStatus.CANCELLED -> ForgeError.copy(alpha = 0.16f) to ForgeError
        else -> ForgeBlue.copy(alpha = 0.16f) to ForgeBlue
    }
    Surface(shape = RoundedCornerShape(10.dp), color = bg) {
        Text(
            text = status.name,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

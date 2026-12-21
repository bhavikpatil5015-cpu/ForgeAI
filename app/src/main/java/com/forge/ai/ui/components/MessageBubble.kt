package com.forge.ai.ui.components
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.MoreHoriz

import android.content.ClipData
import android.content.Intent
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import com.forge.ai.domain.model.ChatCitationSource
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.domain.tools.WebTools
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeComposerFill
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeError
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeTextMuted
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary
import com.forge.ai.ui.theme.ForgeUserBubble
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun MessageBubble(
    message: ChatMessage,
    isLastAssistantMessage: Boolean = false,
    agentStatusText: String? = null,
    isSpeakingThisMessage: Boolean = false,
    hasLiveBrowserPreview: Boolean = false,
    onOpenBrowserPreview: (() -> Unit)? = null,
    onExportActivity: ((String) -> Unit)? = null,
    onReadAloudToggle: ((String) -> Unit)? = null,
    onRegenerate: (() -> Unit)? = null,
    onConfigureApiKey: (() -> Unit)? = null,
    onRememberMessage: ((String) -> Unit)? = null,
    onOpenCitation: ((ChatCitationSource) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isUser = message.role == MessageRole.USER
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var copiedFlash by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFlash) {
        if (copiedFlash) {
            delay(1400)
            copiedFlash = false
        }
    }

    androidx.compose.runtime.key(message.id) {
        if (isUser) {
            var showUserMenu by remember { mutableStateOf(false) }
            Row(
                modifier = modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box {
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 540.dp)
                            .clickable(enabled = onRememberMessage != null) { showUserMenu = true },
                        shape = RoundedCornerShape(
                            topStart = 18.dp,
                            topEnd = 6.dp,
                            bottomStart = 18.dp,
                            bottomEnd = 18.dp
                        ),
                        color = ForgeUserBubble
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            if (message.imageDataUris.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(bottom = if (message.content.isNotBlank()) 8.dp else 0.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    message.imageDataUris.forEach { dataUri ->
                                        val bmp = androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, dataUri) {
                                            value = attachmentThumbnail(dataUri, 640)?.asImageBitmap()
                                        }
                                        Box(Modifier.size(120.dp).clip(RoundedCornerShape(12.dp))) {
                                            bmp.value?.let { Image(it, "Attached image", contentScale = ContentScale.Crop,
                                                modifier = Modifier.size(120.dp)) }
                                        }
                                    }
                                }
                            }
                            if (message.content.isNotBlank()) {
                                var expanded by rememberSaveable { mutableStateOf(false) }
                                var overflow by rememberSaveable { mutableStateOf(false) }
                                val lines=remember(message.content) { message.content.lineSequence().count() }
                                SelectionContainer {
                                    Text(
                                        text = message.content,
                                        maxLines=if(expanded) Int.MAX_VALUE else 7,
                                        overflow=TextOverflow.Ellipsis,
                                        onTextLayout={ if(!expanded) overflow=it.hasVisualOverflow },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = ForgeTextPrimary
                                    )
                                }
                                if(overflow || expanded) TextButton(onClick={expanded=!expanded}) {
                                    Text(if(expanded) "Show less" else if(lines>7) "Show more ($lines lines)" else "Show more")
                                }
                            }
                        }
                    }
                    ForgeDropdownMenu(
                        expanded = showUserMenu,
                        onDismissRequest = { showUserMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Remember this") },
                            onClick = {
                                showUserMenu = false
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onRememberMessage?.invoke(message.content)
                            }
                        )
                    }
                }
            }
        } else {
            Column(
                modifier = modifier
                    .fillMaxWidth()
            ) {
                val thinkingBlock = remember(message.content) { extractThinkingBlock(message.content) }
                val cleanBody = thinkingBlock.visibleMarkdown

                // Single modern collapsible Tool Activity Card
                if (message.toolLogs.isNotEmpty()) {
                    ToolActivityCard(
                        toolLogs = message.toolLogs,
                        isRunning = message.isStreaming,
                        hasLiveBrowserPreview = hasLiveBrowserPreview && (isLastAssistantMessage || message.isStreaming),
                        onOpenBrowserPreview = onOpenBrowserPreview,
                        onExportActivity = onExportActivity
                    )
                    Spacer(Modifier.height(8.dp))
                }

                // Keep reasoning text private, including while a tag is incomplete.
                // Open-canvas AI response typography via enriched-markdown-android
                if (cleanBody.isNotEmpty()) {
                    ForgeMarkdownRenderer(
                        rawMarkdown = cleanBody,
                        isError = message.isError
                    )
                }
                if(message.isStreaming) {
                    ProcessingStatus(message.toolLogs,agentStatusText)
                }

                // Actionable error button (Configure API Key)
                if (message.isError && onConfigureApiKey != null &&
                    (cleanBody.contains("sign-in",true) || cleanBody.contains("API key", ignoreCase = true) ||
                        cleanBody.contains("401") ||
                        cleanBody.contains("404") ||
                        cleanBody.contains("410"))
                ) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ForgeBlue.copy(alpha = 0.14f),
                        border = BorderStroke(0.5.dp, ForgeBlue.copy(alpha = 0.5f)),
                        modifier = Modifier.clickable(onClick = onConfigureApiKey)
                    ) {
                        Text(
                            text = "Open Kado settings",
                            style = MaterialTheme.typography.labelMedium,
                            color = ForgeBlue,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                // Clickable Source Citation Pills under replies that used web_search / fetch_url / DeepWiki
                val dedupedCitations = remember(message.citations) { WebTools.deduplicateCitations(message.citations) }
                if (!message.isStreaming && dedupedCitations.isNotEmpty() && onOpenCitation != null) {
                    var sourcesOpen by rememberSaveable(message.id) { mutableStateOf(false) }
                    TextButton(onClick={sourcesOpen=!sourcesOpen}) {
                        Icon(Icons.Default.Language,null,Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if(sourcesOpen) "Hide sources" else "Sources (${dedupedCitations.size})")
                    }
                    AnimatedVisibility(sourcesOpen) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                        dedupedCitations.forEach { src ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ForgeSurface.copy(alpha=.96f),
                                border = BorderStroke(0.75.dp, com.forge.ai.ui.theme.ForgeHairline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenCitation(src)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .widthIn(max = 180.dp)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = ForgeBlue,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Source ${src.index} · "+src.domain.ifBlank { WebTools.extractDomain(src.url) },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ForgeTextPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                }

                // Ghost Action Strip under finished replies
                if (!message.isStreaming && cleanBody.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    val cleanText = cleanBody
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                scope.launch {
                                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("reply", cleanText)))
                                }
                                copiedFlash = true
                            },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (copiedFlash) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = "Copy",
                                tint = if (copiedFlash) ForgeBlue else ForgeTextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        if (onReadAloudToggle != null) {
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onReadAloudToggle(cleanText)
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSpeakingThisMessage) Icons.Default.StopCircle else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = if (isSpeakingThisMessage) "Stop reading" else "Read Aloud",
                                    tint = if (isSpeakingThisMessage) ForgeBlue else ForgeTextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, cleanText)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share reply"))
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Share",
                                tint = ForgeTextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }

                        if (isLastAssistantMessage && message.toolLogs.isEmpty() && onRegenerate != null) {
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onRegenerate()
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Regenerate",
                                    tint = ForgeTextSecondary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }

                        message.inferenceLabel?.let { label ->
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = formatShortModelLabel(label.substringAfter(" · ",label)),
                                style = MaterialTheme.typography.labelSmall,
                                color = ForgeTextMuted,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (message.fallbackReason.isNotBlank()) {
                        Text(message.fallbackReason, style = MaterialTheme.typography.labelSmall, color = ForgeTextMuted)
                    }
                }
            }
        }
    }
}

internal data class GroupedToolStep(
    val label: String,
    val count: Int,
    val totalDurationMs: Long,
    val status: ToolStatus,
    val errorHint: String?
)

internal fun formatShortModelLabel(modelId: String): String {
    val clean = modelId.trim()
    if (clean.isEmpty()) return ""
    return clean.substringAfterLast('/').removeSuffix(":free")
}

internal fun formatToolDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    return if (durationMs < 1000L) "${durationMs} ms" else String.format("%.1fs", durationMs / 1000.0)
}

private val toolArgsJsonParser = Json { ignoreUnknownKeys = true }

internal fun humanizeToolLabel(toolName: String, argumentsJson: String): String {
    val rawName = toolName.substringAfterLast(" · ").trim()
    val args: JsonObject? = runCatching {
        toolArgsJsonParser.parseToJsonElement(argumentsJson.ifBlank { "{}" }).jsonObject
    }.getOrNull()
    fun argStr(key: String): String = args?.get(key)?.jsonPrimitive?.contentOrNull.orEmpty()
    return when (rawName) {
        "list_files" -> "Listed workspace files"
        "unzip_archive" -> {
            val file = argStr("zip_path").substringAfterLast('/')
            if (file.isNotBlank()) "Extracted $file" else "Extracted archive"
        }
        "read_file" -> {
            val file = argStr("path").substringAfterLast('/')
            if (file.isNotBlank()) "Read $file" else "Read file"
        }
        "search_in_files" -> {
            val query = argStr("query").take(28)
            if (query.isNotBlank()) "Searched \"$query\"" else "Searched files"
        }
        "write_file" -> {
            val file = argStr("path").substringAfterLast('/')
            if (file.isNotBlank()) "Updated $file" else "Updated file"
        }
        "create_zip" -> {
            val file = argStr("output_zip").substringAfterLast('/')
            if (file.isNotBlank()) "Created $file" else "Created archive"
        }
        "run_shell" -> {
            val cmd = argStr("command").trim().replace('\n', ' ').take(28)
            if (cmd.isNotBlank()) "Ran $cmd" else "Ran shell command"
        }
        "ask_wiki_question" -> {
            val repo = argStr("repoName").trim()
            if (repo.isNotBlank()) "DeepWiki · $repo" else "DeepWiki"
        }
        "web_search" -> {
            val query = argStr("query").take(26)
            if (query.isNotBlank()) "Searched \"$query\"" else "Searched web"
        }
        "fetch_url" -> {
            val url = argStr("url")
            val domain = WebTools.extractDomain(url)
            if (domain.isNotBlank() && domain != url) "Read $domain" else "Read web page"
        }
        else -> {
            if (toolName.startsWith("GitHub", ignoreCase = true)) {
                "GitHub · ${rawName.replace('_', ' ')}"
            } else {
                rawName.replace('_', ' ').replaceFirstChar { it.uppercase() }
            }
        }
    }
}

internal fun groupConsecutiveToolLogs(logs: List<ToolExecutionLog>): List<GroupedToolStep> {
    if (logs.isEmpty()) return emptyList()
    val grouped = mutableListOf<GroupedToolStep>()
    for (log in logs) {
        val label = if (log.status == ToolStatus.SUCCESS) humanizeToolLabel(log.toolName, log.argumentsJson)
            else log.toolName.substringAfterLast(" · ").replace('_', ' ') + " · " + log.status.name.lowercase()
        val hint = if (log.status in setOf(ToolStatus.ERROR, ToolStatus.BLOCKED, ToolStatus.CANCELLED)) {
            log.output.lineSequence().firstOrNull { it.isNotBlank() }?.take(80) ?: "Step failed"
        } else null
        val prev = grouped.lastOrNull()
        if (prev != null && prev.label == label && prev.status == log.status) {
            grouped[grouped.lastIndex] = prev.copy(
                count = prev.count + 1,
                totalDurationMs = prev.totalDurationMs + log.durationMs,
                errorHint = hint ?: prev.errorHint
            )
        } else {
            grouped.add(
                GroupedToolStep(
                    label = label,
                    count = 1,
                    totalDurationMs = log.durationMs,
                    status = log.status,
                    errorHint = hint
                )
            )
        }
    }
    return grouped
}

@Composable
internal fun ToolActivityCard(
    toolLogs:List<ToolExecutionLog>,
    isRunning:Boolean,
    hasLiveBrowserPreview:Boolean=false,
    onOpenBrowserPreview:(()->Unit)?=null,
    onExportActivity:((String)->Unit)?=null
) {
    Column {
        toolLogs.forEach { log ->
            androidx.compose.runtime.key(log.id) { ToolExecutionCard(log, live=isRunning) }
        }
        if(hasLiveBrowserPreview || (!isRunning && onExportActivity!=null)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                if(hasLiveBrowserPreview && onOpenBrowserPreview!=null)
                    TextButton(onClick=onOpenBrowserPreview) { Text("Preview") }
                if(!isRunning && onExportActivity!=null) TextButton(onClick={
                    onExportActivity(toolLogs.joinToString("\n\n") { "${it.toolName} [${it.status}]\n${it.argumentsJson}\n${it.output}" })
                }) { Text("Save activity",style=MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

@Composable
internal fun ProcessingStatus(logs:List<ToolExecutionLog>,status:String?) {
    val current=logs.lastOrNull { it.status==ToolStatus.RUNNING }
    val label=remember(current,status) {
        when {
            current==null -> status?.takeIf { it.isNotBlank() } ?: "Thinking…"
            current.toolName.startsWith("Tasks · ") && status!=null && status!="Tool execution…" -> status
            else -> "Working · " + operationLabel(current) + "…"
        }
    }
    Row(Modifier.padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        ForgeSpark(modifier=Modifier.size(16.dp))
        Text(label,style=MaterialTheme.typography.bodySmall,color=ForgeTextPrimary,maxLines=2,overflow=TextOverflow.Ellipsis)
    }
}

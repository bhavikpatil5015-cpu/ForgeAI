package com.forge.ai.ui.components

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
import com.forge.ai.ui.theme.ElectricAmber
import com.forge.ai.ui.theme.ForgeComposerFill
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
    var visible by remember(message.id) { mutableStateOf(false) }
    var copiedFlash by remember { mutableStateOf(false) }

    LaunchedEffect(message.id) { visible = true }
    LaunchedEffect(copiedFlash) {
        if (copiedFlash) {
            delay(1400)
            copiedFlash = false
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) +
            slideInVertically(
                initialOffsetY = { it / 6 },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
    ) {
        if (isUser) {
            var showUserMenu by remember { mutableStateOf(false) }
            Row(
                modifier = modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box {
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 300.dp)
                            .clickable(enabled = onRememberMessage != null) { showUserMenu = true },
                        shape = RoundedCornerShape(
                            topStart = 18.dp,
                            topEnd = 6.dp,
                            bottomStart = 18.dp,
                            bottomEnd = 18.dp
                        ),
                        color = ForgeUserBubble
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            if (message.imageDataUris.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(bottom = if (message.content.isNotBlank()) 8.dp else 0.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    message.imageDataUris.forEach { dataUri ->
                                        val bmp = remember(dataUri) {
                                            runCatching {
                                                val b64 = dataUri.substringAfter("base64,", "")
                                                val bytes = Base64.decode(b64, Base64.DEFAULT)
                                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                            }.getOrNull()
                                        }
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp,
                                                contentDescription = "Attached image",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(120.dp)
                                                    .clip(RoundedCornerShape(12.dp))
                                            )
                                        }
                                    }
                                }
                            }
                            if (message.content.isNotBlank()) {
                                SelectionContainer {
                                    Text(
                                        text = message.content,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = ForgeTextPrimary
                                    )
                                }
                            }
                        }
                    }
                    DropdownMenu(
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
                    .animateContentSize(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow
                        )
                    )
            ) {
                val thinkingBlock = remember(message.content) { extractThinkingBlock(message.content) }
                val cleanBody = thinkingBlock.visibleMarkdown

                // Single modern collapsible Tool Activity Card
                if (message.toolLogs.isNotEmpty() || (message.isStreaming && agentStatusText != null)) {
                    ToolActivityCard(
                        toolLogs = message.toolLogs,
                        isRunning = message.isStreaming,
                        liveStatus = agentStatusText,
                        hasAnswerBody = cleanBody.isNotEmpty(),
                        hasLiveBrowserPreview = hasLiveBrowserPreview && isLastAssistantMessage,
                        onOpenBrowserPreview = onOpenBrowserPreview
                    )
                    Spacer(Modifier.height(8.dp))
                }

                // Real Thinking card (only when <think> / reasoning_content exists)
                if (thinkingBlock.thinkingText.isNotBlank() || thinkingBlock.isThinkingInProgress) {
                    var thinkingExpanded by remember { mutableStateOf(false) }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ForgeComposerFill,
                        border = BorderStroke(0.5.dp, ForgeHairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { thinkingExpanded = !thinkingExpanded }
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (thinkingBlock.isThinkingInProgress) "Thinking..." else "Thinking",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricAmber
                                )
                                Text(
                                    text = if (thinkingExpanded) "Hide" else "Show",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ForgeTextMuted
                                )
                            }
                            if (thinkingExpanded && thinkingBlock.thinkingText.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = thinkingBlock.thinkingText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ForgeTextSecondary
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }

                // Open-canvas AI response typography via enriched-markdown-android
                if (cleanBody.isNotEmpty()) {
                    ForgeMarkdownRenderer(
                        rawMarkdown = cleanBody,
                        isError = message.isError
                    )
                } else if (message.isStreaming && message.toolLogs.isEmpty() && agentStatusText == null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StreamingTypingDots(color = ElectricAmber)
                        Text(
                            text = if (message.content.contains("<think>")) "Thinking…" else "Generating…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ForgeTextSecondary
                        )
                    }
                }

                // Actionable error button (Configure API Key)
                if (message.isError && onConfigureApiKey != null &&
                    (cleanBody.contains("API key", ignoreCase = true) ||
                        cleanBody.contains("401") ||
                        cleanBody.contains("404") ||
                        cleanBody.contains("410"))
                ) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = ElectricAmber.copy(alpha = 0.14f),
                        border = BorderStroke(0.5.dp, ElectricAmber.copy(alpha = 0.5f)),
                        modifier = Modifier.clickable(onClick = onConfigureApiKey)
                    ) {
                        Text(
                            text = "Configure API Key",
                            style = MaterialTheme.typography.labelMedium,
                            color = ElectricAmber,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                // Clickable Source Citation Pills under replies that used web_search / fetch_url / DeepWiki
                val dedupedCitations = remember(message.citations) { WebTools.deduplicateCitations(message.citations) }
                if (!message.isStreaming && dedupedCitations.isNotEmpty() && onOpenCitation != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dedupedCitations.forEach { src ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF14171D),
                                border = BorderStroke(1.dp, Color(0xFF242934)),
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
                                        tint = ElectricAmber,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = src.domain.ifBlank { WebTools.extractDomain(src.url) },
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
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = if (copiedFlash) Icons.Default.Check else Icons.Default.ContentCopy,
                                contentDescription = "Copy",
                                tint = if (copiedFlash) ElectricAmber else ForgeTextSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        if (onReadAloudToggle != null) {
                            IconButton(
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onReadAloudToggle(cleanText)
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSpeakingThisMessage) Icons.Default.StopCircle else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = if (isSpeakingThisMessage) "Stop reading" else "Read Aloud",
                                    tint = if (isSpeakingThisMessage) ElectricAmber else ForgeTextSecondary,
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
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        if (isLastAssistantMessage && onRegenerate != null) {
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

                        if (message.modelId.isNotBlank()) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = formatShortModelLabel(message.modelId),
                                style = MaterialTheme.typography.labelSmall,
                                color = ForgeTextMuted,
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
    if (clean == "openrouter/free") return "openrouter/free"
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
        val label = humanizeToolLabel(log.toolName, log.argumentsJson)
        val hint = if (log.status == ToolStatus.ERROR) {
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
private fun ToolActivityCard(
    toolLogs: List<ToolExecutionLog>,
    isRunning: Boolean,
    liveStatus: String?,
    hasAnswerBody: Boolean,
    hasLiveBrowserPreview: Boolean = false,
    onOpenBrowserPreview: (() -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(hasAnswerBody) {
        if (hasAnswerBody) {
            expanded = false
        }
    }

    val totalMs = toolLogs.sumOf { it.durationMs }
    val durationText = formatToolDuration(totalMs)
    val hasError = toolLogs.any { it.status == ToolStatus.ERROR }
    val runningTool = toolLogs.lastOrNull { it.status == ToolStatus.RUNNING }

    val headerText = when {
        isRunning -> {
            when {
                runningTool != null -> humanizeToolLabel(runningTool.toolName, runningTool.argumentsJson) + "…"
                !liveStatus.isNullOrBlank() && liveStatus != "Using tools..." -> liveStatus
                else -> "Working…"
            }
        }
        toolLogs.isNotEmpty() -> {
            val stepCount = toolLogs.size
            val base = "$stepCount ${if (stepCount == 1) "step" else "steps"}"
            if (durationText.isNotEmpty()) "$base · $durationText" else base
        }
        else -> liveStatus ?: "Working…"
    }

    val groupedSteps = remember(toolLogs) { groupConsecutiveToolLogs(toolLogs) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF14171D),
        border = BorderStroke(1.dp, Color(0xFF242934)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = toolLogs.isNotEmpty()) { expanded = !expanded }
    ) {
        Column(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .animateContentSize(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    when {
                        isRunning -> CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.8.dp,
                            color = ElectricAmber
                        )
                        hasError -> Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Completed with issues",
                            tint = ForgeError,
                            modifier = Modifier.size(15.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Completed",
                            tint = Color(0xFF34D399),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    AnimatedContent(
                        targetState = headerText,
                        transitionSpec = { fadeIn(tween(180)).togetherWith(fadeOut(tween(120))) },
                        label = "activity_header"
                    ) { text ->
                        Text(
                            text = text,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = ForgeTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (hasLiveBrowserPreview && onOpenBrowserPreview != null) {
                        Icon(
                            imageVector = Icons.Default.Visibility,
                            contentDescription = "Live browser preview",
                            tint = ElectricAmber,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable(onClick = onOpenBrowserPreview)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    if (toolLogs.isNotEmpty()) {
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Toggle steps",
                            tint = ForgeTextMuted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded && groupedSteps.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    groupedSteps.forEach { step ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when (step.status) {
                                                    ToolStatus.RUNNING -> ElectricAmber
                                                    ToolStatus.ERROR -> ForgeError
                                                    ToolStatus.SUCCESS -> Color(0xFF34D399)
                                                }
                                            )
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Icon(
                                        imageVector = Icons.Default.Build,
                                        contentDescription = null,
                                        tint = ForgeTextMuted,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (step.count > 1) "${step.label} ×${step.count}" else step.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ForgeTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                val stepDur = formatToolDuration(step.totalDurationMs)
                                if (stepDur.isNotEmpty()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stepDur,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ForgeTextMuted,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            if (step.status == ToolStatus.ERROR && !step.errorHint.isNullOrBlank()) {
                                Text(
                                    text = step.errorHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ForgeError.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

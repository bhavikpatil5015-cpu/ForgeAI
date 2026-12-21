package com.forge.ai.ui.components

import android.content.ClipData
import android.webkit.WebView
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forge.ai.ui.theme.forgeGlass
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeBackground
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeSurfaceVariant
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary

sealed interface MarkdownSegment {
    data class Prose(val text: String) : MarkdownSegment
    data class Code(val language: String, val code: String) : MarkdownSegment
}

fun parseMarkdownSegments(input: String): List<MarkdownSegment> {
    // Strip noisy <think>...</think> blocks so open canvas stays clean and readable
    val cleaned = input
        .replace(Regex("<think>[\\s\\S]*?</think>"), "")
        .let { text ->
            val openIdx = text.indexOf("<think>")
            if (openIdx >= 0) text.substring(0, openIdx) else text
        }
        .trim()

    if (cleaned.isEmpty()) return emptyList()

    val segments = mutableListOf<MarkdownSegment>()
    val regex = Regex("```([a-zA-Z0-9_+-]*)\\n([\\s\\S]*?)```")
    var lastIndex = 0
    for (match in regex.findAll(cleaned)) {
        if (match.range.first > lastIndex) {
            val prose = cleaned.substring(lastIndex, match.range.first).trim()
            if (prose.isNotEmpty()) segments.add(MarkdownSegment.Prose(prose))
        }
        val lang = match.groupValues[1].ifBlank { "code" }
        val code = match.groupValues[2].trimEnd()
        segments.add(MarkdownSegment.Code(lang, code))
        lastIndex = match.range.last + 1
    }
    if (lastIndex < cleaned.length) {
        val tail = cleaned.substring(lastIndex).trim()
        if (tail.isNotEmpty()) segments.add(MarkdownSegment.Prose(tail))
    }
    return segments
}

fun renderMarkdownInline(text: String): AnnotatedString = buildAnnotatedString {
    val lines = text.lines()
    val numberedRegex = Regex("^(\\d{1,2})\\.\\s+(.*)$")
    lines.forEachIndexed { lineIdx, rawLine ->
        val trimmed = rawLine.trimStart()
        val numberedMatch = numberedRegex.matchEntire(trimmed)
        when {
            trimmed.startsWith("### ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = androidx.compose.ui.graphics.Color.Unspecified)) {
                    appendInlineSpans(trimmed.removePrefix("### "))
                }
            }
            trimmed.startsWith("## ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = androidx.compose.ui.graphics.Color.Unspecified)) {
                    appendInlineSpans(trimmed.removePrefix("## "))
                }
            }
            trimmed.startsWith("# ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, color = androidx.compose.ui.graphics.Color.Unspecified)) {
                    appendInlineSpans(trimmed.removePrefix("# "))
                }
            }
            numberedMatch != null -> {
                val num = numberedMatch.groupValues[1].padStart(2, '0')
                withStyle(SpanStyle(color = ForgeBlue, fontWeight = FontWeight.SemiBold)) {
                    append("$num  ")
                }
                appendInlineSpans(numberedMatch.groupValues[2])
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                withStyle(SpanStyle(color = ForgeBlue, fontWeight = FontWeight.Bold)) {
                    append("•  ")
                }
                appendInlineSpans(trimmed.drop(2))
            }
            else -> appendInlineSpans(rawLine)
        }
        if (lineIdx < lines.lastIndex) append("\n")
    }
}

private fun AnnotatedString.Builder.appendInlineSpans(line: String) {
    val tokenRegex = Regex("(\\*\\*[^*]+\\*\\*|`[^`]+`|\\*[^*]+\\*)")
    var idx = 0
    for (match in tokenRegex.findAll(line)) {
        if (match.range.first > idx) {
            append(line.substring(idx, match.range.first))
        }
        val token = match.value
        when {
            token.startsWith("**") && token.endsWith("**") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color.Unspecified)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("`") && token.endsWith("`") -> {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = androidx.compose.ui.graphics.Color.Unspecified,
                        color = ForgeBlue,
                        fontSize = 13.sp
                    )
                ) {
                    append(" ${token.substring(1, token.length - 1)} ")
                }
            }
            token.startsWith("*") && token.endsWith("*") -> {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(token.substring(1, token.length - 1))
                }
            }
            else -> append(token)
        }
        idx = match.range.last + 1
    }
    if (idx < line.length) {
        append(line.substring(idx))
    }
}

@Composable
fun CodeBlockCard(
    language: String,
    code: String,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val lineCount=remember(code) { code.lineSequence().count() }
    var editing by androidx.compose.runtime.remember { mutableStateOf(false) }
    var preview by androidx.compose.runtime.remember { mutableStateOf(false) }
    var editedCode by androidx.compose.runtime.remember(code) { mutableStateOf(code) }

    if (editing) AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text("Edit ${language.uppercase()}") },
        text = { BasicTextField(editedCode, { editedCode = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 240.dp).horizontalScroll(rememberScrollState()), textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = ForgeTextPrimary)) },
        confirmButton = { TextButton(onClick = { scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("code", editedCode))) }; editing = false }) { Text("Copy edited code") } },
        dismissButton = { TextButton(onClick = { editing = false }) { Text("Close") } }
    )
    if (preview) AlertDialog(
        onDismissRequest = { preview = false },
        title = { Text("HTML preview") },
        text = {
            AndroidView(
                factory = { context -> WebView(context).apply {
                    settings.javaScriptEnabled = false
                    settings.blockNetworkLoads = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    loadDataWithBaseURL(null, code, "text/html", "UTF-8", null)
                } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 360.dp),
                onRelease = { it.destroy() }
            )
        },
        confirmButton = { TextButton(onClick = { preview = false }) { Text("Close") } }
    )

    Box(modifier.fillMaxWidth().forgeGlass(RoundedCornerShape(18.dp))) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = language.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                if (language.equals("html", true)) TextButton(onClick = { preview = true }) { Text("Preview", fontSize = 12.sp) }
                TextButton(onClick = { editing = true }) { Text("Editor", fontSize = 12.sp) }
                IconButton(
                    onClick = {
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("code", code)))
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy code",
                        tint = ForgeTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
                }
            }
            SelectionContainer {
                val visibleCode = remember(code, expanded) {
                    if (expanded) code else code.lineSequence().take(12).joinToString("\n")
                }
                val keyword = MaterialTheme.colorScheme.primary
                val literal = MaterialTheme.colorScheme.tertiary
                val comment = ForgeTextSecondary
                // Draw the current text immediately, even while a large block is being styled.
                val highlighted = androidx.compose.runtime.key(visibleCode, language, keyword, literal, comment) {
                    val plain = remember { AnnotatedString(visibleCode) }
                    if (language.equals("Plain text", true)) plain
                    else androidx.compose.runtime.produceState(plain) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                            val job = kotlinx.coroutines.currentCoroutineContext()
                            buildAnnotatedString {
                                append(visibleCode)
                                for (token in codeTokens.findAll(visibleCode)) {
                                    job.ensureActive()
                                    val color = when {
                                        token.groups[1] != null -> comment
                                        token.groups[2] != null || token.groups[3] != null -> literal
                                        else -> keyword
                                    }
                                    addStyle(SpanStyle(color = color), token.range.first, token.range.last + 1)
                                }
                            }
                        }
                    }.value
                }
                Text(
                    text = highlighted,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace,fontSize=13.sp,lineHeight=20.sp),
                    color = ForgeTextPrimary,
                    maxLines = if (expanded) Int.MAX_VALUE else 12,
                    softWrap = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background.copy(alpha = .78f))
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            LineToggle(lineCount,expanded) { expanded=!expanded }
        }
    }
}

private val codeTokens = Regex(
    """(//[^\n]*|#[^\n]*|/\*[\s\S]*?\*/)|("(?:\\.|[^"\\])*+"|'(?:\\.|[^'\\])*+')|(\b\d+(?:\.\d+)?\b)|\b(?:fun|def|function|class|interface|object|val|var|let|const|import|package|return|if|else|for|while|when|switch|case|try|catch|throw|async|await|suspend|public|private|static|new|true|false|null|None|from|in|with|type|struct|enum)\b"""
)

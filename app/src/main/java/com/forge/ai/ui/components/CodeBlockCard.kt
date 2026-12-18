package com.forge.ai.ui.components

import android.content.ClipData
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import kotlinx.coroutines.launch
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forge.ai.ui.theme.ElectricAmber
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
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = ForgeTextPrimary)) {
                    appendInlineSpans(trimmed.removePrefix("### "))
                }
            }
            trimmed.startsWith("## ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = ForgeTextPrimary)) {
                    appendInlineSpans(trimmed.removePrefix("## "))
                }
            }
            trimmed.startsWith("# ") -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 18.sp, color = ForgeTextPrimary)) {
                    appendInlineSpans(trimmed.removePrefix("# "))
                }
            }
            numberedMatch != null -> {
                val num = numberedMatch.groupValues[1].padStart(2, '0')
                withStyle(SpanStyle(color = ElectricAmber, fontWeight = FontWeight.SemiBold)) {
                    append("$num  ")
                }
                appendInlineSpans(numberedMatch.groupValues[2])
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                withStyle(SpanStyle(color = ElectricAmber, fontWeight = FontWeight.Bold)) {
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
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = ForgeTextPrimary)) {
                    append(token.substring(2, token.length - 2))
                }
            }
            token.startsWith("`") && token.endsWith("`") -> {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = ForgeSurfaceVariant,
                        color = ElectricAmber,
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

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = ForgeSurface,
        border = BorderStroke(0.5.dp, ForgeHairline)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = language.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = ElectricAmber
                )
                IconButton(
                    onClick = {
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("code", code)))
                        }
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy code",
                        tint = ForgeTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            SelectionContainer {
                Text(
                    text = code,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = ForgeTextPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                )
            }
        }
    }
}

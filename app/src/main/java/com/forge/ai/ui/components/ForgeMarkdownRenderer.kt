package com.forge.ai.ui.components

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forge.ai.ui.theme.ForgeBlue
import com.forge.ai.ui.theme.ForgeHairline
import com.forge.ai.ui.theme.ForgeSurface
import com.forge.ai.ui.theme.ForgeTextPrimary
import com.forge.ai.ui.theme.ForgeTextSecondary
import com.swmansion.enriched.markdown.codehighlight.CodeHighlightPlugin
import com.swmansion.enriched.markdown.codehighlight.compose.codeHighlight
import com.swmansion.enriched.markdown.compose.EnrichedMarkdownText
import com.swmansion.enriched.markdown.compose.MarkdownPlugins
import com.swmansion.enriched.markdown.compose.markdownStyle
import com.swmansion.enriched.markdown.math.LatexMathPlugin

@Composable
fun ForgeMarkdownRenderer(
    rawMarkdown: String,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cleanedMarkdown = remember(rawMarkdown) {
        if(rawMarkdown.contains("<think>",true)) stripThinkingTags(rawMarkdown) else rawMarkdown
    }
    if (cleanedMarkdown.isEmpty()) return

    val localForgeTextPrimary = ForgeTextPrimary
    val localForgeTextSecondary = ForgeTextSecondary
    val localForgeHairline = ForgeHairline
    val localForgeSurface = ForgeSurface
    val accent=androidx.compose.material3.MaterialTheme.colorScheme.primary
    val literalColor=androidx.compose.material3.MaterialTheme.colorScheme.tertiary
    val errorColor=androidx.compose.material3.MaterialTheme.colorScheme.error
    val style = remember(isError,accent,errorColor,literalColor, localForgeTextPrimary, localForgeTextSecondary, localForgeHairline, localForgeSurface) {
        markdownStyle {
            paragraph {
                fontSize = 15.sp
                lineHeight = 22.sp
                color = if (isError) errorColor else localForgeTextPrimary
                marginBottom = 10.dp
            }
            h1 {
                fontSize = 18.sp
                lineHeight = 24.sp
                fontWeight = FontWeight.SemiBold
                color = localForgeTextPrimary
                marginTop = 14.dp
                marginBottom = 8.dp
            }
            h2 {
                fontSize = 18.sp
                lineHeight = 25.sp
                fontWeight = FontWeight.SemiBold
                color = localForgeTextPrimary
                marginTop = 12.dp
                marginBottom = 6.dp
            }
            h3 {
                fontSize = 16.sp
                lineHeight = 22.sp
                fontWeight = FontWeight.SemiBold
                color = localForgeTextPrimary
                marginTop = 10.dp
                marginBottom = 4.dp
            }
            link {
                color = accent
                textDecoration = TextDecoration.None
            }
            code {
                fontFamily = FontFamily.Monospace
                fontSize = 13.sp
                color = localForgeTextPrimary
                backgroundColor = localForgeSurface
                borderColor = localForgeHairline
            }
            codeBlock {
                fontFamily = FontFamily.Monospace
                fontSize = 13.sp
                lineHeight = 19.sp
                color = localForgeTextPrimary
                backgroundColor = localForgeSurface
                borderColor = localForgeHairline
                borderWidth = 1.dp
                cornerRadius = 12.dp
                padding = 14.dp
                marginTop = 8.dp
                marginBottom = 10.dp
            }
            blockquote {
                fontSize = 15.sp
                lineHeight = 23.sp
                color = localForgeTextSecondary
                borderColor = ForgeBlue
                borderWidth = 2.dp
                backgroundColor = localForgeSurface
                cornerRadius = 8.dp
                padding = 10.dp
                gapWidth = 10.dp
            }
            list {
                fontSize = 15.sp
                lineHeight = 22.sp
                color = localForgeTextPrimary
                bulletColor = ForgeBlue
                markerColor = accent
                markerFontWeight = FontWeight.SemiBold
                gapWidth = 8.dp
            }
            table {
                fontSize = 14.sp
                lineHeight = 20.sp
                color = localForgeTextPrimary
                headerBackgroundColor = localForgeSurface
                headerTextColor = localForgeTextPrimary
                rowEvenBackgroundColor = Color.Transparent
                rowOddBackgroundColor = localForgeTextPrimary.copy(alpha=.04f)
                borderColor = localForgeHairline
                borderWidth = 1.dp
                cornerRadius = 10.dp
                cellPaddingHorizontal = 12.dp
                cellPaddingVertical = 5.dp
            }
            codeHighlight {
                keyword = accent
                string = literalColor
                function = accent
                comment = localForgeTextSecondary
                number = literalColor
                type = accent
                operator = localForgeTextPrimary
            }
        }
    }

    val segments = remember(cleanedMarkdown) { splitMarkdownSegments(cleanedMarkdown) }

    MarkdownPlugins(CodeHighlightPlugin, LatexMathPlugin) {
        Column(modifier = modifier.fillMaxWidth()) {
            segments.forEach { (isTable, segmentText) ->
                val codeFence = remember(segmentText) { codeFencePattern.matchEntire(segmentText.trimEnd()) }
                if (codeFence != null) {
                    CodeBlockCard(codeFence.groupValues[1].ifBlank { "Plain text" }, codeFence.groupValues[2].trimEnd())
                } else {
                val textBlock: @Composable (Modifier) -> Unit = { m ->
                    EnrichedMarkdownText(
                        markdown = segmentText,
                        modifier = m,
                        style = style,
                        selectable = true,
                        onLinkClick = { url ->
                            val uri = Uri.parse(url)
                            if (uri.scheme !in setOf("https", "http") || uri.host.isNullOrBlank() || uri.encodedUserInfo != null) return@EnrichedMarkdownText
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, uri)
                                context.startActivity(intent)
                            }.onFailure { err ->
                                Log.w("ForgeMarkdown", "Unable to open link", err)
                            }
                        },
                        onPluginEvent = { event ->
                            Log.w("ForgeMarkdown", "Plugin event [${event.pluginId}]: $event")
                        }
                    )
                }
                if (isTable) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                    ) {
                        textBlock(Modifier.widthIn(min = 500.dp, max = 960.dp))
                    }
                } else {
                    textBlock(Modifier.fillMaxWidth())
                }
                }
            }
        }
    }
}

private val codeFencePattern = Regex("^\\x60{3}([\\w+.-]*)[^\\S\\n]*\\n([\\s\\S]*?)(?:\\n?[ \\t]*\\x60{3})?$")

internal fun splitMarkdownSegments(markdown: String): List<Pair<Boolean, String>> {
    val lines = markdown.lines()
    val segments = mutableListOf<Pair<Boolean, String>>()
    val buf = mutableListOf<String>()
    var inTable = false
    var inCodeFence = false

    fun flush() {
        if (buf.isNotEmpty()) {
            segments.add(inTable to buf.joinToString("\n"))
            buf.clear()
        }
    }

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            if (!inCodeFence && buf.isNotEmpty()) flush()
            inTable = false
            inCodeFence = !inCodeFence
            buf.add(line)
            if (!inCodeFence) flush()
            continue
        }
        val looksLikeTableRow = !inCodeFence && trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.length >= 2
        if (looksLikeTableRow != inTable) {
            flush()
            inTable = looksLikeTableRow
        }
        buf.add(line)
    }
    flush()
    return segments
}

data class ThinkingBlock(
    val thinkingText: String,
    val visibleMarkdown: String,
    val isThinkingInProgress: Boolean
)

private val reasoningTags=Regex("<think>([\\s\\S]*?)</think>", RegexOption.IGNORE_CASE)
fun extractThinkingBlock(input: String): ThinkingBlock {
    if(!input.contains("<think>",true)) return ThinkingBlock("",input.trim(),false)
    val closedRegex = reasoningTags
    val closedMatches = closedRegex.findAll(input).toList()
    val collected = StringBuilder()
    closedMatches.forEach { m ->
        val inner = m.groupValues[1].trim()
        if (inner.isNotEmpty()) {
            if (collected.isNotEmpty()) collected.append("\n\n")
            collected.append(inner)
        }
    }
    var remaining = input.replace(closedRegex, "")
    val openIdx = remaining.indexOf("<think>", ignoreCase = true)
    val inProgress = openIdx >= 0
    if (openIdx >= 0) {
        val partial = remaining.substring(openIdx + 7).trim()
        if (partial.isNotEmpty()) {
            if (collected.isNotEmpty()) collected.append("\n\n")
            collected.append(partial)
        }
        remaining = remaining.substring(0, openIdx)
    }
    return ThinkingBlock(
        thinkingText = collected.toString().trim(),
        visibleMarkdown = remaining.trim(),
        isThinkingInProgress = inProgress
    )
}

fun stripThinkingTags(input: String): String = extractThinkingBlock(input).visibleMarkdown

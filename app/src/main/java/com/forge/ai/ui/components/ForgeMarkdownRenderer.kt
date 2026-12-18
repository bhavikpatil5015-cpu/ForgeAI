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
import com.forge.ai.ui.theme.ElectricAmber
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
        stripThinkingTags(rawMarkdown)
    }
    if (cleanedMarkdown.isEmpty()) return

    val style = remember(isError) {
        markdownStyle {
            paragraph {
                fontSize = 15.5.sp
                lineHeight = 24.sp
                color = if (isError) Color(0xFFF87171) else ForgeTextPrimary
                marginBottom = 10.dp
            }
            h1 {
                fontSize = 20.sp
                lineHeight = 26.sp
                fontWeight = FontWeight.Bold
                color = ForgeTextPrimary
                marginTop = 14.dp
                marginBottom = 8.dp
            }
            h2 {
                fontSize = 18.sp
                lineHeight = 24.sp
                fontWeight = FontWeight.SemiBold
                color = ForgeTextPrimary
                marginTop = 12.dp
                marginBottom = 6.dp
            }
            h3 {
                fontSize = 16.sp
                lineHeight = 22.sp
                fontWeight = FontWeight.SemiBold
                color = ForgeTextPrimary
                marginTop = 10.dp
                marginBottom = 4.dp
            }
            link {
                color = ElectricAmber
                textDecoration = TextDecoration.None
            }
            code {
                fontFamily = FontFamily.Monospace
                fontSize = 13.5.sp
                color = ForgeTextPrimary
                backgroundColor = Color(0xFF171A21)
                borderColor = ForgeHairline
            }
            codeBlock {
                fontFamily = FontFamily.Monospace
                fontSize = 13.sp
                lineHeight = 19.sp
                color = ForgeTextPrimary
                backgroundColor = Color(0xFF12151C)
                borderColor = ForgeHairline
                borderWidth = 1.dp
                cornerRadius = 12.dp
                padding = 14.dp
                marginTop = 8.dp
                marginBottom = 10.dp
            }
            blockquote {
                fontSize = 15.sp
                lineHeight = 23.sp
                color = ForgeTextSecondary
                borderColor = ElectricAmber
                borderWidth = 2.dp
                backgroundColor = Color(0xFF12151C)
                cornerRadius = 8.dp
                padding = 10.dp
                gapWidth = 10.dp
            }
            list {
                fontSize = 15.5.sp
                lineHeight = 24.sp
                color = ForgeTextPrimary
                bulletColor = ElectricAmber
                markerColor = ElectricAmber
                markerFontWeight = FontWeight.SemiBold
                gapWidth = 8.dp
            }
            table {
                fontSize = 14.sp
                lineHeight = 20.sp
                color = ForgeTextPrimary
                headerBackgroundColor = ForgeSurface
                headerTextColor = ForgeTextPrimary
                rowEvenBackgroundColor = Color.Transparent
                rowOddBackgroundColor = Color(0x05FFFFFF)
                borderColor = Color(0x14FFFFFF)
                borderWidth = 1.dp
                cornerRadius = 10.dp
                cellPaddingHorizontal = 12.dp
                cellPaddingVertical = 8.dp
            }
            codeHighlight {
                keyword = Color(0xFFFF7A18)
                string = Color(0xFFA5D6A7)
                function = Color(0xFF7DD3FC)
                comment = Color(0xFF8E95A5)
                number = Color(0xFFFBBF24)
                type = Color(0xFFC4B5FD)
                operator = Color(0xFF94A3B8)
            }
        }
    }

    val segments = remember(cleanedMarkdown) { splitMarkdownSegments(cleanedMarkdown) }

    MarkdownPlugins(CodeHighlightPlugin, LatexMathPlugin) {
        Column(modifier = modifier.fillMaxWidth()) {
            segments.forEach { (isTable, segmentText) ->
                val textBlock: @Composable (Modifier) -> Unit = { m ->
                    EnrichedMarkdownText(
                        markdown = segmentText,
                        modifier = m,
                        style = style,
                        selectable = true,
                        onLinkClick = { url ->
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                context.startActivity(intent)
                            }.onFailure { err ->
                                Log.w("ForgeMarkdown", "Unable to open link: $url", err)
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

private fun splitMarkdownSegments(markdown: String): List<Pair<Boolean, String>> {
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
            inCodeFence = !inCodeFence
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

fun extractThinkingBlock(input: String): ThinkingBlock {
    val closedRegex = Regex("<think>([\\s\\S]*?)</think>", RegexOption.IGNORE_CASE)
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

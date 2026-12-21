package com.forge.ai.ui.components

import android.content.ClipData
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.ui.theme.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*

private val detailsJson=Json { prettyPrint=true }

internal fun operationLabel(log: ToolExecutionLog):String {
    val name=log.toolName.substringAfterLast(" · ")
    val group=log.toolName.substringBefore(" · ")
    if(group=="Tasks") return when(name) {
        "read" -> "Reading file"
        "files" -> "Listing files"
        "write" -> "Writing file"
        "check" -> "Checking project"
        else -> "Task · $name"
    }
    if(group !in setOf("Browser","Workspace","Web","Skills") && " · " in log.toolName)
        return "MCP · "+log.toolName
    return when(name) {
        "read_file" -> "Reading file"
        "search_in_files","search_code" -> "Searching files"
        "list_files","get_project_structure" -> "Listing files"
        "write_file" -> {
            val revision=runCatching { Json.parseToJsonElement(log.argumentsJson).jsonObject["expected_revision"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            when {
                !revision.isNullOrBlank() -> "Editing file"
                log.status==ToolStatus.SUCCESS && "\"path\"" in log.argumentsJson -> "Created file"
                else -> "Writing file"
            }
        }
        "apply_patch" -> "Editing file"
        "create_directory" -> "Creating folder"
        "create_project" -> "Creating project"
        "create_zip" -> "Creating archive"
        "unzip_archive" -> "Extracting archive"
        "get_file_diff" -> "Comparing changes"
        "verify_changes" -> "Verifying changes"
        "web_search","browser_search" -> "Searching the web"
        "fetch_url","browser_navigate" -> "Browsing webpage"
        "browser_snapshot","browser_extract" -> "Reading webpage"
        "use_skill" -> "Loading skill"
        else -> name.replace('_',' ').replaceFirstChar { it.uppercase() }
    }
}

internal fun statusLabel(status:ToolStatus, live:Boolean)=when(status) {
    ToolStatus.SUCCESS -> "Completed"
    ToolStatus.ERROR -> "Failed"
    ToolStatus.BLOCKED -> "Blocked"
    ToolStatus.CANCELLED -> "Cancelled"
    ToolStatus.RUNNING -> if(live) "Running" else "Unconfirmed"
}

@Composable
fun ToolExecutionCard(log: ToolExecutionLog, modifier:Modifier=Modifier, live:Boolean=false) {
    var expanded by rememberSaveable(log.id) { mutableStateOf(false) }
    val label=remember(log) { operationLabel(log) }
    val args=log.argumentsJson.takeUnless { it.isBlank() || it=="{}" }.orEmpty()
    val target=remember(args) {
        runCatching {
            val fields=Json.parseToJsonElement(args).jsonObject
            listOf("path","query","url","zip_path","name","from").firstNotNullOfOrNull {
                (fields[it] as? JsonPrimitive)?.contentOrNull
            }
        }.getOrNull()
    }
    val color=when(log.status) {
        ToolStatus.SUCCESS -> if(ForgeBackground.luminance()<.5f) Color(0xFF65D995) else Color(0xFF147443)
        ToolStatus.ERROR,ToolStatus.BLOCKED -> ForgeError
        ToolStatus.RUNNING -> if(live) MaterialTheme.colorScheme.primary else ForgeTextMuted
        ToolStatus.CANCELLED -> ForgeTextMuted
    }
    val icon=when {
        label.startsWith("MCP") -> Icons.Outlined.Hub
        label.contains("Searching") -> Icons.Outlined.Search
        label.contains("webpage") -> Icons.Outlined.Language
        label.contains("folder") || label.contains("Listing") -> Icons.Outlined.FolderOpen
        label.contains("Editing") || label.contains("Writing") -> Icons.Outlined.Edit
        label.contains("Verifying") || label.contains("Checking") -> Icons.AutoMirrored.Outlined.FactCheck
        label.contains("Created") -> Icons.AutoMirrored.Outlined.NoteAdd
        else -> Icons.Outlined.Description
    }
    val rail=ForgeHairline
    Column(modifier.fillMaxWidth().drawBehind {
        val x=11.dp.toPx()
        drawLine(rail,Offset(x,0f),Offset(x,size.height),1.dp.toPx())
    }) {
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).forgePress { expanded=!expanded },
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Icon(icon,null,Modifier.background(ForgeBackground).size(22.dp).padding(2.dp),tint=color)
            Column(Modifier.weight(1f).padding(vertical=6.dp)) {
                Text(label,style=MaterialTheme.typography.bodyMedium,maxLines=1,overflow=TextOverflow.Ellipsis,color=ForgeTextSecondary)
                target?.let { Text(it,style=MaterialTheme.typography.labelSmall.copy(fontFamily=FontFamily.Monospace),
                    maxLines=1,overflow=TextOverflow.Ellipsis,color=ForgeTextMuted) }
            }
            Column(horizontalAlignment=Alignment.End) {
                Text(statusLabel(log.status,live),style=MaterialTheme.typography.labelMedium,color=color)
                if(log.durationMs>0) Text(formatToolDuration(log.durationMs),style=MaterialTheme.typography.labelSmall,color=ForgeTextMuted)
            }
            Icon(if(expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if(expanded) "Hide details" else "Show execution details",Modifier.size(18.dp),tint=ForgeTextMuted)
        }
        AnimatedVisibility(expanded) {
            Surface(Modifier.padding(start=30.dp,bottom=10.dp).fillMaxWidth(),shape=RoundedCornerShape(16.dp),
                color=ForgeSurfaceVariant,border=BorderStroke(.5.dp,ForgeHairline)) {
                Column(Modifier.animateContentSize().padding(horizontal=12.dp,vertical=6.dp)) {
                    val clipboard=LocalClipboard.current
                    val scope=rememberCoroutineScope()
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(log.toolName,Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                        IconButton({
                            val text=listOf(log.toolName,args,log.output).filter(String::isNotBlank).joinToString("\n")
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Tool details",text))) }
                        }) { Icon(Icons.Outlined.ContentCopy,"Copy recorded details",Modifier.size(18.dp)) }
                    }
                    if(args.isNotBlank()) {
                        var full by rememberSaveable(log.id) { mutableStateOf(false) }
                        val details=remember(args) { runCatching {
                            detailsJson.encodeToString(JsonElement.serializer(),Json.parseToJsonElement(args))
                        }.getOrDefault(args) }
                        val preview=remember(details) { details.lineSequence().take(3).joinToString("\n").take(180) }
                        MonoOutput(if(full || preview==details) details else preview+"…")
                        if(preview!=details) TextButton({full=!full}) { Text(if(full) "Less detail" else "Show full details") }
                    }
                    if(log.output.isNotBlank()) {
                        HorizontalDivider(Modifier.padding(vertical=10.dp),.5.dp,ForgeHairline)
                        CollapsibleOutput(log.output)
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
    }
}

@Composable
private fun MonoOutput(value:String) {
    SelectionContainer {
        Text(value,Modifier.horizontalScroll(rememberScrollState()),softWrap=false,
            style=MaterialTheme.typography.bodyMedium.copy(fontFamily=FontFamily.Monospace,fontSize=13.sp,lineHeight=20.sp),
            color=ForgeTextPrimary)
    }
}

@Composable
internal fun CollapsibleOutput(text:String) {
    var full by rememberSaveable { mutableStateOf(false) }
    val count = remember(text) { text.lineSequence().count() }
    val preview = remember(text) { if (count <= 12) text else text.lineSequence().take(12).joinToString("\n") }
    MonoOutput(if (full) text else preview)
    LineToggle(count,full) { full=!full }
}

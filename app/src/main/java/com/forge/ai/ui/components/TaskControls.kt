package com.forge.ai.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.McpPendingApproval
import com.forge.ai.domain.runtime.TaskFiles
import com.forge.ai.domain.runtime.WorkerSettings
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

@Composable
fun TaskSettings(insert:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    FilterChip(false,{ open=true },{ Text("Tasks") })
    if(!open) return
    val context=LocalContext.current
    val settings=remember { WorkerSettings(context) }
    val scope=rememberCoroutineScope()
    var origin by remember { mutableStateOf(settings.address()) }
    var token by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest={ open=false },title={ Text("Project tasks") },text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Attach documents to start a fresh project, or use /project. Task commands bypass the model. Ordinary Agent requests may share file contents with configured tools.")
            Text("Local · /files, /read path, /write path followed by a new line and content, /delete path, /save path, /zip")
            Row {
                listOf("/files","/zip","/check").forEach { cmd ->
                    TextButton(onClick={ insert(cmd); open=false }) { Text(cmd) }
                }
            }
            Text("Optional Linux worker · /run command, /check, /repair, /pdf path. Each approved job sends the whole project to your server. Hosting may cost money. Never include credentials.")
            OutlinedTextField(origin,{ origin=it },label={ Text("HTTPS origin") },singleLine=true)
            OutlinedTextField(token,{ token=it },label={ Text("Worker token") },singleLine=true,
                visualTransformation=PasswordVisualTransformation())
            Text("Clear both fields and save to disconnect.")
            if(error) Text("Check the HTTPS origin and token (32–256 characters).")
        }
    },confirmButton={
        TextButton(onClick={ scope.launch {
            try {
                withContext(Dispatchers.IO) { settings.save(origin,token) }
                open=false
            } catch(e:CancellationException) { throw e }
              catch(e:Exception) { error=true }
        } }) { Text("Save") }
    },dismissButton={ TextButton(onClick={ open=false }) { Text("Close") } })
}

@Composable
fun TaskApproval(req:McpPendingApproval,resolve:(String,Boolean)->Unit) {
    key(req.requestId) {
        AlertDialog(onDismissRequest={ resolve(req.requestId,false) },title={ Text(req.toolName) },
            text={ Text(req.argumentsJson,Modifier.verticalScroll(rememberScrollState())) },
            confirmButton={ TextButton(onClick={ resolve(req.requestId,true) }) { Text("Allow once") } },
            dismissButton={ TextButton(onClick={ resolve(req.requestId,false) }) { Text("Deny") } })
    }
}

@Composable
fun TaskBubble(message:ChatMessage,status:String?) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var note by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth()) {
        if(message.toolLogs.isNotEmpty()) ToolActivityCard(message.toolLogs,message.isStreaming)
        if(message.isStreaming) ProcessingStatus(message.toolLogs,status)
        else Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.padding(14.dp)) {
            if(message.isError) Text("Task interrupted or failed",color=MaterialTheme.colorScheme.error)
            CollapsibleOutput(message.content)
            if(message.artifact.isNotEmpty()) {
                val zip=message.artifact.endsWith(".zip")
                val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(
                    if(zip) "application/zip" else "application/octet-stream")) { uri ->
                    if(uri!=null) scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                val root=TaskFiles(File(context.noBackupFilesDir,"tasks"),message.taskId).root
                                val id=UUID.fromString(message.artifact.substringBefore('.'))
                                val source=File(root,id.toString()+if(zip) ".zip" else ".bin")
                                require(source.isFile && source.canonicalFile.parentFile==root.canonicalFile)
                                source.inputStream().use { input ->
                                    checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { output ->
                                        check(input.copyTo(output)==source.length())
                                    }
                                }
                            }
                            note="Saved"
                        } catch(e:CancellationException) { throw e }
                          catch(e:Exception) { note="Save failed" }
                    }
                }
                OutlinedButton(onClick={ save.launch(message.artifactName) }) { Text("Save "+message.artifactName) }
                if(note.isNotEmpty()) Text(note)
            }
            }
        }
    }
}

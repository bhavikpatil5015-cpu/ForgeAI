package com.forge.ai.workspace

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal fun treeFlags(granted: Int): Int {
    val flags=granted and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    require(flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) { "Read permission required" }
    return flags
}

@Composable internal fun Workspace(session: Projects) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val project=session.current
    var folder by remember(project) { mutableStateOf("") }
    var query by remember(project) { mutableStateOf("") }
    var results by remember(project) { mutableStateOf(emptyList<Entry>()) }
    var refresh by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf<Uri?>(null) }
    fun runJob(reload: Boolean = true, block:suspend ()->Unit) {
        if(busy) return
        busy=true
        error=""
        scope.launch {
            try { block() } catch(cancel: CancellationException) { throw cancel } catch(e: Exception) { error=e.message ?: "Cannot access project" }
            finally { busy=false; if (reload) refresh++ }
        }
    }
    fun activate(key:String) {
        session.open(key)
        editor=false
    }
    fun show(path:String) = runJob(reload = false) {
        if(session.id.isEmpty()) session.open(".")
        if(session.tabs.none { it.path==path }) {
            val doc=withContext(Dispatchers.IO) { session.current.read(path) }
            if(session.tabs.none { it.path==path }) session.tabs.add(Tab(path,doc))
        }
        session.selected=path
        session.rememberTabs()
        editor=true
    }
    val openTree=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data=result.data
        val uri=data?.data
        if(result.resultCode==android.app.Activity.RESULT_OK && uri!=null) runJob {
            val key=withContext(Dispatchers.IO) {
                val resolver=context.contentResolver
                resolver.takePersistableUriPermission(uri,treeFlags(data.flags))
                check(resolver.persistedUriPermissions.any { it.uri==uri && it.isReadPermission }) {
                    "Folder access was not persisted"
                }
                session.register(uri)
            }
            activate(key)
        }
    }
    val importTree=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null) {
            importing=uri
            input=""
            action="Import copy"
        }
    }
    LaunchedEffect(project) {
        val files=session.savedTabs()
        for(path in files) {
            if(session.tabs.any { it.path==path }) continue
            val doc=withContext(Dispatchers.IO) { runCatching { project.read(path) }.getOrNull() }
            if(doc!=null && session.tabs.none { it.path==path }) session.tabs.add(Tab(path,doc))
        }
        if(session.tabs.none { it.path==session.selected }) session.selected=session.tabs.firstOrNull()?.path.orEmpty()
    }
    LaunchedEffect(project,folder,refresh,query) {
        val search = query.trim()
        val directory = folder
        if (search.isNotEmpty()) delay(200)
        results = emptyList()
        try {
            results=withContext(Dispatchers.IO) {
                if(search.isEmpty()) project.list(directory) else project.search(search) { ensureActive() }
            }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { error=e.message ?: "Reopen the folder to restore access" }
    }
    Actions {
        TextButton({ folder = ""; query = "" }, enabled = !busy) { Text(session.label(session.id)) }
        var prefix = ""
        for (part in parts(folder)) {
            val path = if (prefix.isEmpty()) part else "$prefix/$part"
            prefix = path
            Text("/", Modifier.align(Alignment.CenterVertically))
            TextButton({ folder = path; query = "" }, enabled = !busy) { Text(part) }
        }
    }
    Actions {
        TextButton({action="New project";input=""},enabled=!busy) { Text("New project") }
        TextButton({openTree.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))},enabled=!busy) { Text("Open folder") }
        TextButton({importTree.launch(null)},enabled=!busy) { Text("Import folder") }
        TextButton({runJob { activate(".") }},enabled=!busy) { Text("Shared workspace") }
        if(session.id.isNotEmpty()) TextButton({runJob {activate("")}},enabled=!busy) {Text("Disconnect")}
    }
    Actions {
        session.recent.filter { it!=session.id && it!="." && it!="" }.forEach { key ->
            TextButton({ runJob { activate(key) } },enabled=!busy) { Text(session.label(key)) }
        }
    }
    if(session.tabs.isNotEmpty()) Actions {
        session.tabs.forEach { tab ->
            TextButton({show(tab.path)}) { Text((if(tab.path==session.selected) "▸ " else "")+tab.path+if(tab.dirty) " *" else "") }
        }
    }
    OutlinedTextField(query,{ query=it },Modifier.fillMaxWidth(),singleLine=true,label={Text("Search paths and text in project")})
    Actions {
        if (query.isNotEmpty()) TextButton({ query = "" }) { Text("Clear") }
        else if (folder.isNotEmpty()) TextButton({ folder = folder.substringBeforeLast('/', "") }) { Text("Up") }
        listOf("New file","New folder").forEach { op ->
            TextButton({ action=op;input=if(folder.isBlank()) "" else "$folder/" },enabled=!busy) {Text(op)}
        }
        TextButton({refresh++;error=""}) {Text("Refresh")}
    }
    if(busy) LinearProgressIndicator()
    if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
    LazyColumn(Modifier.fillMaxWidth().heightIn(max=480.dp)) {
        items(results, contentType = { it.folder }) { item ->
            var menu by remember(item) { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({
                    if(item.folder) { folder=item.path;query="";error="" } else show(item.path)
                },Modifier.weight(1f),enabled=!busy) {
                    Icon(if (item.folder) Icons.Outlined.Folder else Icons.Outlined.Description,
                        if (item.folder) "Folder" else "File", Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(if (query.isBlank()) item.path.substringAfterLast('/') else item.path,
                        Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    IconButton({menu=true},enabled=!busy) { Icon(Icons.Outlined.MoreVert, "Actions for ${item.path}") }
                    DropdownMenu(menu,{menu=false}) {
                        val options=listOf("Rename","Copy","Move","Delete")+
                            if(item.folder && '/' !in item.path && session.id in listOf("", ".")) listOf("Open project") else emptyList()
                        options.forEach { op ->
                            DropdownMenuItem(text={Text(op)},onClick={
                                menu=false
                                if(op=="Open project") runJob {activate(item.path)}
                                else {
                                    source=item.path
                                    input=if(op=="Rename") source.substringAfterLast('/') else source
                                    action=op
                                }
                            })
                        }
                    }
                }
            }
        }
    }
    if(action.isNotBlank()) AlertDialog({action=""},title={Text(action)},text={
        if(action=="Delete") Text("Permanently delete $source and all its contents?")
        else OutlinedTextField(input,{input=it},singleLine=true,label={
            Text(if(action in listOf("Rename","Import copy","New project")) "Name" else "Project-relative path")
        })
    },confirmButton={TextButton({
        val op=action
        val value=input
        action=""
        runJob {
            when(op) {
                "New project","Import copy" -> {
                    check(session.tabs.none { it.dirty }) { "Save or close modified tabs first" }
                    require(parts(value).size==1)
                    withContext(Dispatchers.IO) {
                        val home=Project(session.home)
                        if(op=="New project") home.manage("New folder",value)
                        else Project(null,context,importing!!).importInto(home,value)
                    }
                    activate(value)
                }
                "New file","New folder" -> withContext(Dispatchers.IO) { project.manage(op,value) }
                else -> {
                    if(op!="Copy") check(session.tabs.none { it.path==source || it.path.startsWith("$source/") }) {
                        "Close the affected tabs first"
                    }
                    val dest=if(op=="Rename") {
                        require(parts(value).size==1)
                        source.removeSuffix(source.substringAfterLast('/'))+value
                    } else value
                    withContext(Dispatchers.IO) { project.manage(op,source,dest) }
                }
            }
        }
    }) {Text(action)}},dismissButton={TextButton({action=""}) {Text("Cancel")}})
    if(editor) session.tabs.firstOrNull { it.path==session.selected }?.let {
        Editor(session,it) { editor=false; refresh++ }
    }
}

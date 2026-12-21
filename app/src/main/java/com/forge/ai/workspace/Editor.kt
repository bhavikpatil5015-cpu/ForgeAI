package com.forge.ai.workspace

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.langs.textmate.*
import io.github.rosemoe.sora.langs.textmate.registry.*
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion
import org.eclipse.tm4e.core.registry.IThemeSource
import kotlinx.coroutines.*
import androidx.lifecycle.repeatOnLifecycle

private object Syntax {
    private var ready = false
    @Synchronized fun prepare(context: Context) {
        if(ready) return
        FileProviderRegistry.getInstance().addFileProvider(AssetsFileResolver(context.assets))
        context.assets.open("textmate/abyss.json").use {
            ThemeRegistry.getInstance().loadTheme(ThemeModel(IThemeSource.fromInputStream(it,"abyss.json",null)).apply { setDark(true) })
        }
        GrammarRegistry.getInstance().loadGrammars("textmate/languages.json")
        ready = true
    }
    fun scope(path: String) = when(path.substringAfterLast('.').lowercase()) {
        "kt","kts" -> "source.kotlin"
        "java" -> "source.java"
        "dart" -> "source.dart"
        "js","mjs","cjs" -> "source.js"
        "ts" -> "source.ts"
        "py" -> "source.python"
        "html","htm" -> "text.html.basic"
        "css" -> "source.css"
        "json" -> "source.json"
        "xml" -> "text.xml"
        "md","markdown" -> "text.html.markdown"
        else -> null
    }
}

@Composable internal fun Actions(content: @Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),content=content)
}

@Composable internal fun Editor(session: Projects, tab: Tab, dismiss: ()->Unit) {
    val project = session.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf("") }
    var wrap by remember { mutableStateOf(false) }
    var find by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var editor by remember { mutableStateOf<CodeEditor?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    fun runAction(block: suspend ()->Unit) {
        if(busy) return
        busy=true
        error=""
        scope.launch {
            try { block() } catch(cancel: CancellationException) { throw cancel } catch(e: Exception) { error=e.message ?: "File operation failed" }
            finally { busy=false }
        }
    }
    fun close() {
        session.tabs.remove(tab)
        session.selected=session.tabs.lastOrNull()?.path.orEmpty()
        session.rememberTabs()
        if(session.tabs.isEmpty()) dismiss()
    }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(tab, owner) {
        owner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (isActive) {
                val base = tab.base
                val changed = withContext(Dispatchers.IO) {
                    runCatching { project.read(tab.path) != base }.getOrDefault(true)
                }
                if (base === tab.base) tab.external = changed
                delay(3500)
            }
        }
    }
    Dialog({ if(!busy) dismiss() },DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize().imePadding()) {
            Column {
                Actions {
                    TextButton({ dismiss() },enabled=!busy) { Text("Files") }
                    session.tabs.forEach { t ->
                        TextButton({ session.selected=t.path; session.rememberTabs() },enabled=!busy) {
                            Text((if(t===tab) "▸ " else "")+t.path+(if(t.dirty) " *" else ""))
                        }
                    }
                    TextButton({ if(tab.dirty) confirm="Close" else close() },enabled=!busy) { Text("Close") }
                }
                if(tab.external) Text("Changed or unavailable on disk. Compare before reloading.",color=MaterialTheme.colorScheme.error)
                if(!tab.base.writable) Text("Read only")
                if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
                Actions {
                    TextButton({
                        val raw=tab.base.encode(tab.value)
                        runAction {
                            tab.base=withContext(Dispatchers.IO) { project.save(tab.path,tab.base,raw) }
                            tab.external=false
                        }
                    },enabled=tab.dirty && !busy && !tab.external && tab.base.writable) { Text("Save") }
                    TextButton({ editor?.undo() },enabled=tab.base.writable) { Text("Undo") }
                    TextButton({ editor?.redo() },enabled=tab.base.writable) { Text("Redo") }
                    TextButton({ find=!find }) { Text("Find") }
                    TextButton({ editor?.indentSelection() },enabled=tab.base.writable) { Text("Indent") }
                    TextButton({ editor?.unindentSelection() },enabled=tab.base.writable) { Text("Outdent") }
                    TextButton({ wrap=!wrap }) { Text(if(wrap) "Unwrap" else "Wrap") }
                    TextButton({ runAction {
                        val disk=withContext(Dispatchers.IO) { project.read(tab.path) }
                        preview=withContext(Dispatchers.Default) { diff(tab.path,disk.text,tab.value) }
                    } }) { Text("Compare") }
                    session.tabs.filter { it!==tab }.forEach { other ->
                        TextButton({
                            runAction { preview=withContext(Dispatchers.Default) {
                                diff(other.path,other.value,tab.value).replaceFirst("+++ ${other.path}","+++ ${tab.path}")
                            } }
                        }) { Text("Compare with ${other.path}") }
                    }
                    TextButton({ confirm="Reload" }) { Text("Reload") }
                }
                if(find) {
                    Row {
                        OutlinedTextField(query,{query=it},Modifier.weight(1f),singleLine=true,label={Text("Find")})
                        OutlinedTextField(replacement,{replacement=it},Modifier.weight(1f),singleLine=true,label={Text("Replace")})
                    }
                    Actions {
                        TextButton({ editor?.searcher?.gotoPrevious() },enabled=query.isNotEmpty()) { Text("Previous") }
                        TextButton({ editor?.searcher?.gotoNext() },enabled=query.isNotEmpty()) { Text("Next") }
                        TextButton({ editor?.searcher?.replaceCurrentMatch(replacement) },enabled=query.isNotEmpty() && tab.base.writable) { Text("Replace") }
                        TextButton({ editor?.searcher?.replaceAll(replacement) },enabled=query.isNotEmpty() && tab.base.writable) { Text("Replace all") }
                    }
                }
                LaunchedEffect(editor,find,query) {
                    editor?.searcher?.let {
                        if(find && query.isNotEmpty()) it.search(query,EditorSearcher.SearchOptions(false,false))
                        else it.stopSearch()
                    }
                }
                key(tab,generation) {
                    AndroidView(factory={ context ->
                        CodeEditor(context).apply {
                            editor=this
                            setLineNumberEnabled(true)
                            getComponent(EditorAutoCompletion::class.java).setEnabled(false)
                            setText(tab.buffer ?: tab.value,true,null)
                            tab.buffer=text
                            subscribeEvent(ContentChangeEvent::class.java) { _,_ -> tab.value=text.toString() }
                        }
                    },modifier=Modifier.fillMaxSize(),onRelease={ it.release() },update={
                        it.setEditable(tab.base.writable)
                        if(it.isWordwrap!=wrap) it.setWordwrap(wrap)
                    })
                    LaunchedEffect(editor,tab) {
                        val view=editor ?: return@LaunchedEffect
                        val language=Syntax.scope(tab.path) ?: return@LaunchedEffect
                        try {
                            withContext(Dispatchers.IO) { Syntax.prepare(view.context.applicationContext) }
                            view.colorScheme=TextMateColorScheme.create(ThemeRegistry.getInstance())
                            view.setEditorLanguage(TextMateLanguage.create(language,false))
                        } catch(e:Exception) { error="Highlighting unavailable: ${e.message}" }
                    }
                }
            }
        }
        preview?.let {
            AlertDialog({preview=null},title={Text("Compare changes")},text={
                Text(it,Modifier.verticalScroll(rememberScrollState()),style=MaterialTheme.typography.bodySmall, fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace)
            },confirmButton={TextButton({preview=null}) {Text("Done")}})
        }
        if(confirm.isNotEmpty()) AlertDialog({confirm=""},title={Text("$confirm and discard edits?")},
            confirmButton={TextButton({
                if(confirm=="Close") close() else runAction {
                    val doc=withContext(Dispatchers.IO) { project.read(tab.path) }
                    tab.base=doc
                    tab.buffer=null
                    tab.value=doc.text
                    tab.external=false
                    generation++
                }
                confirm=""
            }) {Text(confirm)}},dismissButton={TextButton({confirm=""}) {Text("Cancel")}})
    }
}

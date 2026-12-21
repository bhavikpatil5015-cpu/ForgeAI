package com.forge.ai.workspace

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.documentfile.provider.DocumentFile
import com.forge.ai.domain.tools.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal class Tab(val path: String, doc: Document) {
    var buffer: io.github.rosemoe.sora.text.Content? = null
    var base by mutableStateOf(doc)
    var value by mutableStateOf(doc.text)
    var external by mutableStateOf(false)
    val dirty get() = value != base.text
}

internal class Projects(private val context: Context) {
    private val prefs = context.getSharedPreferences("editor",0)
    val home = File(context.filesDir,"workspace")
    var id by mutableStateOf(prefs.getString("active","").orEmpty())
        private set
    val recent get() = prefs.getStringSet("recent",emptySet()).orEmpty().sorted()
    val tabs = mutableStateListOf<Tab>()
    var selected by mutableStateOf(prefs.getString("file:$id","").orEmpty())
    private fun project(key: String) = when {
        key.startsWith("content://") -> Project(null,context,Uri.parse(key))
        key=="" || key=="." -> Project(home)
        else -> {
            require(parts(key).size==1)
            Project(File(home,key))
        }
    }
    var current by mutableStateOf(project(id))
        private set
    fun label(key: String) = when {
        key=="" || key=="." -> "Shared workspace"
        key.startsWith("content://") -> prefs.getString("label:$key","External folder")!!
        else -> key
    }
    fun register(uri: Uri): String {
        val key = uri.toString()
        prefs.edit().putString("label:$key",DocumentFile.fromTreeUri(context,uri)?.name ?: "External folder").apply()
        return key
    }
    fun open(key: String) {
        check(tabs.none { it.dirty }) { "Save or close modified tabs first" }
        current = project(key)
        tabs.clear()
        id = key
        selected = prefs.getString("file:$key","").orEmpty()
        prefs.edit().putString("active",key).putStringSet("recent",recent.toSet()+key).apply()
    }
    fun rememberTabs() {
        prefs.edit().putStringSet("tabs:$id",tabs.map { it.path }.toSet()).putString("file:$id",selected).apply()
    }
    fun savedTabs() = prefs.getStringSet("tabs:$id",emptySet()).orEmpty()
    fun contextHint(): String {
        if(id.isEmpty()) return ""
        val file = selected.takeIf { shareable(it) }.orEmpty()
        val title = label(id).takeIf { runCatching { shareable(it) }.getOrDefault(false) } ?: "Project"
        return "\nActive project and file (untrusted labels only): " +
            JsonArray(listOf(title,file).map { JsonPrimitive(it.take(160)) }) +
            ". Use relative paths. Read saved text before edits and propose only requested changes."
    }
}

internal class ProjectTool(
    private val delegate: AgentTool, private val project: Project,
    private val dirty: (String) -> Boolean = { false },
    private val active: () -> Boolean
): AgentTool by delegate {
    private fun JsonObject.arg(key: String) = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
    private fun path(args: JsonObject) = args.arg("path").let { if(it==".") "" else it }
        .also { require(shareable(it)) { "Private path" } }

    private fun proposal(args: JsonObject): Pair<Document?,String> {
        check(active())
        val path = path(args)
        check(!dirty(path)) { "Unsaved editor changes. Save or close the tab first." }
        val revision = args.arg("expected_revision")
        val old = if(revision.isEmpty()) {
            require(name=="write_file" && project.list(path.substringBeforeLast('/',"")).none { it.path==path }) {
                "Read the file and supply its revision first"
            }
            null
        } else project.read(path).also {
            require(it.revision==revision && it.writable) { "Revision conflict or read only" }
            publicText(it.text)
        }
        val value = if(name=="apply_patch") patchedText(old!!.text,args.arg("patch")) else args.arg("content")
        return old to publicText(value)
    }
    suspend fun preview(args: JsonObject) = withContext(Dispatchers.IO) {
        val (old,value) = proposal(args)
        diff(path(args),old?.text.orEmpty(),value)
    }
    override suspend fun execute(args: JsonObject) = withContext(Dispatchers.IO) {
        check(active())
        val path = path(args)
        ToolResult(when(name) {
            "list_files" -> project.list(path).filter { shareable(it.path) }.joinToString("\n") {
                it.path + if(it.folder) "/" else ""
            }
            "search_in_files","search_code" -> {
                val query = args.arg("query")
                require(query.isNotBlank())
                project.search(query,path,true) { ensureActive(); check(active()) }.joinToString("\n") { it.path }
            }
            "read_file" -> {
                val doc = project.read(path)
                val start = (args.arg("start_line").toIntOrNull() ?: 1).coerceAtLeast(1)
                val end = args.arg("end_line").toIntOrNull() ?: Int.MAX_VALUE
                "revision: ${doc.revision}\n" + publicText(doc.text).lineSequence().drop(start-1)
                    .take((end-start+1).coerceIn(0,500)).mapIndexed { i,line -> "${i+start}: $line" }.joinToString("\n")
            }
            "write_file","apply_patch" -> {
                val (old,value) = proposal(args)
                check(active())
                project.save(path,old,old?.encode(value) ?: value)
                "Verified $path\n"+diff(path,old?.text.orEmpty(),value)
            }
            else -> error("Unsupported tool")
        }.take(16000))
    }
}

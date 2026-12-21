package com.forge.ai.workspace

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.*
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import com.forge.ai.domain.tools.*

private const val LIMIT = 2 * 1024 * 1024

internal fun parts(path: String): List<String> {
    if (path.isEmpty()) return emptyList()
    return path.split('/').onEach {
        require(it.isNotBlank() && it == it.trim() && it != "." && it != ".." &&
            it.none { c -> c.isISOControl() || c == '\\' || c == ':' }) { "Invalid relative path" }
    }
}

internal fun shareable(path: String) = parts(path).none {
    it.startsWith(".") || it.lowercase().let { name ->
        name in setOf("uploads","skills","local.properties","gradle.properties","google-services.json","build","node_modules") ||
            Regex("secret|credential|password|private|token|keystore|id_rsa|id_ed25519|api[_-]?key|\\.(pem|key|p12|jks|pfx|env|db)$").containsMatchIn(name)
    }
}

internal fun publicText(text: String): String {
    require((text.isBlank() || com.forge.ai.domain.model.MemoryPromptFormatter.safe(text)) &&
        !Regex("""(?i)-----BEGIN .*PRIVATE KEY|(?:password|passwd|secret|api[_-]?key|token|authorization)["']?\s*[:=]|bearer\s+\S+|(?:sk-|gh[pousr]_|github_pat_|AKIA|AIza)[\w-]{12,}|://[^/\s]+:[^/\s]+@""").containsMatchIn(text)) {
        "Possible credentials. Use the local editor."
    }
    return text
}

internal data class Entry(val path: String, val folder: Boolean)
internal data class Document(val raw: String, val writable: Boolean) {
    val text get() = raw.removePrefix("\uFEFF")
    fun encode(value: String) = (if (raw.startsWith('\uFEFF')) "\uFEFF" else "") + value
    val revision get() = NativeEditingEngine.revision(raw)
}

// Resolve each component through its parent. Never interpret a provider ID as a filesystem path.
internal class Project(private val root: File?, private val context: Context? = null, private val tree: Uri? = null) {
    private inner class Node(val file: File?, val doc: DocumentFile?) {
        init { if (file != null) require(!Files.isSymbolicLink(file.toPath())) { "Symbolic link blocked" } }
        val name get() = file?.name ?: doc!!.name.orEmpty()
        val folder get() = file?.isDirectory ?: doc!!.isDirectory
        val writable get() = file?.canWrite() ?: (doc!!.canWrite() && context!!.checkUriPermission(
            doc.uri,android.os.Process.myPid(),android.os.Process.myUid(),
            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==android.content.pm.PackageManager.PERMISSION_GRANTED)
        fun children(): List<Node> {
            check(folder) { "Folder unavailable. Reopen the project." }
            return file?.listFiles()?.filterNot { Files.isSymbolicLink(it.toPath()) }?.map { Node(it,null) }
                ?: doc?.listFiles()?.map { Node(null,it) } ?: error("Cannot list folder")
        }
        fun child(name: String): Node? {
            if (file != null) return Node(File(file,name),null).takeIf { it.file!!.exists() }
            val matches = children().filter { it.name == name }
            require(matches.size <= 1) { "Ambiguous file name" }
            return matches.firstOrNull()
        }
        fun create(name: String, directory: Boolean): Node {
            check(child(name)==null) { "Destination exists" }
            if (file != null) {
                val target = File(file,name)
                check(if(directory) target.mkdir() else target.createNewFile())
                return Node(target,null)
            }
            val created = if(directory) doc!!.createDirectory(name) else doc!!.createFile("application/octet-stream",name)
            return Node(null,checkNotNull(created) { "Cannot create $name" }).also {
                if(it.name != name) { created.delete(); error("Provider changed the file name") }
            }
        }
        fun input() = file?.inputStream() ?: checkNotNull(context!!.contentResolver.openInputStream(doc!!.uri))
        fun output() = file?.outputStream() ?: checkNotNull(context!!.contentResolver.openOutputStream(doc!!.uri,"wt"))
        fun remove() {
            if(file != null && folder) children().forEach { it.remove() }
            check(file?.delete() ?: doc!!.delete()) { "Delete failed" }
        }
        fun copy(parent: Node, name: String, depth: Int = 0) {
            require(depth < 100)
            if(file != null && folder) require(file.listFiles()!!.none { Files.isSymbolicLink(it.toPath()) })
            val target = parent.create(name,folder)
            try {
                if (folder) children().forEach {
                    val childName = it.name
                    require(parts(childName).size == 1)
                    it.copy(target, childName, depth + 1)
                } else input().use { src -> target.output().use { src.copyTo(it) } }
            } catch (failure: Exception) {
                // Only roll back the destination created by this copy.
                runCatching { target.remove() }.onFailure { failure.addSuppressed(it) }
                throw failure
            }
        }
    }
    private fun node(path: String): Node {
        val start = if(root!=null) Node(root,null) else Node(null,DocumentFile.fromTreeUri(context!!,tree!!)!!)
        return parts(path).fold(start) { parent, name -> checkNotNull(parent.child(name)) { "Missing file or permission" } }
    }
    private fun parent(path: String): Node {
        require(parts(path).isNotEmpty())
        return node(path.substringBeforeLast('/',""))
    }
    fun list(path: String) = node(path).children().mapNotNull {
        val name = it.name
        if(runCatching { parts(name).size==1 }.getOrDefault(false))
            Entry(if(path.isEmpty()) name else "$path/$name",it.folder) else null
    }.sortedWith(compareByDescending<Entry> { it.folder }.thenBy { it.path })
    fun read(path: String): Document = read(node(path))
    private fun read(target: Node): Document {
        require(!target.folder)
        require((target.file?.length() ?: 0L) <= LIMIT) { "Text limit is 2 MiB" }
        val bytes = target.input().use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while(true) {
                val n = stream.read(buf)
                if(n<0) break
                require(out.size()+n <= LIMIT) { "Text limit is 2 MiB" }
                out.write(buf,0,n)
            }
            out.toByteArray()
        }
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        require('\u0000' !in text) { "Binary file" }
        return Document(text,target.writable)
    }
    @Synchronized fun save(path: String, expected: Document?, raw: String): Document {
        val bytes = raw.toByteArray()
        require(bytes.size <= LIMIT && '\u0000' !in raw && bytes.toString(Charsets.UTF_8)==raw) { "Invalid or oversized UTF-8 text" }
        val target = if(expected==null) parent(path).create(path.substringAfterLast('/'),false) else node(path)
        check(target.writable) { "Read only" }
        fun verify() {
            check(read(path).raw == (expected?.raw ?: "")) { "External change. Compare or reload before saving." }
        }
        val file = target.file
        if(file!=null) {
            val temp = File.createTempFile(".forge-", ".tmp",file.parentFile)
            try {
                temp.outputStream().use { it.write(bytes); it.fd.sync() }
                verify()
                Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
            } finally { temp.delete() }
        } else {
            verify()
            target.output().use { it.write(bytes) }
        }
        return read(path).also { check(it.raw==raw) { "Save verification failed" } }
    }
    @Synchronized fun manage(action: String, path: String, dest: String = "") {
        val sourceParent = parent(path)
        val name = path.substringAfterLast('/')
        when(action) {
            "New file","New folder" -> sourceParent.create(name,action=="New folder")
            "Delete" -> node(path).remove()
            "Copy","Move","Rename" -> {
                require(dest!=path && !dest.startsWith("$path/"))
                val source = node(path)
                val into = parent(dest)
                val next = dest.substringAfterLast('/')
                check(into.child(next)==null) { "Destination exists" }
                when {
                    action=="Copy" -> source.copy(into,next)
                    source.file!=null -> Files.move(source.file.toPath(),File(into.file,next).toPath())
                    path.substringBeforeLast('/',"")==dest.substringBeforeLast('/',"") -> check(source.doc!!.renameTo(next))
                    else -> {
                        require(next==name) { "Move using the original name, then rename separately" }
                        check(android.provider.DocumentsContract.moveDocument(context!!.contentResolver,
                        source.doc!!.uri,sourceParent.doc!!.uri,into.doc!!.uri)!=null) { "Provider cannot move this item" }
                    }
                }
            }
            else -> error("Unknown operation")
        }
    }
    fun importInto(local: Project, name: String) {
        require(parts(name).size==1)
        node("").copy(local.node(""),name)
    }
    fun search(query: String, start: String="", agent: Boolean=false, checkActive: ()->Unit = {}): List<Entry> {
        val result = mutableListOf<Entry>()
        fun visit(parent: Node, dir: String, depth: Int) {
            if(depth>80) return
            checkActive()
            val children = parent.children().groupBy { it.name }
            for ((name, matches) in children) {
                checkActive()
                if (matches.size != 1 || !runCatching { parts(name).size == 1 }.getOrDefault(false)) continue
                val child = matches.single()
                val item = Entry(if (dir.isEmpty()) name else "$dir/$name", child.folder)
                if(agent && !shareable(item.path)) continue
                if(item.path.contains(query,true) || !item.folder && runCatching {
                    val text = read(child).text
                    (!agent || publicText(text)==text) && text.contains(query,true)
                }.getOrDefault(false)) result.add(item)
                if(item.folder) visit(child,item.path,depth+1)
            }
        }
        visit(node(start), start, 0)
        return result.sortedBy { it.path }
    }
}

internal fun diff(path: String, old: String, new: String) =
    NativeFileChange(path=path,before=FileSnapshot(path,old,"",true),after=new).diff

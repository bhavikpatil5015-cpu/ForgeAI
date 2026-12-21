package com.forge.ai.domain.runtime

import com.forge.ai.data.local.WorkspaceRepository
import com.forge.ai.domain.tools.WorkspaceTools
import kotlinx.coroutines.*
import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.zip.*

/** One immutable import plus a writable copy per task. No path is derived from chat prose. */
class TaskFiles(private val store: File, val id: String) {
    init { require(UUID.fromString(id).toString()==id) }
    val root = File(store,id)
    val work = File(root,"workspace")
    val repository by lazy { WorkspaceRepository(root) }
    val tools by lazy { WorkspaceTools(work,repository) }

    suspend fun import(inputs:List<File>,returned:Boolean=false) = withContext(Dispatchers.IO) {
        require(inputs.size<=4 && !root.exists())
        store.mkdirs()
        val stage=Files.createTempDirectory(store.toPath(),".import-").toFile()
        try {
            val dir=File(stage,"workspace")
            check(dir.mkdir())
            val limits=Limits(dir)
            for(file in inputs) {
                ensureActive()
                require(file.isFile && file.length() in 0..(if(returned) 68L*1024*1024 else MAX_INPUT))
                val name=file.name
                val lower=name.lowercase()
                file.inputStream().buffered().use { src ->
                    when {
                        lower.endsWith(".zip") -> ZipInputStream(src).use { zip ->
                            while(true) {
                                val entry=zip.nextEntry ?: break
                                if(entry.isDirectory) require(zip.read()==-1) { "Nonempty directory entry" }
                                limits.write(entry.name,zip,entry.isDirectory,-1)
                                zip.closeEntry()
                            }
                        }
                        lower.endsWith(".tgz") || lower.endsWith(".tar.gz") ->
                            GZIPInputStream(src).use { limits.tar(it) }
                        lower.endsWith(".tar") -> limits.tar(src)
                        lower.endsWith(".gz") -> GZIPInputStream(src).use { limits.write(name.dropLast(3),it,false,-1) }
                        else -> limits.write(name,src,false,file.length())
                    }
                }
            }
            check(returned || inputs.isEmpty() || limits.files>0) { "No readable files in attachment" }
            ensureActive()
            Files.move(stage.toPath(),root.toPath(),StandardCopyOption.ATOMIC_MOVE)
            Unit
        } finally { stage.deleteRecursively() }
    }

    private class Limits(val base:File) {
        var files=0
        var entries=0
        var bytes=0L
        val buffer=ByteArray(32768)
        suspend fun write(raw:String, input:InputStream, directory:Boolean, length:Long) {
            currentCoroutineContext().ensureActive()
            require(++entries<=MAX_FILES && length in -1..MAX_FILE) { "Archive limit exceeded" }
            val path=raw.removePrefix("./").removeSuffix("/")
            if(directory && (path=="." || path.isEmpty())) return
            val parts=path.split('/')
            require(path.length in 1..300 && parts.size<=16 && parts.none { it.isBlank() || it==".." || it=="." ||
                it.startsWith(".forge-") || it.contains(':') || it.contains('\\') || it.any(Char::isISOControl) }) { "Unsafe archive path" }
            val out=File(base,path)
            require(out.canonicalFile.toPath().startsWith(base.canonicalFile.toPath()))
            if(directory) {
                require(length<=0 && (out.isDirectory || out.mkdirs()))
                return
            }
            out.parentFile?.mkdirs()
            check(out.createNewFile()) { "Duplicate archive path" }
            files++
            var n=0L
            out.outputStream().use { dest ->
                while(length<0 || n<length) {
                    currentCoroutineContext().ensureActive()
                    val k=input.read(buffer,0,if(length<0) buffer.size else minOf(buffer.size.toLong(),length-n).toInt())
                    if(k<0) { require(length<0) { "Truncated archive" }; break }
                    bytes+=k
                    n+=k
                    require(n<=MAX_FILE && bytes<=MAX_TOTAL) { "Expanded attachment too large" }
                    dest.write(buffer,0,k)
                }
            }
        }

        // USTAR regular files and directories only. Reject links, devices, sparse and extension headers.
        suspend fun tar(input:InputStream) {
            val stream=DataInputStream(input)
            val h=ByteArray(512)
            fun field(start:Int,count:Int)=String(h,start,count,Charsets.UTF_8).substringBefore('\u0000')
            while(true) {
                stream.readFully(h)
                if(h.all { it==0.toByte() }) {
                    stream.readFully(h)
                    require(h.all { it==0.toByte() })
                    return
                }
                val sum=h.indices.sumOf { if(it in 148..155) 32L else h[it].toLong() and 255L }
                require(field(148,8).trim().toLong(8)==sum) { "Invalid TAR checksum" }
                val type=h[156].toInt()
                require(type==0 || type==48 || type==53) { "Unsupported TAR entry type" }
                val size=field(124,12).trim().toLong(8)
                require(size>=0)
                val prefix=field(345,155)
                val name=field(0,100)
                write(if(prefix.isEmpty()) name else "$prefix/$name",stream,type==53,size)
                stream.readFully(h,0,((512-size%512)%512).toInt())
            }
        }
    }

    fun inventory():List<File> {
        require(work.isDirectory)
        val entries=work.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }
            .filter { it.isFile && !Files.isSymbolicLink(it.toPath()) && !it.name.startsWith(".forge-") }
            .take(MAX_FILES+1).toList()
        require(entries.size<=MAX_FILES && entries.all { it.length()<=MAX_FILE } && entries.sumOf { it.length() }<=MAX_TOTAL)
        return entries
    }

    fun describe():String {
        val files=inventory()
        val markers=mapOf("package.json" to "Node.js","pyproject.toml" to "Python","requirements.txt" to "Python",
            "build.gradle" to "Gradle","build.gradle.kts" to "Gradle","Cargo.toml" to "Rust","go.mod" to "Go",
            "pom.xml" to "Maven","Makefile" to "Make","AndroidManifest.xml" to "Android")
        val detected=files.mapNotNull { file -> markers[file.name]?.let { "$it · ${file.relativeTo(work).invariantSeparatorsPath}" } }
        return "${files.size} files · ${files.sumOf { it.length() }} bytes\n"+
            detected.take(12).joinToString("\n")+"\n"+tools.listFiles(".",2).output.take(2800)
    }

    suspend fun export():File=withContext(Dispatchers.IO) {
        val tmp=File.createTempFile("export-", ".tmp",root)
        try {
            ZipOutputStream(tmp.outputStream().buffered()).use { zip ->
                for(file in inventory()) {
                    ensureActive()
                    zip.putNextEntry(ZipEntry(file.relativeTo(work).invariantSeparatorsPath))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
            val result=File(root,"${UUID.randomUUID()}.zip")
            check(tmp.renameTo(result))
            result
        } finally { tmp.delete() }
    }
    companion object {
        const val MAX_INPUT=25L*1024*1024
        const val MAX_FILE=25L*1024*1024
        const val MAX_TOTAL=64L*1024*1024
        const val MAX_FILES=4096
    }
}

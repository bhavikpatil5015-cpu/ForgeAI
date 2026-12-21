package com.forge.ai.data.local

import android.content.Context
import com.forge.ai.domain.model.ForgeTask
import com.forge.ai.domain.model.WorkspaceFileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class WorkspaceRepository(private val root: File) {
    constructor(context: Context) : this(context.filesDir)

    private val workspaceDir = File(root, "workspace").apply { mkdirs() }
    private val historyDir = File(root, "workspace_history").apply { mkdirs() }
    private val tasksFile = File(root, "forge_tasks.json")
    private val writeMutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _files = MutableStateFlow<List<WorkspaceFileItem>>(emptyList())
    val files: StateFlow<List<WorkspaceFileItem>> = _files.asStateFlow()

    private val _tasks = MutableStateFlow<List<ForgeTask>>(loadTasks())
    val tasks: StateFlow<List<ForgeTask>> = _tasks.asStateFlow()

    init {
        File(root, "forge_workspace").listFiles()?.forEach { old ->
            val target = File(workspaceDir, old.name)
            if (!target.exists()) old.copyRecursively(target, overwrite = false)
        }
        refreshFilesSync()
    }

    private fun sanitizeFileName(rawName: String): String {
        val cleaned = rawName.trim().replace("\\", "/").trimStart('/')
        require(cleaned.isNotBlank() && cleaned.split('/').none { it == "." || it == ".." || it.isBlank() }) {
            "Invalid file name: '$rawName'"
        }
        return cleaned
    }

    private fun refreshFilesSync() {
        val items = workspaceDir.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }
            .filterNot { Files.isSymbolicLink(it.toPath()) }.drop(1)
            .filter { it.isFile && !it.path.contains("/.forge-") }
            .map { file ->
                val preview = runCatching {
                    file.inputStream().use { input ->
                        val bytes = ByteArray(220)
                        val count = input.read(bytes)
                        if (count > 0) String(bytes, 0, count, Charsets.UTF_8) else ""
                    }
                }.getOrDefault("")
                WorkspaceFileItem(
                    name = file.relativeTo(workspaceDir).invariantSeparatorsPath,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    preview = preview
                )
            }.sortedByDescending { it.lastModifiedMs }.toList()
        _files.value = items
    }

    suspend fun refreshFiles() = withContext(Dispatchers.IO) {
        refreshFilesSync()
    }

    suspend fun writeFile(name: String, content: String, expectedRevision: String? = null): Result<WorkspaceFileItem> =
        withContext(Dispatchers.IO) { writeMutex.withLock {
            runCatching {
                val safeName = sanitizeFileName(name)
                val target = safeFile(safeName)
                val existing = if (target.isFile && target.length()<=1024*1024) target.readText() else null
                if (expectedRevision!=null) {
                    require(!target.exists() && expectedRevision.isEmpty() ||
                        existing!=null &&
                        com.forge.ai.domain.tools.NativeEditingEngine.revision(existing)==expectedRevision) {
                        "Revision conflict. Read the file again before editing."
                    }
                }
                target.parentFile?.mkdirs()
                if (target.isFile) {
                    if (existing != content) saveVersion(safeName, target)
                }
                val temporary = File.createTempFile(".forge-write-", ".tmp", target.parentFile)
                try {
                    temporary.outputStream().use { output ->
                        output.write(content.toByteArray(Charsets.UTF_8))
                        output.flush()
                        (output as java.io.FileOutputStream).fd.sync()
                    }
                    Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } finally { temporary.delete() }
                check(target.readText()==content) { "Read-back verification failed. Inspect saved versions." }
                refreshFilesSync()
                _files.value.firstOrNull { it.name == safeName }
                    ?: WorkspaceFileItem(safeName, target.length(), target.lastModified(), content.take(220))
            }
        } }

    suspend fun readFile(name: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = sanitizeFileName(name)
            val target = safeFile(safeName)
            require(target.exists() && target.isFile) { "File '$safeName' not found in workspace." }
            target.readText()
        }
    }

    suspend fun deleteFile(name: String): Boolean = withContext(Dispatchers.IO) { writeMutex.withLock {
        val safeName = runCatching { sanitizeFileName(name) }.getOrNull() ?: return@withLock false
        val target = runCatching { safeFile(safeName) }.getOrNull() ?: return@withLock false
        if (target.isFile) saveVersion(safeName, target)
        val deleted = target.exists() && target.delete()
        refreshFilesSync()
        deleted
        }
    }

    private fun safeFile(path: String): File {
        var target = workspaceDir
        for (part in sanitizeFileName(path).split('/')) {
            target = File(target, part)
            require(!Files.isSymbolicLink(target.toPath())) { "Symbolic link blocked" }
        }
        target = target.canonicalFile
        require(target.path.startsWith(workspaceDir.canonicalPath + File.separator)) { "Invalid workspace path" }
        return target
    }

    private fun versionDir(name: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(sanitizeFileName(name).toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(historyDir, digest).apply { mkdirs() }
    }

    private fun saveVersion(name: String, source: File) {
        val dir = versionDir(name)
        val snapshot = File(dir, "${System.currentTimeMillis()}-${java.util.UUID.randomUUID()}.txt")
        try {
            source.copyTo(snapshot)
        } catch (failure: Exception) {
            snapshot.delete()
            throw failure
        }
        dir.listFiles()?.sortedByDescending { it.name }?.drop(50)?.forEach { it.delete() }
    }

    suspend fun fileVersions(name: String): List<String> = withContext(Dispatchers.IO) {
        runCatching { versionDir(name).listFiles()?.sortedByDescending { it.name }?.map { it.name }.orEmpty() }
            .getOrDefault(emptyList())
    }

    suspend fun readVersion(name: String, version: String): String? = withContext(Dispatchers.IO) {
        if (!Regex("[0-9]+-[0-9a-f-]+\\.txt").matches(version)) return@withContext null
        runCatching { File(versionDir(name), version).takeIf { it.isFile }?.readText() }.getOrNull()
    }

    suspend fun restoreVersion(name: String, version: String, expectedRevision:String?=null): Boolean {
        val content = readVersion(name, version) ?: return false
        return writeFile(name, content,expectedRevision).isSuccess
    }

    suspend fun createProject(name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { safeFile(name).mkdirs().also { refreshFilesSync() } }.getOrDefault(false)
    }

    suspend fun createDirectory(name: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { safeFile(name).mkdirs().also { refreshFilesSync() } }.getOrDefault(false)
    }

    suspend fun deleteProject(name: String): Boolean = withContext(Dispatchers.IO) { writeMutex.withLock {
        runCatching {
            require('/' !in sanitizeFileName(name))
            val project = safeFile(name)
            require(project.isDirectory)
            // Files.walk does not follow directory links.
            Files.walk(project.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
            }
            refreshFilesSync()
            true
        }.getOrDefault(false)
        }
    }

    suspend fun renameProject(from: String, to: String): Boolean = withContext(Dispatchers.IO) { writeMutex.withLock {
        runCatching {
            require('/' !in sanitizeFileName(from) && '/' !in sanitizeFileName(to))
            val source = safeFile(from); val target = safeFile(to)
            require(source.isDirectory && !target.exists())
            source.renameTo(target).also { refreshFilesSync() }
        }.getOrDefault(false)
        }
    }

    suspend fun importZip(input: InputStream): Int = withContext(Dispatchers.IO) { writeMutex.withLock {
        var count = 0; var bytes = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (name.isNotBlank() && !name.startsWith('/') && name.split('/').none { it == ".." || it == "." }) {
                    val file = safeFile(name.trimEnd('/'))
                    if (entry.isDirectory) file.mkdirs() else if (!file.exists()) {
                        file.parentFile?.mkdirs()
                        val temp = File.createTempFile(".forge-write-", ".tmp", file.parentFile)
                        try {
                            temp.outputStream().use { out ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val n = zip.read(buffer)
                                    if (n < 0) break
                                    bytes += n
                                    require(bytes <= 50L * 1024 * 1024) { "ZIP too large" }
                                    out.write(buffer, 0, n)
                                }
                            }
                            Files.move(temp.toPath(), file.toPath())
                            count++
                        } finally { temp.delete() }
                    }
                }
                zip.closeEntry()
            }
        }
        refreshFilesSync(); count
        }
    }

    suspend fun exportZip(output: OutputStream) = withContext(Dispatchers.IO) {
        ZipOutputStream(output).use { zip ->
            workspaceDir.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }
                .filter { !Files.isSymbolicLink(it.toPath()) && it.isFile && !it.name.startsWith(".forge-write-") }
                .forEach { file ->
                zip.putNextEntry(ZipEntry(file.relativeTo(workspaceDir).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    suspend fun renameFile(from: String, to: String): Boolean = withContext(Dispatchers.IO) { writeMutex.withLock {
        runCatching {
            val source = safeFile(from); val target = safeFile(to)
            require(source.exists() && !target.exists())
            target.parentFile?.mkdirs()
            source.renameTo(target).also { renamed ->
                if (renamed) {
                    val oldHistory = versionDir(from)
                    val newHistory = versionDir(to)
                    oldHistory.listFiles()?.forEach { it.renameTo(File(newHistory, it.name)) }
                    oldHistory.delete()
                }
                refreshFilesSync()
            }
        }.getOrDefault(false)
        }
    }

    private fun loadTasks(): List<ForgeTask> {
        if (!tasksFile.exists()) return emptyList()
        return runCatching {
            val raw = tasksFile.readText()
            if (raw.isBlank()) emptyList() else json.decodeFromString<List<ForgeTask>>(raw)
        }.getOrDefault(emptyList())
    }

    suspend fun addTask(title: String, details: String = ""): ForgeTask {
        val task = ForgeTask(title = title.trim(), details = details.trim())
        val updated = listOf(task) + _tasks.value
        _tasks.value = updated
        persistTasks(updated)
        return task
    }

    suspend fun toggleTask(taskId: String): ForgeTask? {
        var matched: ForgeTask? = null
        val updated = _tasks.value.map { task ->
            if (task.id == taskId) {
                task.copy(isCompleted = !task.isCompleted).also { matched = it }
            } else task
        }
        if (matched != null) {
            _tasks.value = updated
            persistTasks(updated)
        }
        return matched
    }

    suspend fun deleteTask(taskId: String) {
        val updated = _tasks.value.filterNot { it.id == taskId }
        _tasks.value = updated
        persistTasks(updated)
    }

    suspend fun clearCompletedTasks() {
        val updated = _tasks.value.filterNot { it.isCompleted }
        _tasks.value = updated
        persistTasks(updated)
    }

    private suspend fun persistTasks(list: List<ForgeTask>) = withContext(Dispatchers.IO) {
        runCatching {
            tasksFile.writeText(json.encodeToString(list))
        }
    }
}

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

class WorkspaceRepository(context: Context) {

    private val workspaceDir = File(context.filesDir, "forge_workspace").apply { mkdirs() }
    private val tasksFile = File(context.filesDir, "forge_tasks.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _files = MutableStateFlow<List<WorkspaceFileItem>>(emptyList())
    val files: StateFlow<List<WorkspaceFileItem>> = _files.asStateFlow()

    private val _tasks = MutableStateFlow<List<ForgeTask>>(loadTasks())
    val tasks: StateFlow<List<ForgeTask>> = _tasks.asStateFlow()

    init {
        refreshFilesSync()
    }

    private fun sanitizeFileName(rawName: String): String {
        val cleaned = rawName.trim().replace("\\", "/").substringAfterLast("/")
        require(cleaned.isNotBlank() && cleaned != "." && cleaned != "..") {
            "Invalid file name: '$rawName'"
        }
        return cleaned
    }

    private fun refreshFilesSync() {
        val items = workspaceDir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                val preview = runCatching {
                    file.readText().take(220)
                }.getOrDefault("")
                WorkspaceFileItem(
                    name = file.name,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    preview = preview
                )
            }.orEmpty()
        _files.value = items
    }

    suspend fun refreshFiles() = withContext(Dispatchers.IO) {
        refreshFilesSync()
    }

    suspend fun writeFile(name: String, content: String): Result<WorkspaceFileItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = sanitizeFileName(name)
                val target = File(workspaceDir, safeName)
                target.writeText(content)
                refreshFilesSync()
                _files.value.first { it.name == safeName }
            }
        }

    suspend fun readFile(name: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = sanitizeFileName(name)
            val target = File(workspaceDir, safeName)
            require(target.exists() && target.isFile) { "File '$safeName' not found in workspace." }
            target.readText()
        }
    }

    suspend fun deleteFile(name: String): Boolean = withContext(Dispatchers.IO) {
        val safeName = runCatching { sanitizeFileName(name) }.getOrNull() ?: return@withContext false
        val target = File(workspaceDir, safeName)
        val deleted = target.exists() && target.delete()
        refreshFilesSync()
        deleted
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

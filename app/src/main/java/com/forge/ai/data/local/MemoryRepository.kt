package com.forge.ai.data.local

import android.content.Context
import com.forge.ai.domain.model.MemoryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class MemoryRepository(context: Context) {

    private val root = File(context.filesDir, "project_memories").apply { mkdirs() }
    @Volatile private var projectId = "default"
    private val ioMutex = kotlinx.coroutines.sync.Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    internal var enrollment: () -> String? = { null }
    private var visibleOwner: String? = null
    private val stored = MutableStateFlow(loadFromDisk())
    private fun visible() = stored.value.filter {
        !it.hiddenFromMemory && (it.cloudOwner == null || it.cloudOwner == visibleOwner)
    }

    internal suspend fun showAccount(owner: String?) = ioMutex.withLock {
        visibleOwner = owner
        _memories.value = visible()
    }

    internal suspend fun cloudItems(owner: String): List<MemoryItem> = ioMutex.withLock {
        withContext(Dispatchers.IO) {
            root.listFiles().orEmpty().filter { it.extension == "json" }.flatMap { file ->
                json.decodeFromString<List<MemoryItem>>(file.readText()).filter { it.cloudOwner == owner }
            }
        }
    }

    internal suspend fun mergeCloud(
        owner: String, items: List<MemoryItem>, resolvedVersions: Map<String, Long>
    ): Boolean = ioMutex.withLock {
        if (visibleOwner != owner) return@withLock false
        for ((project, incoming) in items.groupBy { it.projectId }) {
            val current = if (project == projectId) stored.value else withContext(Dispatchers.IO) {
                val file = File(root, "${safeProjectId(project)}.json")
                if (file.exists()) json.decodeFromString<List<MemoryItem>>(file.readText()) else loadFromDisk(project)
            }
            val result = current.associateBy { it.id }.toMutableMap()
            for (remote in incoming) {
                val local = result[remote.id]
                if (local == null || (local.cloudOwner == owner && !local.hiddenFromMemory &&
                        (remote.updatedAtMs > local.updatedAtMs || resolvedVersions[local.id] == local.updatedAtMs))
                ) result[remote.id] = remote
            }
            val next = result.values.sortedByDescending { it.updatedAtMs }
            if (next != current && !persist(next, project)) return@withLock false
        }
        true
    }

    private val _memories = MutableStateFlow(visible())
    val memories: StateFlow<List<MemoryItem>> = _memories.asStateFlow()

    private fun safeProjectId(id:String):String {
        if (id.matches(Regex("[A-Za-z0-9_-]{1,72}"))) return id
        return "project."+java.util.UUID.nameUUIDFromBytes(id.toByteArray())
    }

    suspend fun selectProject(id: String) = ioMutex.lock().let {
        try {
            projectId = id.ifBlank { "default" }
            stored.value = loadFromDisk()
            _memories.value = visible()
        } finally { ioMutex.unlock() }
    }

    private fun loadFromDisk(project: String = projectId): List<MemoryItem> {
        val file = File(root, "${safeProjectId(project)}.json")
        if (!file.exists()) {
            val legacy = File(root.parentFile, "forge_memories.json")
            if (project != "default" || !legacy.exists()) return emptyList()
            return runCatching { json.decodeFromString<List<MemoryItem>>(legacy.readText()) }.getOrDefault(emptyList())
        }
        return runCatching {
            val raw = file.readText()
            if (raw.isBlank()) emptyList()
            else json.decodeFromString<List<MemoryItem>>(raw)
                .sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    suspend fun addMemory(content: String) = ioMutex.withLock {
        val clean = content.trim()
        if (!com.forge.ai.domain.model.MemoryPromptFormatter.safe(clean)) return@withLock
        val existing = _memories.value.firstOrNull { it.content.equals(clean, ignoreCase = true) }
        if (existing != null) return@withLock
        val updated = (listOf(MemoryItem(content = clean, projectId = projectId, cloudOwner = enrollment())) + stored.value)
            .sortedByDescending { it.updatedAtMs }
        persist(updated)
    }

    suspend fun updateMemory(id: String, newContent: String) = ioMutex.withLock {
        val clean = newContent.trim()
        if (!com.forge.ai.domain.model.MemoryPromptFormatter.safe(clean)) return@withLock
        val target = _memories.value.firstOrNull { it.id == id } ?: return@withLock
        val owner = enrollment()
        val updated = stored.value.map {
            if (it == target) {
                if (it.cloudOwner == null || it.cloudOwner == owner) {
                    it.copy(content = clean, updatedAtMs = maxOf(System.currentTimeMillis(), it.updatedAtMs + 1))
                } else it.copy(content = "", hiddenFromMemory = true)
            } else it
        }.sortedByDescending { it.updatedAtMs }
        val replacement = if (target.cloudOwner != null && target.cloudOwner != owner)
            updated + MemoryItem(content = clean, projectId = projectId) else updated
        persist(replacement)
    }

    suspend fun deleteMemory(id: String) = ioMutex.withLock {
        removeVisible(_memories.value.filter { it.id == id })
    }

    suspend fun clearAll() = ioMutex.withLock {
        removeVisible(_memories.value)
    }

    private suspend fun removeVisible(targets: List<MemoryItem>) {
        persist(stored.value - targets.toSet() + targets.filter { it.cloudOwner != null }
            .map { it.copy(content = "", hiddenFromMemory = true) })
    }

    private suspend fun persist(list: List<MemoryItem>, project: String = projectId) = withContext(Dispatchers.IO + NonCancellable) {
        val file = File(root, "${safeProjectId(project)}.json")
        val safe = list.filter { it.projectId == project &&
            (it.hiddenFromMemory || com.forge.ai.domain.model.MemoryPromptFormatter.safe(it.content)) }
        val tmp = File(root, "${file.name}.tmp")
        try {
            tmp.writeText(json.encodeToString(safe))
            java.nio.file.Files.move(tmp.toPath(),file.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            if (project == projectId) {
                stored.value = safe
                _memories.value = visible()
            }
            true
        } catch (_:java.io.IOException) {
            false
        } finally { tmp.delete() }
    }
}

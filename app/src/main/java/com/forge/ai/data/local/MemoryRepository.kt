package com.forge.ai.data.local

import android.content.Context
import com.forge.ai.domain.model.MemoryItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class MemoryRepository(context: Context) {

    private val file = File(context.filesDir, "forge_memories.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val _memories = MutableStateFlow<List<MemoryItem>>(loadFromDisk())
    val memories: StateFlow<List<MemoryItem>> = _memories.asStateFlow()

    private fun loadFromDisk(): List<MemoryItem> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val raw = file.readText()
            if (raw.isBlank()) emptyList()
            else json.decodeFromString<List<MemoryItem>>(raw)
                .sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    suspend fun addMemory(content: String) {
        val clean = content.trim()
        if (clean.isEmpty()) return
        val existing = _memories.value.firstOrNull { it.content.equals(clean, ignoreCase = true) }
        if (existing != null) return
        val updated = (listOf(MemoryItem(content = clean)) + _memories.value)
            .sortedByDescending { it.updatedAtMs }
        _memories.value = updated
        persist(updated)
    }

    suspend fun updateMemory(id: String, newContent: String) {
        val clean = newContent.trim()
        if (clean.isEmpty()) return
        val updated = _memories.value.map {
            if (it.id == id) it.copy(content = clean, updatedAtMs = System.currentTimeMillis()) else it
        }.sortedByDescending { it.updatedAtMs }
        _memories.value = updated
        persist(updated)
    }

    suspend fun deleteMemory(id: String) {
        val updated = _memories.value.filterNot { it.id == id }
        _memories.value = updated
        persist(updated)
    }

    suspend fun clearAll() {
        _memories.value = emptyList()
        persist(emptyList())
    }

    private suspend fun persist(list: List<MemoryItem>) = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(list))
            tmp.renameTo(file)
        }
    }
}

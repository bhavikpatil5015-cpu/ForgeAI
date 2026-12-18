package com.forge.ai.data.local

import android.content.Context
import com.forge.ai.domain.model.ChatSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class ChatHistoryRepository(context: Context) {

    private val file = File(context.filesDir, "forge_chats.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val _sessions = MutableStateFlow<List<ChatSession>>(loadFromDisk())
    val sessions: StateFlow<List<ChatSession>> = _sessions.asStateFlow()

    private fun loadFromDisk(): List<ChatSession> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val raw = file.readText()
            if (raw.isBlank()) emptyList()
            else json.decodeFromString<List<ChatSession>>(raw)
                .sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    suspend fun upsertSession(session: ChatSession) {
        val updated = (_sessions.value.filterNot { it.id == session.id } + session)
            .sortedByDescending { it.updatedAtMs }
        _sessions.value = updated
        persist(updated)
    }

    suspend fun deleteSession(sessionId: String) {
        val updated = _sessions.value.filterNot { it.id == sessionId }
        _sessions.value = updated
        persist(updated)
    }

    private suspend fun persist(list: List<ChatSession>) = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(list))
            tmp.renameTo(file)
        }
    }
}

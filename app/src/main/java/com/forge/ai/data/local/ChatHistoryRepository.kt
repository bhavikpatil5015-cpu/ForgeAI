package com.forge.ai.data.local

import android.content.Context
import com.forge.ai.domain.model.ChatSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
class ChatHistoryRepository(private val root: File) {
    constructor(context: Context) : this(context.filesDir)

    private val file = File(root, "forge_chats.json")
    private val backupFile = File(root, "forge_chats.json.bak")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
    }

    private val _sessions = MutableStateFlow<List<ChatSession>>(loadFromDisk())
    private val _storageError = MutableStateFlow<String?>(null)
    val storageError: StateFlow<String?> = _storageError.asStateFlow()
    private val writeMutex = Mutex()
    internal val storedSessions = _sessions.asStateFlow()
    private val visible = MutableStateFlow<List<ChatSession>>(deviceSessions(null))
    val sessions = visible.asStateFlow()
    private var owner: String? = null

    private fun deviceSessions(owner: String?) = _sessions.value.filter {
        !it.hiddenFromHistory && (it.cloudOwner == null || it.cloudOwner == owner)
    }

    internal suspend fun showAccount(id: String?) = writeMutex.withLock {
        owner = id
        visible.value = deviceSessions(id)
    }

    private suspend fun commit(list: List<ChatSession>): Boolean = withContext(Dispatchers.IO + NonCancellable) {
        val sorted = list.sortedByDescending { it.updatedAtMs }
        if (!persist(sorted)) return@withContext false
        _sessions.value = sorted
        visible.value = deviceSessions(owner)
        true
    }

    internal suspend fun mergeCloud(
        id: String,
        incoming: List<ChatSession>,
        previousTitles: Map<String, String>,
        confirmedTitles: Map<String, String> = emptyMap()
    ) =
        writeMutex.withLock {
            if (owner != id) return@withLock false
            val result = _sessions.value.associateBy { it.id }.toMutableMap()
            for (remote in incoming) {
                val local = result[remote.id]
                if (local == null) result[remote.id] = remote
                else if (local.cloudOwner == id && !local.hiddenFromHistory) {
                    result[remote.id] = local.copy(
                        title = if (local.pendingCloudTitle == null && local.title == previousTitles[local.id])
                            remote.title else local.title,
                        messages = (local.messages + remote.messages).distinctBy { it.id }.sortedBy { it.timestampMs },
                        updatedAtMs = maxOf(local.updatedAtMs, remote.updatedAtMs)
                    )
                }
            }
            for ((chatId, title) in confirmedTitles) {
                val local = result[chatId] ?: continue
                if (local.cloudOwner == id && local.pendingCloudTitle == title) {
                    result[chatId] = local.copy(pendingCloudTitle = null)
                }
            }
            val next = result.values.toList()
            next == _sessions.value || commit(next)
        }

    private fun loadFromDisk(): List<ChatSession> {
        for (candidate in listOf(file, backupFile)) {
            if (!candidate.isFile) continue
            val decoded = runCatching {
                candidate.inputStream().buffered().use { json.decodeFromStream<List<ChatSession>>(it) }
                    .filter { it.messages.isNotEmpty() || it.hiddenFromHistory }
                    .map { session ->
                        val interrupted=session.developmentState=="running"
                        session.copy(experiences=com.forge.ai.domain.cortex.ExperienceStore().retain(session.experiences),
                            developmentState=if(interrupted) "paused" else session.developmentState,
                            messages=session.messages.map { msg ->
                                if(!msg.isStreaming && msg.toolLogs.none { it.status==com.forge.ai.domain.model.ToolStatus.RUNNING }) msg
                                else msg.copy(isStreaming=false, cloudEligible = msg.cloudEligible && !msg.isStreaming, content=msg.content.ifBlank { "Interrupted. Review recorded activity before continuing." },
                                    toolLogs=msg.toolLogs.map { log ->
                                        if(log.status==com.forge.ai.domain.model.ToolStatus.RUNNING)
                                            log.copy(status=com.forge.ai.domain.model.ToolStatus.CANCELLED,output="Interrupted. Outcome unknown. Check before retrying.")
                                        else log
                                    })
                            })
                    }
                    .distinctBy { it.id }
                    .sortedByDescending { it.updatedAtMs }
            }.getOrNull()
            if (decoded != null) return decoded
        }
        return emptyList()
    }

    suspend fun upsertSession(session: ChatSession): Boolean = writeMutex.withLock {
        if (session.messages.isEmpty()) return@withLock false
        val previous = _sessions.value.firstOrNull { it.id == session.id }
        if (previous != null && previous.cloudOwner != session.cloudOwner) return@withLock false
        if (previous?.hiddenFromHistory == true) return@withLock false
        val merged = if (session.cloudOwner == null || previous == null) session else {
            val remoteAdditions = previous.messages.filter { it.restoredFromCloud }
            session.copy(title = previous.title, pendingCloudTitle = previous.pendingCloudTitle,
                messages = (session.messages + remoteAdditions).distinctBy { it.id }.sortedBy { it.timestampMs })
        }
        commit(_sessions.value.filterNot { it.id == session.id } + merged)

    }

    internal suspend fun renameSession(id: String, title: String, uploadOwner: String?): ChatSession? =
        writeMutex.withLock {
            val target = visible.value.firstOrNull { it.id == id } ?: return@withLock null
            val pending = if (target.cloudOwner != null && target.cloudOwner == uploadOwner) title
                else target.pendingCloudTitle
            val updated = target.copy(title = title, pendingCloudTitle = pending)
            updated.takeIf { commit(_sessions.value.map { current -> if (current.id == id) updated else current }) }
        }

    internal suspend fun restoreDeletedSession(session: ChatSession) = writeMutex.withLock {
        if (session.cloudOwner != null && session.cloudOwner != owner) return@withLock
        commit(_sessions.value.filterNot { it.id == session.id } + session.copy(hiddenFromHistory = false))
        Unit
    }

    suspend fun deleteSession(sessionId: String) = writeMutex.withLock {
        val target = visible.value.firstOrNull { it.id == sessionId } ?: return@withLock
        val updated = _sessions.value.filterNot { it.id == sessionId }
        commit(if (target.cloudOwner == null) updated else
            updated + ChatSession(id = target.id, cloudOwner = target.cloudOwner, hiddenFromHistory = true,
                updatedAtMs = target.updatedAtMs))
    }

    private suspend fun persist(list: List<ChatSession>) = withContext(Dispatchers.IO) {
        var tmp: File? = null
        try {
            tmp = File.createTempFile("forge-chats-", ".tmp", file.parentFile)
            val stored=if(file.isFile) runCatching { file.inputStream().buffered().use { json.decodeFromStream<List<ChatSession>>(it) } }.getOrNull() else null
            if (stored!=null) {
                val backupTemp = File.createTempFile("forge-chats-backup-", ".tmp", file.parentFile)
                try {
                    // Never restore cleared experiences or deleted sessions through backup recovery.
                    val ids = list.filterNot { it.hiddenFromHistory }.map { it.id }.toSet()
                    val previous = stored.filter { it.id in ids }.map { it.copy(experiences = emptyList()) } +
                        list.filter { it.hiddenFromHistory }
                    backupTemp.outputStream().buffered().use { json.encodeToStream(previous, it) }
                    Files.move(backupTemp.toPath(), backupFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } finally { backupTemp.delete() }
            }
            tmp.outputStream().use { stream ->
                val buffered = stream.buffered()
                json.encodeToStream(list, buffered)
                buffered.flush()
                stream.fd.sync()
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            _storageError.value = null
            true
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            _storageError.value = "Chat history could not be saved. Your current conversation is still open."
            false
        } finally { tmp?.delete() }
    }
}

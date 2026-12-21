package com.forge.ai.data.remote

import android.content.Context
import com.forge.ai.data.local.ChatHistoryRepository
import com.forge.ai.data.local.MemoryRepository
import com.forge.ai.data.local.SettingsRepository
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ChatSession
import com.forge.ai.domain.model.MemoryItem
import com.forge.ai.domain.model.MemoryPromptFormatter
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.ui.theme.ForgeAppearance
import io.github.jan.supabase.exceptions.RestException
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable

@Serializable
internal data class CloudProfile(val user_id: String, val display_name: String? = null)

@Serializable
internal data class CloudChat(val id: String, val user_id: String, val title: String, val updated_at: String)

@Serializable
internal data class CloudMessage(
    val id: String, val user_id: String, val chat_id: String, val role: String,
    val content: String, val created_at: String
)

@Serializable
internal data class CloudMemory(
    val id: String, val user_id: String, val content: String, val category: String, val updated_at: String
)

@Serializable
internal data class CloudPreferences(
    val user_id: String, val theme: String, val cortex_mode: String,
    val memory_enabled: Boolean, val cloud_sync_enabled: Boolean, val updated_at: String
)

@Serializable
private data class RowId(val id: String)

@Serializable
private data class MemoryVersion(val id: String, val updated_at: String)

@Serializable
private data class LegacyCloudProfile(val profile: CloudProfile? = null)

@Serializable
private data class SyncPreferences(val theme: String, val cortex: String)

@Serializable
private data class CloudSyncJournal(
    val enabled: Boolean = false,
    val memoryEnabled: Boolean = false,
    val displayName: String? = null,
    val pendingName: String? = null,
    val previousName: String? = null,
    val chats: Map<String, CloudChat> = emptyMap(),
    val uploadedMessages: Set<String> = emptySet(),
    val lastLocalPreferences: SyncPreferences? = null,
    val remoteMemoryVersions: Map<String, String> = emptyMap()
)

internal enum class SyncStatus(val label: String) {
    SYNCED("Synced"), SYNCING("Syncing"), OFFLINE("Offline"), FAILED("Sync failed")
}

internal data class CloudSyncState(
    val owner: String? = null,
    val enabled: Boolean = false,
    val memoryEnabled: Boolean = false,
    val displayName: String? = null,
    val status: SyncStatus? = null,
    val error: String? = null
)

internal fun ChatSession.pendingCloudMessages(owner: String, acknowledged: Set<String>): List<ChatMessage> {
    if (cloudOwner != owner || hiddenFromHistory) return emptyList()
    return messages.filter {
        it.cloudEligible && !it.isStreaming && !it.isError && !it.taskOnly &&
            it.role != MessageRole.SYSTEM && it.content.isNotBlank() && it.id !in acknowledged
    }
}

internal class ForgeCloudSync(
    private val account: ForgeCloudAccount,
    private val history: ChatHistoryRepository,
    private val memories: MemoryRepository,
    private val settings: SettingsRepository,
    context: Context
) {
    private val client get() = account.client
    private val storage = account.storage
    private val appearance = context.getSharedPreferences("forge_appearance", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private var retryAfter = 0L
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private val current = MutableStateFlow(CloudSyncState())
    val state = current.asStateFlow()

    fun uploadOwner(): String? = state.value.let {
        it.owner.takeIf { owner -> it.enabled && owner == account.access.value.owner && owner == account.identity.value?.id &&
            account.recovery.value != owner }
    }

    fun start(scope: CoroutineScope, online: Flow<Boolean>) {
        memories.enrollment = { uploadOwner()?.takeIf { state.value.memoryEnabled } }
        scope.launch { history.storedSessions.collect { changes.trySend(Unit) } }
        scope.launch { memories.memories.collect { changes.trySend(Unit) } }
        scope.launch { settings.settingsFlow.collect { changes.trySend(Unit) } }
        scope.launch {
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == "mode") changes.trySend(Unit)
            }
            appearance.registerOnSharedPreferenceChangeListener(listener)
            try {
                combine(account.access, account.identity, account.recovery, online) { access, identity, recovery, connected ->
                    access.owner?.takeIf { it == identity?.id && it != recovery } to (access.connected && connected)
                }.distinctUntilChanged().collectLatest { (owner, connected) ->
                    history.showAccount(owner)
                    memories.showAccount(owner)
                    if (owner == null) {
                        current.value = CloudSyncState()
                        return@collectLatest
                    }
                    var retry = 2_000L
                    while (true) {
                        if (connected) kotlinx.coroutines.delay(retryAfter - android.os.SystemClock.elapsedRealtime())
                        val ok = runCycle(owner, connected)
                        if (!connected) {
                            changes.receive()
                        } else if (ok) {
                            retry = 2_000
                            // With sync off, only check the profile periodically or on a local change.
                            val interval = if (current.value.enabled) 120_000L else 900_000L
                            withTimeoutOrNull(interval) { changes.receive() }
                            kotlinx.coroutines.delay(400)
                        } else {
                            // Keep the journal and repository data intact during transient failures.
                            kotlinx.coroutines.delay(retry)
                            retry = (retry * 2).coerceAtMost(60_000)
                        }
                    }
                }
            } finally {
                appearance.unregisterOnSharedPreferenceChangeListener(listener)
            }
        }
    }

    suspend fun setEnabled(owner: String, enabled: Boolean) = change(owner) {
        it.copy(enabled = enabled, memoryEnabled = enabled && it.memoryEnabled,
            lastLocalPreferences = if (enabled && !it.enabled) {
                it.lastLocalPreferences ?: SyncPreferences(deviceTheme(), settings.getCurrentSettings().cortexMode.lowercase())
            } else it.lastLocalPreferences)
    }

    suspend fun setMemoryEnabled(owner: String, enabled: Boolean) = change(owner) {
        it.copy(memoryEnabled = enabled && it.enabled)
    }

    suspend fun setDisplayName(owner: String, name: String) = change(owner) {
        it.copy(displayName = name, pendingName = name,
            previousName = if (it.pendingName == null) it.displayName else it.previousName)
    }

    private suspend fun change(owner: String, update: suspend (CloudSyncJournal) -> CloudSyncJournal) =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (account.identity.value?.id != owner || account.recovery.value == owner) return@withLock
                try {
                    val journal = update(read(owner))
                    save(owner, journal)
                    publish(owner, journal, if (!journal.enabled) null
                        else current.value.status.takeIf { it == SyncStatus.OFFLINE } ?: SyncStatus.SYNCING)
                } catch (failure: CancellationException) {
                    throw failure
                } catch (_: Exception) {
                    current.value = current.value.copy(error = "Could not save account settings.")
                }
                changes.trySend(Unit)
            }
        }

    private suspend fun runCycle(owner: String, online: Boolean): Boolean = mutex.withLock {
        var journal: CloudSyncJournal? = null
        try {
            val stored = read(owner)
            journal = stored
            publish(owner, stored, when {
                !stored.enabled -> null
                !online -> SyncStatus.OFFLINE
                else -> SyncStatus.SYNCING
            })
            if (!online) return@withLock true
            var profileConflict = false
            account.withAccount(owner) {
                val profileTable = client.from("profiles")
                val pending = stored.pendingName
                val profile = profileTable.select { filter { eq("user_id", owner) } }
                    .decodeList<CloudProfile>().singleOrNull()
                val remoteName = profile?.display_name?.takeIf { it.isNotBlank() }
                val conflict = pending != null && remoteName != pending && remoteName != stored.previousName
                val name = if (pending == null || conflict || remoteName == pending) remoteName else {
                    val update = CloudProfile(owner, pending)
                    val result = if (profile == null) {
                        profileTable.upsert(update) { ignoreDuplicates = true; select() }
                    } else profileTable.update(mapOf("display_name" to pending)) {
                        select()
                        filter {
                            eq("user_id", owner)
                            if (profile.display_name == null) exact("display_name", null)
                            else eq("display_name", profile.display_name)
                        }
                    }
                    check(result.decodeList<CloudProfile>().singleOrNull()?.display_name == pending)
                    pending
                }
                var next = stored.copy(displayName = name, pendingName = null, previousName = null)
                if (conflict) profileConflict = true
                if (next != stored) save(owner, next)
                journal = next
                if (next.enabled) {
                    next = syncChats(owner, next)
                    if (next.memoryEnabled) next = syncMemories(owner, next)
                    next = syncPreferences(owner, next)
                    save(owner, next)
                    journal = next
                }
            }
            val done = checkNotNull(journal)
            publish(owner, done, SyncStatus.SYNCED.takeIf { done.enabled },
                if (profileConflict) "Your profile changed elsewhere. Review the name before editing again." else null)
            true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            val status = (failure as? RestException)?.statusCode
            if (status == 401) account.retryConnection()
            if (status == 429) retryAfter = android.os.SystemClock.elapsedRealtime() + 60_000
            val message = when (status) {
                429 -> "Cloud rate limit reached. Retrying in one minute."
                401 -> "Checking your cloud session."
                403 -> "Cloud access denied. Check account permissions."
                else -> "Cloud changes could not be synchronized. Retrying automatically."
            }
            journal?.let { publish(owner, it, SyncStatus.FAILED.takeIf { _ -> it.enabled },
                message) }
                ?: run { current.value = CloudSyncState(owner = owner, error = "Could not read cloud sync settings.") }
            false
        }
    }

    private fun publish(owner: String, journal: CloudSyncJournal, status: SyncStatus?, error: String? = null) {
        if (account.identity.value?.id != owner || account.recovery.value == owner) return
        current.value = CloudSyncState(owner, journal.enabled, journal.memoryEnabled, journal.displayName, status, error)
    }

    private fun read(owner: String): CloudSyncJournal =
        storage.read(journalFile(owner))?.let { storage.json.decodeFromString<CloudSyncJournal>(it) }
            ?: CloudSyncJournal(displayName = runCatching {
                storage.read("account-${UUID.fromString(owner)}")
                    ?.let { storage.json.decodeFromString<LegacyCloudProfile>(it).profile?.display_name }
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull())

    private fun save(owner: String, journal: CloudSyncJournal) =
        storage.write(journalFile(owner), storage.json.encodeToString(journal))

    private fun journalFile(owner: String) = "sync-${UUID.fromString(owner)}"

    private suspend fun syncChats(owner: String, journal: CloudSyncJournal): CloudSyncJournal {
        val local = history.storedSessions.value.filter { it.cloudOwner == owner }
        val remote = readRows<CloudChat>("chats", owner).associateBy { it.id }.toMutableMap()
        val fetched = mutableListOf<ChatSession>()
        val known = journal.uploadedMessages.toMutableSet()
        val confirmedTitles = mutableMapOf<String, String>()
        for (session in local.filterNot { it.hiddenFromHistory }) {
            val server = remote[session.id]
            val pending = session.pendingCloudMessages(owner, known)
            if (server == null && pending.isEmpty()) continue
            val pendingTitle = session.pendingCloudTitle
            if (server == null) {
                val title = pendingTitle ?: journal.chats[session.id]?.title ?: "Forge chat"
                val created = CloudChat(session.id, owner, title, Instant.now().toString())
                client.from("chats").upsert(created) { ignoreDuplicates = true }
                remote[session.id] = created
            }
            pending.map {
                CloudMessage(it.id, owner, session.id, if (it.role == MessageRole.USER) "user" else "assistant",
                    it.content, Instant.ofEpochMilli(it.timestampMs).toString())
            }.chunked(100).forEach { client.from("messages").upsert(it) { ignoreDuplicates = true } }
            if (pending.isNotEmpty()) {
                remote[session.id] = client.from("chats").update(mapOf("updated_at" to Instant.now().toString())) {
                    select()
                    filter { eq("user_id", owner); eq("id", session.id) }
                }.decodeList<CloudChat>().single()
            }
            if (pendingTitle != null) {
                val knownTitle = remote.getValue(session.id).title
                val previous = journal.chats[session.id]?.title
                if (knownTitle == pendingTitle || (previous != null && previous != knownTitle)) {
                    // Keep the local rename on this device without overwriting another device's edit.
                    confirmedTitles[session.id] = pendingTitle
                } else {
                    val result = client.from("chats").update(mapOf("title" to pendingTitle,
                        "updated_at" to Instant.now().toString())) {
                        select()
                        filter { eq("user_id", owner); eq("id", session.id); eq("title", knownTitle) }
                    }.decodeList<CloudChat>()
                    if (result.singleOrNull()?.title == pendingTitle) {
                        confirmedTitles[session.id] = pendingTitle
                        remote[session.id] = result.single()
                    } else error("Chat title changed concurrently")
                }
            }
        }

        val byId = local.associateBy { it.id }
        for ((id, chat) in remote) {
            val device = byId[id]
            if (device?.hiddenFromHistory == true) continue
            val pending = device?.pendingCloudMessages(owner, known).orEmpty()
            if (device != null && journal.chats[id] == chat && pending.isEmpty()) continue
            val ids = readRows<RowId>("messages", owner, id, Columns.list("id")).map { it.id }
            // A successful duplicate-ignoring upsert alone does not prove visibility under RLS.
            val visible = ids.toHashSet()
            check(pending.all { it.id in visible })
            val existing = device?.messages.orEmpty().map { it.id }.toSet()
            val rows = (ids - existing).chunked(50).flatMap { missing ->
                client.from("messages").select {
                    filter {
                        eq("user_id", owner)
                        eq("chat_id", id)
                        isIn("id", missing)
                    }
                }.decodeList<CloudMessage>()
            }
            check(rows.map { it.id }.toSet().containsAll(visible - existing))
            val messages = rows.mapNotNull {
                val role = when (it.role) {
                    "user" -> MessageRole.USER
                    "assistant" -> MessageRole.ASSISTANT
                    else -> return@mapNotNull null
                }
                ChatMessage(id = it.id, role = role, content = it.content, cloudEligible = true,
                    timestampMs = Instant.parse(it.created_at).toEpochMilli(), restoredFromCloud = true)
            }
            known.addAll(ids)
            if (device != null || messages.isNotEmpty()) {
                fetched += ChatSession(id = id, title = chat.title, messages = messages, cloudOwner = owner,
                    updatedAtMs = Instant.parse(chat.updated_at).toEpochMilli())
            }
        }
        val titles = journal.chats.mapValues { it.value.title }
        check(history.mergeCloud(owner, fetched, titles, confirmedTitles))
        return journal.copy(chats = remote, uploadedMessages = known)
    }

    private suspend fun syncMemories(owner: String, journal: CloudSyncJournal): CloudSyncJournal {
        val local = memories.cloudItems(owner).associateBy { it.id }
        val remote = readRows<MemoryVersion>("memory", owner, columns = Columns.list("id", "updated_at"))
            .associate { it.id to it.updated_at }
        val confirmed = remote.toMutableMap()
        val resolvedVersions = mutableMapOf<String, Long>()
        val restore = remote.filter { (id, version) ->
            local[id]?.hiddenFromMemory != true &&
                (local[id] == null || journal.remoteMemoryVersions[id] != version)
        }.keys.toMutableSet()
        for ((id, item) in local) {
            if (item.hiddenFromMemory || !MemoryPromptFormatter.safe(item.content)) continue
            val serverVersion = remote[id]
            val previousVersion = journal.remoteMemoryVersions[id]?.let { Instant.parse(it).toEpochMilli() }
            val serverUpdated = serverVersion?.let { Instant.parse(it).toEpochMilli() }
            val version = Instant.ofEpochMilli(item.updatedAtMs).toString()
            val next = CloudMemory(id, owner, item.content, item.projectId, version)
            if (serverUpdated == item.updatedAtMs) {
                restore.remove(id)
                continue
            }
            if (previousVersion != null && serverUpdated != null && serverUpdated != previousVersion &&
                item.updatedAtMs != previousVersion) {
                // Keep both edits when both devices changed a previously synchronized memory.
                val copyId = UUID.nameUUIDFromBytes("$id:$version:${item.content}".encodeToByteArray()).toString()
                client.from("memory").upsert(next.copy(id = copyId)) { ignoreDuplicates = true }
                resolvedVersions[id] = item.updatedAtMs
                restore.add(id)
                restore.add(copyId)
                continue
            }
            if (serverUpdated != null && serverUpdated >= item.updatedAtMs) continue
            if (serverVersion == null) {
                client.from("memory").upsert(next) { ignoreDuplicates = true }
                confirmed[id] = version
            } else {
                val saved = client.from("memory").update(next) {
                    select()
                    filter { eq("user_id", owner); eq("id", id); eq("updated_at", serverVersion) }
                }.decodeList<CloudMemory>().singleOrNull() ?: error("Memory changed concurrently")
                confirmed[id] = saved.updated_at
            }
            restore.remove(id)
        }
        val restored = restore.chunked(50).flatMap { ids ->
            client.from("memory").select {
                filter { eq("user_id", owner); isIn("id", ids) }
            }.decodeList<CloudMemory>()
        }.filter { MemoryPromptFormatter.safe(it.content) }.map {
            MemoryItem(it.id, it.content, it.category, Instant.parse(it.updated_at).toEpochMilli(), owner)
        }
        check(memories.mergeCloud(owner, restored, resolvedVersions))
        return journal.copy(remoteMemoryVersions = confirmed)
    }

    private fun deviceTheme(mode: String? = appearance.getString("mode", "System")) = when (mode) {
        "Obsidian" -> "dark"
        "Light" -> "light"
        else -> "system"
    }

    private suspend fun syncPreferences(owner: String, journal: CloudSyncJournal): CloudSyncJournal {
        val current = settings.getCurrentSettings()
        val initialMode = appearance.getString("mode", "System")
        val local = SyncPreferences(deviceTheme(initialMode), current.cortexMode.lowercase())
        val table = client.from("preferences")
        val remote = table.select { filter { eq("user_id", owner) } }.decodeList<CloudPreferences>().singleOrNull()
        val baseline = journal.lastLocalPreferences
        val chosen = SyncPreferences(
            if (remote == null || (baseline != null && local.theme != baseline.theme)) local.theme else remote.theme,
            if (remote == null || (baseline != null && local.cortex != baseline.cortex)) local.cortex else remote.cortex_mode
        )
        if (remote == null || remote.theme != chosen.theme || remote.cortex_mode != chosen.cortex ||
            !remote.cloud_sync_enabled) {
            val update = CloudPreferences(owner, chosen.theme, chosen.cortex, remote?.memory_enabled ?: false,
                true, Instant.now().toString())
            val applied = if (remote == null) {
                table.upsert(update) { ignoreDuplicates = true; select() }
            } else table.update(update) {
                select()
                filter { eq("user_id", owner); eq("updated_at", remote.updated_at) }
            }
            check(applied.decodeList<CloudPreferences>().size == 1) { "Preferences changed concurrently" }
        }
        if (chosen.cortex in setOf("auto", "on", "off") && chosen.cortex != local.cortex) {
            settings.updateSettings {
                if (it.cortexMode != current.cortexMode) it
                else it.copy(cortexMode = chosen.cortex.uppercase(), cortexEnabled = chosen.cortex != "off")
            }
        }
        if (chosen.theme != local.theme) withContext(Dispatchers.Main.immediate) {
            if (appearance.getString("mode", "System") != initialMode) return@withContext
            val mode = when (chosen.theme) {
                "dark" -> "Obsidian"
                "light" -> "Light"
                else -> "System"
            }
            ForgeAppearance.mode = mode
            appearance.edit().putString("mode", mode).apply()
        }
        return journal.copy(lastLocalPreferences = chosen)
    }

    private suspend inline fun <reified T : Any> readRows(
        table: String, owner: String, chat: String? = null, columns: Columns = Columns.ALL
    ): List<T> = buildList {
        var offset = 0L
        do {
            val page = client.from(table).select(columns) {
                filter {
                    eq("user_id", owner)
                    if (chat != null) eq("chat_id", chat)
                }
                order("id", Order.ASCENDING)
                range(offset, offset + 99)
            }.decodeList<T>()
            addAll(page)
            offset += page.size
        } while (page.size == 100)
    }
}

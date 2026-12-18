package com.forge.ai.domain.model

import java.util.concurrent.TimeUnit

data class GroupedChatHistory(
    val pinned: List<ChatSession> = emptyList(),
    val today: List<ChatSession> = emptyList(),
    val yesterday: List<ChatSession> = emptyList(),
    val previous7Days: List<ChatSession> = emptyList(),
    val older: List<ChatSession> = emptyList()
) {
    val isEmpty: Boolean
        get() = pinned.isEmpty() && today.isEmpty() && yesterday.isEmpty() &&
            previous7Days.isEmpty() && older.isEmpty()
}

object ChatHistoryHelper {

    fun generateShortTitle(firstPrompt: String, maxLength: Int = 40): String {
        val clean = firstPrompt.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return "New Forge Chat"
        return if (clean.length <= maxLength) clean else clean.take(maxLength - 1).trimEnd() + "…"
    }

    fun filterAndGroupSessions(
        sessions: List<ChatSession>,
        query: String,
        nowMs: Long = System.currentTimeMillis()
    ): GroupedChatHistory {
        val q = query.trim()
        val filtered = if (q.isEmpty()) {
            sessions
        } else {
            sessions.filter { session ->
                session.title.contains(q, ignoreCase = true) ||
                    session.messages.any { msg -> msg.content.contains(q, ignoreCase = true) }
            }
        }.sortedByDescending { it.updatedAtMs }

        val pinned = filtered.filter { it.isPinned }
        val unpinned = filtered.filterNot { it.isPinned }

        val dayMs = TimeUnit.DAYS.toMillis(1)
        val weekMs = TimeUnit.DAYS.toMillis(7)

        val today = mutableListOf<ChatSession>()
        val yesterday = mutableListOf<ChatSession>()
        val previous7Days = mutableListOf<ChatSession>()
        val older = mutableListOf<ChatSession>()

        for (session in unpinned) {
            val age = (nowMs - session.updatedAtMs).coerceAtLeast(0L)
            when {
                age < dayMs -> today.add(session)
                age < 2 * dayMs -> yesterday.add(session)
                age < weekMs -> previous7Days.add(session)
                else -> older.add(session)
            }
        }

        return GroupedChatHistory(
            pinned = pinned,
            today = today,
            yesterday = yesterday,
            previous7Days = previous7Days,
            older = older
        )
    }
}

package com.forge.ai.domain.model

import java.time.Instant
import java.time.ZoneId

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
        val clean = firstPrompt.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
            .replace(Regex("^\\s*(?:#{1,6}|[-*])\\s+"), "")
            .replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return "New Forge Chat"
        return if (clean.length <= maxLength) clean else clean.take(maxLength - 1).let { prefix ->
            prefix.substringBeforeLast(' ', prefix).takeIf { it.length >= maxLength / 2 } ?: prefix
        }.trimEnd() + "…"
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

        val zone = ZoneId.systemDefault()
        val todayDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()

        val today = mutableListOf<ChatSession>()
        val yesterday = mutableListOf<ChatSession>()
        val previous7Days = mutableListOf<ChatSession>()
        val older = mutableListOf<ChatSession>()

        for (session in unpinned) {
            val date = Instant.ofEpochMilli(session.updatedAtMs).atZone(zone).toLocalDate()
            val age = java.time.temporal.ChronoUnit.DAYS.between(date, todayDate)
            when {
                age <= 0 -> today.add(session)
                age == 1L -> yesterday.add(session)
                age < 7 -> previous7Days.add(session)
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

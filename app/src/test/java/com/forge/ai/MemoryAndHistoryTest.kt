package com.forge.ai

import com.forge.ai.domain.model.ChatHistoryHelper
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ChatSession
import com.forge.ai.domain.model.MemoryItem
import com.forge.ai.domain.model.MemoryPromptFormatter
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.domain.model.recoverInterrupted
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class MemoryAndHistoryTest {
    @Test
    fun `restore keeps partial content and does not claim interrupted tool success`() {
        val saved = ChatSession(developmentState = "running", messages = listOf(
            ChatMessage(role = MessageRole.ASSISTANT, content = "Partial answer", isStreaming = true,
                toolLogs = listOf(ToolExecutionLog(toolName = "write_file", argumentsJson = "{}")))
        ))
        val restored = saved.recoverInterrupted()
        val reply = restored.messages.single()
        assertEquals("paused", restored.developmentState)
        assertFalse(reply.isStreaming)
        assertTrue(reply.content.startsWith("Partial answer"))
        assertEquals(ToolStatus.CANCELLED, reply.toolLogs.single().status)
    }

    @Test
    fun `MemoryPromptFormatter respects enabled flag, empty list, item cap, and char cap`() {
        val sample = listOf(
            MemoryItem(content = "Prefer Hinglish replies"),
            MemoryItem(content = "Name is Alex")
        )
        assertEquals("", MemoryPromptFormatter.formatForSystemPrompt(emptyList(), enabled = true))
        assertEquals("", MemoryPromptFormatter.formatForSystemPrompt(sample, enabled = false))

        val formatted = MemoryPromptFormatter.formatForSystemPrompt(sample, enabled = true)
        assertTrue(formatted.startsWith("[User Memory]"))
        assertTrue(formatted.contains("- Prefer Hinglish replies"))
        assertTrue(formatted.contains("- Name is Alex"))

        val many = (1..25).map { MemoryItem(content = "Fact number $it with some extra words") }
        val capped = MemoryPromptFormatter.formatForSystemPrompt(many, enabled = true, maxItems = 15, maxChars = 1200)
        val lines = capped.lines().drop(1)
        assertTrue(lines.size <= 15)
        assertTrue(capped.length <= 1200)
    }

    @Test
    fun `ChatHistoryHelper generates short titles and groups pinned and date buckets`() {
        assertEquals("New Forge Chat", ChatHistoryHelper.generateShortTitle("   \n  "))
        val longTitle = ChatHistoryHelper.generateShortTitle("Explain   quantum   entanglement in simple terms please")
        assertTrue(longTitle.length <= 40)
        assertTrue(longTitle.endsWith("…"))

        val now = 1_700_000_000_000L
        val day = TimeUnit.DAYS.toMillis(1)
        val sessions = listOf(
            ChatSession(id = "p1", title = "Pinned Old", isPinned = true, updatedAtMs = now - 20 * day),
            ChatSession(id = "t1", title = "Today Chat", updatedAtMs = now - 1000L),
            ChatSession(id = "y1", title = "Yesterday Chat", updatedAtMs = now - day - 1000L),
            ChatSession(
                id = "w1",
                title = "Week Chat",
                messages = listOf(ChatMessage(role = MessageRole.USER, content = "Kotlin coroutines")),
                updatedAtMs = now - 4 * day
            ),
            ChatSession(id = "o1", title = "Older Chat", updatedAtMs = now - 15 * day)
        )

        val all = ChatHistoryHelper.filterAndGroupSessions(sessions, "", nowMs = now)
        assertEquals(listOf("p1"), all.pinned.map { it.id })
        assertEquals(listOf("t1"), all.today.map { it.id })
        assertEquals(listOf("y1"), all.yesterday.map { it.id })
        assertEquals(listOf("w1"), all.previous7Days.map { it.id })
        assertEquals(listOf("o1"), all.older.map { it.id })

        val searchByMessage = ChatHistoryHelper.filterAndGroupSessions(sessions, "coroutines", nowMs = now)
        assertEquals(listOf("w1"), searchByMessage.previous7Days.map { it.id })
        assertFalse(searchByMessage.isEmpty)
        assertTrue(searchByMessage.today.isEmpty())
    }
}

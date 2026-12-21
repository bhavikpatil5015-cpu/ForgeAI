package com.forge.ai

import com.forge.ai.data.local.ChatHistoryRepository
import com.forge.ai.data.remote.pendingCloudMessages
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ChatSession
import com.forge.ai.domain.model.MessageRole
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudHistoryRegressionTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun pendingQueueSurvivesRestartAndRequiresExplicitMessageEligibility() = runBlocking {
        val root = files.newFolder()
        val repo = ChatHistoryRepository(root)
        val private = ChatMessage(role = MessageRole.USER, content = "Device history")
        val first = private.copy(id = "queued", content = "Opted-in question", cloudEligible = true)
        val pendingReply = first.copy(id = "stream", role = MessageRole.ASSISTANT, isStreaming = true)
        val toolRequest = first.copy(id = "task", taskOnly = true)
        val existing = ChatSession(messages = listOf(private))
        val opted = ChatSession(cloudOwner = "account-a", messages = listOf(private, first, pendingReply, toolRequest))
        assertTrue(repo.upsertSession(existing))
        assertTrue(repo.upsertSession(opted))

        val reopened = ChatHistoryRepository(root)
        assertEquals(listOf(existing.id), reopened.sessions.value.map { it.id })
        reopened.showAccount("account-a")
        val restored = reopened.sessions.value.first { it.id == opted.id }
        assertEquals(listOf("queued"), restored.pendingCloudMessages("account-a", emptySet()).map { it.id })
        assertTrue(restored.pendingCloudMessages("account-a", setOf("queued")).isEmpty())
        assertTrue(restored.pendingCloudMessages("account-b", emptySet()).isEmpty())
        assertTrue(existing.pendingCloudMessages("account-a", emptySet()).isEmpty())
    }

    @Test fun accountRestoreMergesConcurrentMessagesAndKeepsLocalTombstone() = runBlocking {
        val root = files.newFolder()
        val repo = ChatHistoryRepository(root)
        val mine = ChatMessage(role = MessageRole.USER, content = "Offline", cloudEligible = true, timestampMs = 1)
        val theirs = ChatMessage(role = MessageRole.ASSISTANT, content = "Another device", cloudEligible = true,
            restoredFromCloud = true, timestampMs = 2)
        val local = ChatSession(title = "Local rename", cloudOwner = "account-a", messages = listOf(mine),
            pendingCloudTitle = "Local rename")
        val remote = local.copy(title = "Remote rename", messages = listOf(mine, theirs), pendingCloudTitle = null)
        assertTrue(repo.upsertSession(local))

        repo.showAccount("account-b")
        assertTrue(repo.sessions.value.isEmpty())
        assertFalse(repo.mergeCloud("account-a", listOf(remote), emptyMap()))
        repo.showAccount("account-a")
        repeat(2) { assertTrue(repo.mergeCloud("account-a", listOf(remote), mapOf(local.id to "Original"))) }
        assertTrue(repo.upsertSession(local))
        assertEquals("Local rename", repo.sessions.value.single().title)
        assertEquals(listOf(mine, theirs), repo.sessions.value.single().messages)

        repo.deleteSession(local.id)
        val reopened = ChatHistoryRepository(root)
        reopened.showAccount("account-a")
        assertTrue(reopened.mergeCloud("account-a", listOf(remote), emptyMap()))
        assertTrue(reopened.sessions.value.isEmpty())
    }
}

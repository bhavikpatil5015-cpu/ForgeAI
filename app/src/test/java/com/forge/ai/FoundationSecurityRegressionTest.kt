package com.forge.ai

import com.forge.ai.browser.PublicUrlPolicy
import com.forge.ai.data.local.ChatHistoryRepository
import com.forge.ai.data.local.WorkspaceRepository
import com.forge.ai.domain.agent.AgentModePolicy
import com.forge.ai.domain.agent.McpApprovalQueue
import com.forge.ai.domain.agent.McpCapabilityPolicy
import com.forge.ai.domain.model.ChatSession
import com.forge.ai.domain.model.ForgeMode
import com.forge.ai.domain.model.McpPendingApproval
import com.forge.ai.domain.team.ForgeTeamToolGuard
import com.forge.ai.domain.tools.WorkspaceTools
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.nio.file.Files

class FoundationSecurityRegressionTest {
    @Test fun unknownMcpToolRequiresApproval() {
        val url = "https://mcp.deepwiki.com/mcp"
        assertTrue(McpCapabilityPolicy.isTrustedReadOnly("deepwiki", url, "read_wiki_contents"))
        assertFalse(McpCapabilityPolicy.isTrustedReadOnly("deepwiki", url, "read_wiki_contents_and_delete"))
        assertFalse(McpCapabilityPolicy.isTrustedReadOnly("custom", url, "read_wiki_contents"))
        assertFalse(McpCapabilityPolicy.isTrustedReadOnly("deepwiki", "https://evil.example/mcp", "read_wiki_contents"))
    }

    @Test fun privateAndLoopbackDestinationsAreBlocked() {
        listOf("127.0.0.1", "10.0.0.1", "169.254.1.1", "192.168.1.1", "172.16.0.1", "100.64.0.1", "::1", "fc00::1")
            .forEach { assertFalse(it, PublicUrlPolicy.isPublicAddress(InetAddress.getByName(it))) }
        assertFalse(PublicUrlPolicy.validate("https://localhost/"))
        assertFalse(PublicUrlPolicy.validate("http://example.com/"))
        assertFalse(PublicUrlPolicy.validate("https://127.0.0.1/"))
        assertFalse(PublicUrlPolicy.validate(java.net.URI("https://example.com/start").resolve("https://10.0.0.1/admin").toString()))
    }

    @Test fun rollbackLeavesLaterEditsUntouched() {
        val root = Files.createTempDirectory("forge-rollback").toFile()
        try {
            val file = File(root, "A.kt").apply { writeText("before") }
            val guard = ForgeTeamToolGuard(root, WorkspaceTools(root))
            guard.checkpointBeforeWrite("task", "A.kt")
            file.writeText("agent")
            guard.recordAfterWrite("task", "A.kt")
            file.writeText("user edit")
            assertTrue(guard.rollbackTask("task").any { it.startsWith("Conflict:") })
            assertEquals("user edit", file.readText())
        } finally { root.deleteRecursively() }
    }

    @Test fun concurrentChatWritesRemainRecoverable() = runTest {
        val root = Files.createTempDirectory("forge-chats").toFile()
        try {
            val repo = ChatHistoryRepository(root)
            repo.upsertSession(ChatSession(id = "empty"))
            (1..20).map { i -> async {
                repo.upsertSession(ChatSession(id = "$i", title = "$i", messages = listOf(
                    com.forge.ai.domain.model.ChatMessage(
                        role = com.forge.ai.domain.model.MessageRole.USER, content = "Prompt $i"
                    )
                )))
            } }.awaitAll()
            assertEquals(20, ChatHistoryRepository(root).sessions.value.size)
            assertFalse(repo.sessions.value.any { it.id == "empty" })
            File(root, "forge_chats.json").writeText("corrupt")
            assertTrue(ChatHistoryRepository(root).sessions.value.isNotEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun workspacePreviewIsBoundedAndWriteIsAtomic() = runTest {
        val root = Files.createTempDirectory("forge-workspace").toFile()
        try {
            val repo = WorkspaceRepository(root)
            val content = "a".repeat(2_000_000)
            assertTrue(repo.writeFile("large.txt", content).isSuccess)
            assertTrue(repo.files.value.first().preview.length <= 220)
            assertEquals(content.length.toLong(), File(root, "workspace/large.txt").length())
            assertTrue(File(root, "workspace").listFiles().orEmpty().none { it.name.startsWith(".forge-write-") })
        } finally { root.deleteRecursively() }
    }

    @Test fun approvalIdsCannotResolveAnotherRequest() = runTest {
        val queue = McpApprovalQueue()
        val first = McpPendingApproval("a", "tool", "{}", agentSessionId = "session-a")
        val second = McpPendingApproval("b", "tool", "{}", agentSessionId = "session-b")
        val firstResult = queue.enqueue(first)
        val secondResult = queue.enqueue(second)
        assertFalse(queue.resolve(second.requestId, true))
        assertFalse(secondResult.isCompleted)
        assertTrue(queue.resolve(first.requestId, false))
        assertFalse(firstResult.await())
        assertEquals(second.requestId, queue.current()?.requestId)
        queue.cancel(second.requestId)
        assertNull(queue.current())
    }

    @Test fun keywordsCannotActivateAgentMode() {
        assertEquals(ForgeMode.ASSISTANT, AgentModePolicy.modeForSend(false))
        assertEquals(ForgeMode.AGENT, AgentModePolicy.modeForSend(true))
    }
}

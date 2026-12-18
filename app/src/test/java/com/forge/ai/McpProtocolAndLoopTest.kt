package com.forge.ai

import com.forge.ai.data.local.McpServersRepository
import com.forge.ai.data.remote.McpClient
import com.forge.ai.domain.agent.McpAgentLoop
import com.forge.ai.domain.model.McpApprovalMode
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.domain.model.McpToolSchema
import com.forge.ai.domain.tools.WebBrowserHelper
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProtocolAndLoopTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `defaultPresets includes DeepWiki enabled by default and GitHub Ask mode`() {
        val presets = McpServersRepository.defaultPresets()
        assertEquals(6, presets.size)

        val deepWiki = presets.first { it.id == "deepwiki" }
        assertTrue(deepWiki.enabled)
        assertEquals("https://mcp.deepwiki.com/mcp", deepWiki.url)
        assertEquals(McpApprovalMode.AUTO, deepWiki.approvalMode)
        assertFalse(deepWiki.requiresAuth)

        val tavily = presets.first { it.id == "tavily_mcp" }
        assertFalse(tavily.enabled)
        assertEquals("https://mcp.tavily.com/mcp", tavily.url)

        val exa = presets.first { it.id == "exa_mcp" }
        assertFalse(exa.enabled)
        assertEquals("https://mcp.exa.ai/mcp", exa.url)

        val github = presets.first { it.id == "github_official" }
        assertFalse(github.enabled)
        assertTrue(github.requiresAuth)
        assertEquals(McpApprovalMode.ASK_BEFORE_RUNNING, github.approvalMode)
    }

    @Test
    fun `parseToolsListResponse supports 2026-07-28 and 2025-11-25 shapes and SSE framing`() {
        val ssePayload = """
            event: message
            data: {"jsonrpc":"2.0","id":2,"result":{"resultType":"tools","ttlMs":60000,"tools":[{"name":"ask_question","description":"Ask DeepWiki","inputSchema":{"type":"object","properties":{"repo":{"type":"string"}}}}]}}
        """.trimIndent()

        val extracted = McpClient.extractSseJsonObject(ssePayload)!!
        val res2026 = McpClient.parseToolsListResponse("deepwiki", "DeepWiki", extracted)
        assertTrue(res2026.ok)
        assertEquals(60_000L, res2026.ttlMs)
        assertEquals(1, res2026.tools.size)
        assertEquals("ask_question", res2026.tools[0].name)

        val legacyJson = json.parseToJsonElement(
            """{"jsonrpc":"2.0","id":3,"result":{"tools":[{"name":"fetch","description":"Fetch URL"}]}}"""
        ).jsonObject
        val res2025 = McpClient.parseToolsListResponse("fetch_web", "Fetch Web", legacyJson)
        assertTrue(res2025.ok)
        assertEquals(300_000L, res2025.ttlMs)
        assertEquals("fetch", res2025.tools[0].name)
    }

    @Test
    fun `parseToolCallResponse distinguishes JSON-RPC protocol error vs isError true`() {
        val protocolErr = json.parseToJsonElement(
            """{"jsonrpc":"2.0","id":4,"error":{"code":-32601,"message":"Method not found"}}"""
        ).jsonObject
        val parsedProto = McpClient.parseToolCallResponse(protocolErr)
        assertFalse(parsedProto.ok)
        assertTrue(parsedProto.isProtocolError)
        assertFalse(parsedProto.isToolError)
        assertTrue(parsedProto.outputText.contains("-32601"))

        val selfCorrectErr = json.parseToJsonElement(
            """{"jsonrpc":"2.0","id":5,"result":{"isError":true,"content":[{"type":"text","text":"Repository not found; try owner/repo format"}]}}"""
        ).jsonObject
        val parsedToolErr = McpClient.parseToolCallResponse(selfCorrectErr)
        assertFalse(parsedToolErr.ok)
        assertFalse(parsedToolErr.isProtocolError)
        assertTrue(parsedToolErr.isToolError)
        assertTrue(parsedToolErr.outputText.contains("owner/repo"))
    }

    @Test
    fun `McpAgentLoop caps exposed tools at 20, max rounds at 8, and blocks unsafe URLs`() {
        assertEquals(8, McpAgentLoop.MAX_ROUNDS)
        assertEquals(20, McpAgentLoop.MAX_EXPOSED_TOOLS)

        val server = McpServerConfig(id = "s1", name = "Test", url = "https://mcp.deepwiki.com/mcp", enabled = true)
        val tools = (1..30).map { i ->
            McpToolSchema(
                serverId = "s1",
                serverName = "Test",
                name = "tool_$i",
                description = "Desc $i",
                inputSchemaJson = buildJsonObject { put("type", "object") }
            )
        }
        val (defs, lookup) = McpAgentLoop.buildToolDefinitions(listOf(server), mapOf("s1" to tools))
        assertEquals(20, defs.size)
        assertEquals(20, lookup.size)

        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("file:///etc/passwd"))
        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("https://localhost:3000/mcp"))
        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("https://192.168.1.5/mcp"))
    }
}

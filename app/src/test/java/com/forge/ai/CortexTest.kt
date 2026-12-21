package com.forge.ai

import com.forge.ai.domain.cortex.*
import com.forge.ai.domain.agent.*
import com.forge.ai.domain.model.*
import com.forge.ai.data.remote.KadoClient
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class CortexTest {
    private val engine = CortexEngine()
    private fun request(text: String) = CortexRequest(
        ChatSession(messages = listOf(ChatMessage(role = MessageRole.USER, content = text))),
        ForgeSettings(), emptyList(), false, true, setOf("read_file","delete_file","web_search"), emptyMap())

    @Test fun languagesAndStructure() {
        val cases = mapOf("नमस्ते" to Intent.Conversation, "2 × 34" to Intent.Mathematics,
            "Python mein code likho" to Intent.Coding, "写诗" to Intent.Creative,
            "Plan a trip" to Intent.Planning, "busca noticias" to Intent.Research,
            "Read file a.txt" to Intent.ToolExecution, "为什么" to Intent.Reasoning,
            "What is gravity?" to Intent.Knowledge)
        cases.forEach { (text, expected) -> assertEquals(text, expected, IntentAnalyzer().analyze(text)) }
    }

    @Test fun isolatedHistoryAndMemory() = runTest {
        val a = request("hello")
        val prior = ChatMessage(role = MessageRole.USER, content = "Always reply in Hindi")
        val r = a.copy(settings = ForgeSettings(personalMemory = true), session = a.session.copy(messages = listOf(prior,prior) + a.session.messages),
            memories = listOf(MemoryItem(content = "I prefer tea"), MemoryItem(content = "I prefer secret", projectId = "other")))
        val result = engine.prepare(r)
        assertEquals(2, result.history.size)
        assertTrue("prefer tea" in result.prompt)
        assertFalse("secret" in result.prompt)
        assertFalse("prefer tea" in engine.prepare(r.copy(settings = ForgeSettings())).prompt)
        assertEquals(a.session.messages, engine.prepare(a).history)
    }

    @Test fun strategiesAndPermissions() = runTest {
        val web = request("latest news")
        assertEquals(Strategy.Clarification, engine.prepare(web).decision.strategy)
        assertEquals(Strategy.Research, engine.prepare(web.copy(web = true)).decision.strategy)
        assertEquals(Strategy.Clarification, engine.prepare(request("do it")).decision.strategy)
        val file = request("read file notes.txt")
        assertTrue(engine.prepare(file).decision.allowed.isEmpty())
        val agent = file.copy(session = file.session.copy(mode = ForgeMode.AGENT))
        assertEquals(setOf("read_file"), engine.prepare(agent).decision.allowed)
        assertTrue(engine.prepare(agent.copy(settings = ForgeSettings(toolsAccess = "Off"))).decision.allowed.isEmpty())
        assertTrue(engine.prepare(agent.copy(toolsEnabled = false)).decision.allowed.isEmpty())
    }

    @Test fun contextualFollowUpAndRemoteSelection() = runTest {
        val r = request("continue")
        val previous = listOf(ChatMessage(role = MessageRole.USER, content = "solve 2+2"),
            ChatMessage(role = MessageRole.ASSISTANT, content = "4"))
        assertEquals(Intent.Mathematics, engine.prepare(r.copy(session = r.session.copy(
            messages = previous + r.session.messages))).decision.intent)
        val remote = request("use MCP read_wiki_contents").copy(remoteNames = mapOf(
            "mcp_x_read_wiki_contents" to "read_wiki_contents", "mcp_x_delete" to "delete"))
        assertEquals(setOf("mcp_x_read_wiki_contents"), engine.prepare(remote).decision.allowed)
    }

    @Test fun schemaValidation() {
        val schema = Json.parseToJsonElement("""{"required":["path"],"properties":{"path":{"type":"string"}}}""").jsonObject
        listOf("oops","{}","[]","""{"path":3}""").forEach { assertFalse(ToolSelector.valid(it,schema)) }
        assertTrue(ToolSelector.valid("""{"path":"a"}""",schema))
    }

    @Test fun boundedAndCancellable() = runTest {
        val simple = engine.prepare(request("hi")).decision.budget
        assertEquals(1,simple.calls)
        assertTrue(runCatching { simple.check(listOf(InferenceMessage("user","a".repeat(10000))),null) }.isFailure)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            currentCoroutineContext().cancel()
            engine.prepare(request("hello"))
            fail("cancelled classification returned")
        }
        job.join()
        assertTrue(job.isCancelled)
    }

    @Test fun compareStreamingRequests() = runTest {
        val limits = mutableListOf<Int>()
        val client = KadoClient({ "kado_eu_test" }, OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = Buffer()
            chain.request().body!!.writeTo(buffer)
            limits += Json.parseToJsonElement(buffer.readUtf8()).jsonObject.getValue("max_completion_tokens").jsonPrimitive.int
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok")
                .body("data: {\"choices\":[{\"delta\":{\"content\":\"ok\"}}],\"usage\":{\"total_tokens\":42}}\n\ndata: [DONE]\n".toResponseBody()).build()
        }.build())
        val assistant = ForgeAgentEngine(client, UnifiedExecutionRuntime())
        for (text in listOf("hello","What is gravity?","Compare two algorithms")) {
            val r = request(text)
            for (enabled in listOf(false,true)) {
                val result = if (enabled) engine.prepare(r) else null
                val metrics = CortexDiagnostics()
                val events = assistant.runAssistant(result?.history ?: r.session.messages,
                    r.settings.copy(systemPrompt = result?.prompt ?: r.settings.systemPrompt),
                    result?.decision?.budget, metrics).toList()
                assertEquals(listOf("ok"),events.filterIsInstance<AgentEvent.ContentDelta>().map { it.text })
                assertTrue(metrics.summary(result?.decision?.strategy).contains("42 tokens"))
            }
        }
        assertEquals(listOf(2048,192,2048,1280,2048,2048),limits)
    }
    @Test fun unselectedAndDeniedCallsNeverExecute() = runTest {
        val server = McpServerConfig(id = "x", name = "test", url = "https://example.org", enabled = true)
        val schemas = listOf("lookup", "delete").map { McpToolSchema("x","test",it,it,buildJsonObject {}) }
        val r = request("use MCP lookup").copy(remoteNames = mapOf("mcp_x_lookup" to "lookup", "mcp_x_delete" to "delete"))
        val result = engine.prepare(r)
        var approvals = 0
        for (name in listOf("delete", "lookup")) {
            var attempts = 0
            val client = KadoClient({ "kado_eu_test" }, OkHttpClient.Builder().addInterceptor { chain ->
                val message = if (++attempts == 1)
                    """{"role":"assistant","tool_calls":[{"id":"one","function":{"name":"mcp_x_$name","arguments":"{}"}}]}"""
                else """{"role":"assistant","content":"denied"}"""
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok")
                    .body("""{"choices":[{"message":$message}]}""".toResponseBody()).build()
            }.build())
            val loop = McpAgentLoop(com.forge.ai.data.remote.McpClient(), kadoClient = client)
            val events = loop.runWithMcpTools(result.history, r.settings, listOf(server), mapOf("x" to schemas),
                emptyMap(), { error("No remote call authorized") }, { approvals++; false },
                decision = result.decision).toList()
            if (name == "delete") {
                assertEquals(0, approvals)
                assertTrue(events.last() is AgentEvent.Error)
                assertEquals(1, attempts)
            } else {
                assertEquals(1, approvals)
                assertEquals(AgentEvent.FinalContent("denied"), events.last())
                assertEquals(2, attempts)
            }
        }
    }
}

package com.forge.ai

import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import com.forge.ai.data.remote.KadoClient
import kotlinx.coroutines.flow.*
import com.forge.ai.browser.*
import com.forge.ai.data.local.WorkspaceRepository
import com.forge.ai.data.remote.McpClient
import com.forge.ai.domain.agent.*
import com.forge.ai.domain.cortex.*
import com.forge.ai.domain.model.*
import com.forge.ai.domain.tools.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.*

class CapabilityUpgradeTest {
    private fun request(text:String) = CortexRequest(ChatSession(mode=ForgeMode.AGENT,
        messages=listOf(ChatMessage(role=MessageRole.USER,content=text))),ForgeSettings(),emptyList(),
        true,true,setOf("browser_snapshot","browser_click","browser_type","list_files","read_file","write_file"),emptyMap())

    @Test fun browserScope() {
        val r=request("Click the button in the browser")
        val selector=ToolSelector()
        assertEquals(setOf("browser_snapshot","browser_click"),selector.select(r,Intent.ToolExecution))
        assertFalse(selector.select(r.copy(web=false),Intent.Research).any { it.startsWith("browser_") })
        assertTrue(selector.select(r.copy(toolsEnabled=false),Intent.Research).isEmpty())
    }
    @Test fun staleNodeRecoveryNeedsUniqueIdentity() {
        val n=DomNode(1,"button","Read")
        assertEquals(7,DomBridgeScripts.recover(n,listOf(n.copy(id=7)))?.id)
        assertNull(DomBridgeScripts.recover(n,listOf(n,n.copy(id=2))))
        assertNull(DomBridgeScripts.recover(n,listOf(n.copy(label="Pay"))))
        assertFalse(DomBridgeScripts.SNAPSHOT_SCRIPT.contains("el.value"))
        assertFalse(DomBridgeScripts.typeScript(1,"secret",true).contains("form.submit"))
    }
    @Test fun independentClaimsAndCorroboration() {
        val verifier=EvidenceVerifier(TemporalIntelligence(Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"),ZoneOffset.UTC)))
        val sources=(1..2).map { verifier.inspect("latest transit",ChatCitationSource(it,"transit","https://s$it.gov","s$it.gov"),
            "Published: 2026-06-01\nTransit opened.") }
        val review=ResponseValidator(verifier).validate("Transit opened. [1]\nThe price doubled. [4]",
            "latest transit",true,false,sources,emptyList())
        assertEquals(Verification.Supported,review.status)
        assertTrue(review.text.contains("[1] [2]") && review.text.contains("Partial"))
        assertFalse("doubled" in review.text)
    }
    @Test fun boundedSearch() {
        assertEquals(3,LiveWebSearchEngine.queries("Compare solar power vs wind power").size)
        assertEquals(1,LiveWebSearchEngine.queries("local news").size)
        assertTrue(LiveWebSearchEngine.queries("solar;cloud;earth;oceans").size<=3)
    }
    @Test fun catalogFiltersUnsafeAndUnknownResources() {
        val response=Json.parseToJsonElement("""{"resources":[{"name":"manual","uri":"https://example.org/manual"},{"name":"bad","uri":"file:///private"}]}""").jsonObject
        val items=McpClient.catalog("x","x","resources",response)
        assertEquals("resources/read",items.single().method)
        assertEquals("https://example.org/manual",items.single().target)
    }
    @Test fun promptSchemaAndTypedNestedValidation() {
        val response=Json.parseToJsonElement("""{"prompts":[{"name":"brief","arguments":[{"name":"topic","required":true}]}]}""").jsonObject
        val prompt=McpClient.catalog("x","x","prompts",response).single()
        assertEquals("prompts/get",prompt.method)
        assertFalse(ToolSelector.valid("{}",prompt.inputSchemaJson))
        assertTrue(ToolSelector.valid("""{"topic":"weather"}""",prompt.inputSchemaJson))
        val schema=Json.parseToJsonElement("""{"properties":{"x":{"type":"array","items":{"type":"integer","minimum":1}}}}""").jsonObject
        assertFalse(ToolSelector.valid("""{"x":[2,0]}""",schema))
        assertTrue(ToolSelector.valid("""{"x":[1,2]}""",schema))
    }
    @Test fun progressiveSelectionBeyondFirstPage() {
        val catalog=(1..49).map { McpToolSchema("x","x","item_$it","",buildJsonObject {}) }+
            McpToolSchema("x","x","lookup_transit","bus times",buildJsonObject {})
        val ranked=McpAgentLoop.rankCatalog("lookup transit",mapOf("x" to catalog)).getValue("x")
        assertEquals("lookup_transit",ranked.first().name)
        assertEquals(20,ranked.size)
    }
    @Test fun dependencyAndPermissionChecks() {
        val root=Files.createTempDirectory("skills").toFile()
        try {
            fun skill(id:String,extra:String) {
                val folder=File(root,id).apply { mkdirs() }
                File(folder,"SKILL.md").writeText("---\nname: $id\nversion: 2.1\n$extra\n---\nBody")
            }
            skill("core","permissions: [web]")
            skill("summary","depends: [core]")
            skill("loop","depends: [loop]")
            skill("conflict","depends: [core]\nconflicts: [core]")
            val manager=SkillManager(root)
            assertTrue(manager.resolve("loop",emptySet()).isEmpty())
            assertTrue(manager.resolve("summary",emptySet()).isEmpty())
            assertTrue(manager.resolve("conflict",setOf("web")).isEmpty())
            assertEquals(listOf("core","summary"),manager.resolve("summary",setOf("web")).map { it.id })
            manager.setSkillEnabled("core",false)
            assertTrue(manager.resolve("summary",setOf("web")).isEmpty())
        } finally { root.deleteRecursively() }
    }
    @Test fun revisionGuardSerializesWriters() = runTest {
        val root=Files.createTempDirectory("workspace").toFile()
        try {
            val repo=WorkspaceRepository(root)
            repo.writeFile("a","initial","").getOrThrow()
            val revision=NativeEditingEngine.revision("initial")
            val results=(1..2).map { async(Dispatchers.IO) { repo.writeFile("a","edit$it",revision) } }.awaitAll()
            assertEquals(1,results.count { it.isSuccess })
            val current=repo.readFile("a").getOrThrow()
            assertTrue(current.startsWith("edit"))
            val ver=repo.fileVersions("a").first()
            assertFalse(repo.restoreVersion("a",ver,revision))
            assertTrue(repo.restoreVersion("a",ver,NativeEditingEngine.revision(current)))
            assertEquals("initial",repo.readFile("a").getOrThrow())
        } finally { root.deleteRecursively() }
    }
    @Test fun memoryConflictsAndSecrets() {
        val r=request("language").copy(settings=ForgeSettings(personalMemory=true), memories=listOf(MemoryItem(content="language: old",updatedAtMs=1),
            MemoryItem(content="language: new"),MemoryItem(content="language: hidden",projectId="other"),
            MemoryItem(content="always set password=secret")))
        val text=ContextAnalyzer().memory(r,ReasoningBudget(5000,512,1))
        assertTrue("new" in text)
        assertTrue(listOf("old","hidden","secret").none { it in text })
    }
    @Test fun unsupportedSuccessIsRejected() {
        val validator=ResponseValidator(EvidenceVerifier(TemporalIntelligence()))
        assertEquals(Verification.Withheld,validator.validate("Done!","delete file",false,false,emptyList(),emptyList()).status)
    }
    @Test fun oauthBoundaries() = runTest {
        val root="https://example.org/mcp"
        assertTrue(McpClient.sameOrigin(root,"https://example.org/token"))
        listOf("https://fake.example.org/token","http://example.org/token","https://example.org:441/token",
            "https://user@example.org/token").forEach { assertFalse(McpClient.sameOrigin(root,it)) }
        val client=McpClient(OkHttpClient.Builder().addInterceptor { chain ->
            val body="""{"issuer":"https://example.org","authorization_endpoint":"https://example.org/auth","token_endpoint":"https://example.org/token","code_challenge_methods_supported":["S256"]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok").body(body.toResponseBody()).build()
        }.build())
        val server=McpServerConfig(name="test",url=root,enabled=true)
        val first=client.beginOAuth(server,"public-demo")
        val second=client.beginOAuth(server,"public-demo")
        assertNotEquals(first,second)
        assertTrue("code_challenge_method=S256" in first && "code_verifier" !in first)
    }

    @Test fun matchingSseAndPagination() = runTest {
        var pages=0
        val client=McpClient(OkHttpClient.Builder().addInterceptor { chain ->
            val buffer=okio.Buffer()
            chain.request().body!!.writeTo(buffer)
            val rpc=Json.parseToJsonElement(buffer.readUtf8()).jsonObject
            val id=rpc["id"]
            val result=when(rpc["method"]!!.jsonPrimitive.content) {
                "initialize" -> """{"protocolVersion":"2025-11-25","capabilities":{"tools":{}}}"""
                "notifications/initialized" -> "{}"
                else -> {
                    assertEquals("2025-11-25",chain.request().header("MCP-Protocol-Version"))
                    if(++pages==1) """{"tools":[{"name":"first"}],"nextCursor":"two"}"""
                    else {
                        assertEquals("two",rpc["params"]!!.jsonObject["cursor"]!!.jsonPrimitive.content)
                        """{"tools":[{"name":"second"}]}"""
                    }
                }
            }
            val sse="data: {\"id\":999,\"result\":{}}\n\ndata: {\"id\":$id,\"result\":$result}\n\n"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok")
                .header("Content-Type","text/event-stream").body(sse.toResponseBody()).build()
        }.build())
        val result=client.discoverTools("demo","test","https://example.org/mcp")
        assertEquals(listOf("first","second"),result.tools.map { it.name })
        assertEquals(2,pages)
    }

    @Test fun agentIndependentReadCheckpoints() = runTest {
        var calls=0
        val client=KadoClient({"kado_eu_fixture"},OkHttpClient.Builder().addInterceptor { chain ->
            val reply=if(++calls==1) """{"role":"assistant","tool_calls":[{"id":"1","function":{"name":"read_file","arguments":"{\"path\":\"a\"}"}},{"id":"2","function":{"name":"read_file","arguments":"{\"path\":\"b\"}"}}]}"""
            else """{"role":"assistant","content":"Observed both results."}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok")
                .body("""{"choices":[{"message":$reply}]}""".toResponseBody()).build()
        }.build())
        val dir=Files.createTempDirectory("reads").toFile()
        try {
            File(dir,"a").writeText("first")
            File(dir,"b").writeText("second")
            val loop=McpAgentLoop(McpClient(),kadoClient=client)
            val events=loop.runWithMcpTools(request("read files").session.messages,ForgeSettings(),emptyList(),emptyMap(),emptyMap(),
                {error("no server")},{false},WorkspaceTools(dir).asAgentTools(),true,true)
                .onEach { if(it is AgentEvent.ToolStarted) it.persisted!!.complete(true) }.toList()
            assertEquals(2,events.filterIsInstance<AgentEvent.ToolFinished>().count { it.log.status==ToolStatus.SUCCESS })
            assertEquals(2,calls)
        } finally { dir.deleteRecursively() }
    }
}

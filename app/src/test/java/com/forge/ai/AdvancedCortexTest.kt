package com.forge.ai

import com.forge.ai.data.local.ChatHistoryRepository
import com.forge.ai.data.remote.*
import com.forge.ai.domain.agent.*
import com.forge.ai.domain.cortex.*
import com.forge.ai.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.nio.file.Files
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class AdvancedCortexTest {
    private val math=MathVerificationEngine()
    private val sale="₹2,400 cost, 35% markup, 20% discount and 5% selling-price commission"
    private val engine=CortexEngine()
    private fun request(q:String)=CortexRequest(ChatSession(messages=listOf(ChatMessage(role=MessageRole.USER, content=q))),
        ForgeSettings(),emptyList(),false,true,emptySet(),emptyMap())

    @Test fun commissionRegression() {
        val gain=math.calculate(sale)!!
        val loss=math.calculate("Same conditions with 25% discount.",sale)!!
        assertEquals(0,gain.value.compareTo("62.40".toBigDecimal()))
        assertEquals(0,gain.percent!!.compareTo("2.6".toBigDecimal()))
        assertEquals(0,loss.value.compareTo("-91.50".toBigDecimal()))
        assertEquals(0,loss.percent!!.compareTo("-3.8125".toBigDecimal()))
        val review=CorrectionEngine().correct("₹62.40 profit",loss)
        assertTrue(review.corrected && review.text.startsWith("₹91.50 loss (3.8125%)"))
    }
    @Test fun grammarAndLimits() {
        listOf("1/0","2+System.exit(0)","1e1000+1","(".repeat(80)+"1+1"+")".repeat(80),
            "100+10%","1 km to kg","2026-01-01","1000% off 20","1+","1".repeat(600)+"+2").forEach {
            assertNull(it,math.calculate(it))
        }
        assertEquals("3",math.calculate("-(3-5)+1")?.answer)
        assertEquals("1000 g",math.calculate("1 kg to g")?.answer)
    }
    private val time=TemporalIntelligence(Clock.fixed(Instant.parse("2026-12-31T20:00:00Z"),ZoneId.of("Asia/Kolkata")))
    @Test fun localTimeAcrossYearBoundary() {
        assertEquals("2027-01-01",time.resolve("today"))
        assertEquals("2026-12-31",time.resolve("yesterday"))
        assertTrue("Asia/Kolkata" in time.context())
    }
    @Test fun evidenceProvenance() {
        val verifier=EvidenceVerifier(time)
        fun source(pub:String,event:String="2026-12-31",value:Int=20)=verifier.inspect("latest rain",
            ChatCitationSource(1,"rain","https://example.gov","example.gov"),
            "Published: $pub\nEvent date: $event\nRain: $value.")
        val current=source("2027-01-01")
        assertTrue(verifier.check("Rain: 20. [1]",listOf(current),true))
        assertFalse(verifier.check("Rain: 20. [1]",listOf(source("2024-01-01")),true))
        assertFalse(verifier.check("Rain: 20. [1]",listOf(current,source("2027-01-01",value=40)),true))
        assertFalse(verifier.check("Rain: 20. [1]",listOf(current,source("2027-01-01","2026-12-20")),true))
        assertFalse(verifier.check("Rain: 20. [2]",listOf(current),true))
        assertFalse(verifier.check("Rain: 20. [1]",listOf(source("2027-01-02")),true))
    }
    @Test fun localAndStreaming() = runTest {
        val local=engine.advanced(request(sale))
        val result=local.guard(emptyFlow()).single() as AgentEvent.FinalContent
        assertTrue(result.text.startsWith("₹62.40 profit (2.6%)"))
        assertEquals(0,local.evaluate().calls)
        val ordinary=engine.advanced(request("Hi"))
        val events=ordinary.guard(flowOf(AgentEvent.ContentDelta("Hi"))).toList()
        assertTrue(events.first() is AgentEvent.ContentDelta)
        val held=engine.advanced(request("Calculate the profit on a deal"))
        val rejected=held.guard(flowOf(AgentEvent.ContentDelta("Profit 40 and loss 30"))).single()
        assertTrue(rejected is AgentEvent.FinalContent && "40" !in rejected.text)
        assertFalse(held.evaluate().verified)
    }
    @Test fun retryBoundaryAndCancellation() = runTest {
        for(message in listOf("network","429 quota","401","timeout","partial")) {
            val turn=engine.advanced(request("Compare two options"))
            var count=0
            turn.guard(flow { count++; turn.result.diagnostics.begin(); emit(AgentEvent.Error(message)) }).toList()
            assertEquals(if(message in listOf("network","timeout")) 2 else 1,count)
        }
        val turn=engine.advanced(request("Compare two options"))
        var calls=0
        turn.guard(flow { calls++; emit(AgentEvent.ContentDelta("Started"));emit(AgentEvent.Error("network")) }).toList()
        assertEquals(1,calls)
        val job=launch(start=CoroutineStart.UNDISPATCHED) { turn.guard(flow { awaitCancellation() }).collect() }
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }
    @Test fun persistenceIsolationAndDeletion() = runTest {
        val dir=Files.createTempDirectory("cx").toFile()
        try {
            val store=ExperienceStore()
            val item=engine.advanced(request(sale)).evaluate()
            val session=store.append(request(sale).session,item)
            val repo=ChatHistoryRepository(dir)
            assertTrue(repo.upsertSession(session))
            val loaded=ChatHistoryRepository(dir).sessions.value.single()
            assertEquals(listOf(item),ExperienceRetriever().relevant(loaded,Intent.Mathematics))
            assertTrue(ExperienceRetriever().relevant(ChatSession(),Intent.Mathematics).isEmpty())
            assertEquals(32,store.retain(List(50){item}).size)
            assertTrue(store.retain(listOf(item.copy(timestamp=0))).isEmpty())
            assertTrue(ExperienceRetriever().relevant(session.copy(experiences=listOf(item.copy(verified=false))),item.intent).isEmpty())
            repo.upsertSession(session.copy(experiences=emptyList()))
            assertTrue(ChatHistoryRepository(dir).sessions.value.single().experiences.isEmpty())
            assertFalse(dir.listFiles()!!.any { "Mathematics" in it.readText() })
        } finally { dir.deleteRecursively() }
    }
    @Test fun correctedEvidenceChangesOnlyAuthorizedBudget() = runTest {
        val r=request("latest rainfall").copy(web=true, settings=ForgeSettings(personalMemory=true))
        val turn=engine.advanced(r,time=time)
        turn.sources.add(turn.verifier.inspect(r.prompt,ChatCitationSource(1,"rainfall","https://example.gov","example.gov"),
            "Published: 2027-01-01\nRainfall rose."))
        val output=turn.guard(flowOf(AgentEvent.FinalContent("Rainfall rose."))).single()
        assertEquals(AgentEvent.FinalContent("Rainfall rose. [1]"),output)
        val item=turn.evaluate()
        assertTrue(item.corrected && item.verified)
        val next=r.copy(session=ExperienceStore().append(r.session,item))
        assertTrue(engine.advanced(next,time=time).result.decision.budget.output < turn.result.decision.budget.output)
        assertNotEquals(Strategy.Research,engine.advanced(next.copy(web=false),time=time).result.decision.strategy)
    }
    @Test fun checkpointFailureBlocksExecution() = runTest {
        val server=McpServerConfig(id="demo",name="test",enabled=true,url="https://example.org")
        val schema=McpToolSchema("demo","test","lookup","lookup",kotlinx.serialization.json.buildJsonObject {})
        val client=KadoClient({"kado_eu_fixture"},OkHttpClient.Builder().addInterceptor { chain ->
            val reply="""{"choices":[{"message":{"role":"assistant","tool_calls":[{"id":"a","function":{"name":"mcp_demo_lookup","arguments":"{}"}}]}}]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok")
                .body(reply.toResponseBody()).build()
        }.build())
        val loop=McpAgentLoop(McpClient(),kadoClient=client)
        var approvals=0
        val events=loop.runWithMcpTools(request("lookup").session.messages,ForgeSettings(),listOf(server),
            mapOf("demo" to listOf(schema)),emptyMap(),{error("blocked")},{approvals++;false},requireCheckpoint=true)
            .onEach { if(it is AgentEvent.ToolStarted) it.persisted!!.complete(false) }.toList()
        assertEquals(0,approvals)
        assertTrue((events.last() as AgentEvent.Error).message.contains("checkpoint"))
    }
}

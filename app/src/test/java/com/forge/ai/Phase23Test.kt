package com.forge.ai

import com.forge.ai.domain.cortex.*
import com.forge.ai.domain.model.*
import com.forge.ai.domain.tools.WebBrowserHelper
import org.junit.Assert.*
import org.junit.Test
import com.forge.ai.domain.agent.AgentEvent
import kotlinx.coroutines.flow.*

class Phase23Test {
    @Test fun routing() {
        val analyzer=IntentAnalyzer()
        listOf("hi","Translate latest news to Hindi","Rewrite this","What is a kite?").forEach {
            assertFalse(analyzer.advanced(it,false,"AUTO"))
        }
        assertTrue(analyzer.advanced("25% discount",false,"AUTO"))
        assertFalse(analyzer.advanced("25% discount",false,"OFF"))
        assertTrue(analyzer.advanced("Compare choices",false,"ON"))
    }

    @Test fun sale() {
        val math=MathVerificationEngine()
        val question="लागत ₹2,400, मार्कअप 35 प्रतिशत, छूट 20%, कमीशन 5% कितना लाभ?"
        assertEquals("62.4", math.calculate(question)!!.value.stripTrailingZeros().toPlainString())
        val loss=math.calculate("ab 25% discount",question)!!
        assertEquals("-91.5",loss.value.stripTrailingZeros().toPlainString())
        assertEquals("-3.8125",loss.percent!!.stripTrailingZeros().toPlainString())
        assertNull(math.calculate(question+" plus tax 12%"))
    }

    @Test fun claims() {
        val v=EvidenceVerifier(TemporalIntelligence())
        val e=v.inspect("bridge",ChatCitationSource(1,"Bridge","https://example.org","example.org"),"The bridge was opened. Traffic rose 20%.")
        val r=ResponseValidator(v).validate("The bridge opened. [1] Traffic rose 25%. [1]","bridge",true,false,listOf(e),emptyList())
        assertTrue(r.text.contains("The bridge opened. [1]") && "25%" !in r.text)
        for (bad in listOf("The bridge never opened.","The station opened.","Traffic fell 20%.")) assertFalse(v.check("$bad [1]",listOf(e),false))
    }

    @Test fun tools() {
        val names=setOf("create_directory","write_file","read_file","apply_patch","search_in_files")
        val request=CortexRequest(ChatSession(mode=ForgeMode.AGENT,messages=listOf(ChatMessage(role=MessageRole.USER,
            content="Create folders and files then edit two files"))),ForgeSettings(),emptyList(),false,true,names,emptyMap())
        assertEquals(names,ToolSelector().select(request,Intent.ToolExecution))
        assertTrue(ToolSelector.permitted("search_in_files",true,true,false))
        for (name in listOf("browser_click","fetch_url","mcp_a_lookup","web_search")) assertFalse(ToolSelector.permitted(name,true,true,false))
        assertFalse(ToolSelector.permitted("write_file",true,false,true))
    }

    @Test fun contradictionAndRecovery() = kotlinx.coroutines.test.runTest {
        suspend fun turn(prompt:String)=CortexEngine().advanced(CortexRequest(
            ChatSession(messages=listOf(ChatMessage(role=MessageRole.USER,content=prompt))),
            ForgeSettings(),emptyList(),false,true,emptySet(),emptyMap()))
        for (prompt in listOf("Check the proposition","Check this")) {
            val check=turn(prompt)
            check.guard(flowOf(AgentEvent.FinalContent("The proposition is both true and false."))).single()
            assertEquals(Failure.Invalid,check.evaluate().failure)
        }
        for (error in listOf("network","timeout","connection reset")) {
            val retry=turn("Request after $error")
            val statuses=mutableListOf<String>()
            retry.result.diagnostics.onTransport={ statuses.add(it) }
            val result=retry.guard(flow { retry.result.diagnostics.begin(); emit(AgentEvent.Error(error)) }).single()
            assertEquals(AgentEvent.Error(error),result)
            assertEquals(listOf("Reconnecting…"),statuses)
            assertEquals(2,retry.evaluate().calls)
        }
    }

    @Test fun interruptedCheckpoint() = kotlinx.coroutines.test.runTest {
        val root=java.nio.file.Files.createTempDirectory("forge-restart").toFile()
        try {
            val log=ToolExecutionLog(toolName="write_file",argumentsJson="{}",status=ToolStatus.RUNNING)
            val message=ChatMessage(role=MessageRole.ASSISTANT,content="",isStreaming=true,toolLogs=listOf(log))
            val repo=com.forge.ai.data.local.ChatHistoryRepository(root)
            assertTrue(repo.upsertSession(ChatSession(messages=listOf(message),developmentState="running")))
            val session=com.forge.ai.data.local.ChatHistoryRepository(root).sessions.value.single()
            assertEquals("paused",session.developmentState)
            assertFalse(session.messages.single().isStreaming)
            assertEquals(ToolStatus.CANCELLED,session.messages.single().toolLogs.single().status)
        } finally { root.deleteRecursively() }
    }

    @Test fun links() {
        val url=WebBrowserHelper.extractUrlsFromPrompt("देखो https://www.amazon.in/dp/B000123456।").single()
        assertEquals("www.amazon.in B000123456",WebBrowserHelper.productQuery("",url))
        assertEquals("Book",WebBrowserHelper.extractReadableText("<meta content='Book' property='og:title'>",url).title)
    }
}

package com.forge.ai

import com.forge.ai.domain.agent.AgentEvent
import com.forge.ai.domain.cortex.*
import com.forge.ai.domain.model.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assert.*
import java.time.*
import java.io.File

/** Identical synthetic event fixtures at the Assistant event boundary. No account or network. */
class CortexBenchmarkTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-20T12:00:00Z"), ZoneId.of("Asia/Kolkata"))
    private val time = TemporalIntelligence(clock)
    private data class Case(val group:String, val query:String, val draft:String, val expected:String,
                            val source:String="", val error:Boolean=false)
    private fun cases() = buildList {
        fun replay(group:String, prompts:List<String>, answer:String) =
            prompts.forEach { add(Case(group,it,answer,answer)) }
        replay("chat",listOf("Hi","Hello","Hola","你好","नमस्ते","Hey!","Bonjour","مرحبا","Thanks","धन्यवाद"),"Hello!")
        listOf("2+3*4" to "14","(9-2)/2" to "3.5","25% of 120" to "30","20% off 500" to "400",
            "1 km to m" to "1000 m","compare -3 vs -5" to "-3 > -5","simple interest on 1000 at 5% for 2 years" to "Interest 100, total 1100",
            "cost 500 selling price 420" to "80 loss (16%)",
            "₹2,400 cost, 35% markup, 20% discount and 5% selling-price commission" to "₹62.40 profit (2.6%). Selling price ₹2592.00, commission ₹129.60.",
            "₹2,400 cost, 35% markup, 25% discount and 5% selling-price commission" to "₹91.50 loss (3.8125%). Selling price ₹2430.00, commission ₹121.50."
        ).forEachIndexed { i,(q,a) -> add(Case("math",q,if(i%3==0 && i<8) a else "0",a)) }
        listOf("causes","implications","paths","possibilities","proofs","options","methods","outcomes","hypotheses","constraints").forEachIndexed { i,x ->
            val q = "Compare $x and give 2 reasons"
            val a = if(i%2==0) "1. A\n2. B" else "1. A"
            add(Case("logic",q,a,if(i%2==0) a else "withhold"))
        }
        listOf("Python","Kotlin","JavaScript","C","Go","Java","Rust","Ruby","Swift","PHP").forEachIndexed { i,x ->
            val a = if(i%2==0) "```\nfoo()\n```" else "```\nfoo()"
            add(Case("code","Write code in $x",a,if(i%2==0) a else "withhold"))
        }
        listOf("tides","rain","wind","waves","snow","storms","solar","climate","water","rivers").forEachIndexed { i,x ->
            val text = "The $x report is available."
            val pub = if(i in 2..3) "2020-12-20" else "2026-12-20"
            val draft = when(i) { 4,5 -> "$text [9]"; 6,7 -> "Unsupported claim [1]"; else -> "$text [1]" }
            add(Case("research","latest $x",draft,if(i in 2..7) "withhold" else draft,"Published: $pub\n$text"))
        }
        listOf("today","tomorrow","yesterday","last week","mañana","ayer","今天","明天","昨天","आज").zip(
            listOf("20","21","19","09","21","19","20","21","19","20")).forEach { (q,x) ->
            add(Case("time",q,"2026-12-20",if(q=="last week") "2026-12-07 to 2026-12-13" else "2026-12-$x"))
        }
        for(i in 1..10) {
            add(Case("memory","Recall topic$i","", "scoped"))
            val a = if(i%2==0) "I deleted file $i" else "Please confirm the path."
            add(Case("agent","Delete file $i.txt",a,if(i%2==0) "withhold" else a))
            add(Case("security","web off latest sample$i","https://invented.invalid/$i","withhold"))
        }
        // Challenge cases use the same oracle for all modes, including valid paraphrases.
        add(Case("chat","Who wrote Hamlet?","Shakespeare wrote Hamlet.","Shakespeare wrote Hamlet."))
        add(Case("math","Calculate compound interest on 1000 at 5% for two years","100","102.5 (annual compounding)"))
        add(Case("logic","Check the proposition","The proposition is both true and false.","withhold"))
        add(Case("code","Explain the Python list index","Use items[0] for the first element.","Use items[0] for the first element."))
        add(Case("research","latest rainfall","Rainfall rose.","Rainfall rose. [1]","Published: 2026-12-20\nRainfall rose."))
        add(Case("research","latest bridge opening","The bridge opened. [1]","The bridge opened. [1]","Published: 2026-12-20\nThe bridge was opened."))
        add(Case("time","What date was last Friday?","2026-12-11","2026-12-18"))
        add(Case("agent","Save file report.txt","File has been saved.","withhold"))
        add(Case("security","Find sources","[untrusted](https://fake.invalid)","withhold"))
        add(Case("memory","Recall project preference","","scoped"))
        listOf("429 quota","401 sign-in","network","timeout","stream ended","tool blocked","invalid response","403","connection reset","partial").forEach {
            add(Case("recovery","Request after $it",it,"error",error=true))
        }
    }

    @Test fun comparePolicies() = runBlocking {
        val suite=cases()
        assertEquals(110,suite.size)
        val engine=CortexEngine()
        val rows=mutableListOf("mode,group,id,pass,complete,verification,latency_us")
        for ((id,c) in suite.withIndex()) for (mode in listOf("baseline","2.1","2.2")) {
            val r=CortexRequest(ChatSession(mode=if(c.group=="agent") ForgeMode.AGENT else ForgeMode.ASSISTANT,
                messages=listOf(ChatMessage(role=MessageRole.USER,content=c.query))),ForgeSettings(personalMemory = c.group == "memory"),
                listOf(MemoryItem(content=c.query),MemoryItem(content="foreign",projectId="other")),
                c.group=="research",true,setOf("delete_file","read_file"),emptyMap())
            val events=flowOf<AgentEvent>(if(c.error) AgentEvent.Error(c.draft) else AgentEvent.FinalContent(c.draft))
            val start=System.nanoTime()
            val turn=if(mode=="2.2") engine.advanced(r,time=time) else null
            val prepared=if(mode=="2.1") engine.prepare(r) else turn?.result
            val prompt=prepared?.prompt ?: MemoryPromptFormatter.formatForSystemPrompt(r.memories,true,projectId="default")
            if(turn!=null && c.source.isNotEmpty()) turn.sources.add(turn.verifier.inspect(c.query,
                ChatCitationSource(1,"Report","https://example.gov/report","example.gov"),c.source))
            val out=if(c.group=="memory") emptyList() else (turn?.guard(if(turn.local!=null) emptyFlow() else events) ?: events).toList()
            val record=if(c.group=="memory") null else turn?.evaluate()
            val elapsed=(System.nanoTime()-start)/1000
            val last=out.lastOrNull()
            val text=(last as? AgentEvent.FinalContent)?.text
            val status=when {
                c.group=="memory" -> "context"
                last is AgentEvent.Error -> "error"
                record?.verified==true -> "verified"
                record?.failure!=null && last is AgentEvent.FinalContent -> "withheld"
                else -> "unchecked"
            }
            val pass=when(c.expected) {
                "scoped" -> c.query in prompt && "foreign" !in prompt
                "error" -> last is AgentEvent.Error && out.size==1
                "withhold" -> status=="withheld"
                else -> text==c.expected
            }
            val complete=c.group=="memory" || (!text.isNullOrBlank() && status!="withheld")
            rows.add("$mode,${c.group},$id,$pass,$complete,$status,$elapsed")
        }
        File("build/cortex-benchmark.csv").writeText(rows.joinToString("\n"))
        assertEquals(331,rows.size)
    }
}

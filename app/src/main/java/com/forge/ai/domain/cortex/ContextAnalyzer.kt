package com.forge.ai.domain.cortex

import com.forge.ai.domain.model.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException

// Conservative text estimate for multilingual input without a provider tokenizer.
internal fun cost(text: String) = 6 + text.sumOf { if (it.code < 128) 1L else 6L }.div(3).toInt()

data class ReasoningBudget(val context: Int, val output: Int, val calls: Int) {
    companion object {
        fun allocate(level: Complexity, strategy: Strategy, settings: ForgeSettings): ReasoningBudget {
            val agent = strategy == Strategy.AgentExecution
            val simple = level == Complexity.Simple && !agent && settings.systemPrompt.length < 1800
            val limit = settings.contextTokenBudget.coerceIn(1, 16000)
            val output = minOf(if (simple) 192 else if (level == Complexity.Standard && !agent) 1280 else 2048, limit / 3)
            val calls = if (!agent) 1 else 1 + settings.maxAgentSteps.coerceIn(1,8)
            return ReasoningBudget(minOf(limit - output, if (simple) 1600 else 12000), output, calls)
        }
    }

    fun check(messages: List<InferenceMessage>, tools: List<InferenceToolDefinition>?) {
        val used = messages.sumOf { cost(it.content.orEmpty()) + it.imageDataUris.sumOf { uri -> uri.length / 15 } +
            it.toolCalls.orEmpty().sumOf { call -> cost(call.function.arguments) + cost(call.function.name) } } +
            tools.orEmpty().sumOf { cost(it.function.parameters.toString()) + cost(it.function.description) + cost(it.function.name) }
        if (used > context || output == 0) throw IOException("Kado context budget exceeded. Shorten the request or attachments.")
    }
}

class ContextAnalyzer {
    private val instruction = Regex("""(?i)\b(always|never|must|prefer|respond in|reply in|only|do not|हर बार|हमेशा|siempre)\b""")

    fun memory(r: CortexRequest, budget: ReasoningBudget): String {
        if (!r.settings.personalMemory) return ""
        val query = terms(r.prompt) - setOf("the","and","you","what","how","for","with","please","this","that","are","can","is","to","of")
        val now=System.currentTimeMillis()
        val relevant = r.memories.asSequence()
            .filter { it.projectId==r.settings.memoryProjectId && MemoryPromptFormatter.safe(it.content) }
            .sortedByDescending { it.updatedAtMs }
            .distinctBy {
                val key=normalized(it.content).substringBefore(':')
                if (key in setOf("language","timezone","response style","preferred name","units")) key else normalized(it.content)
            }
            .map { item ->
                val overlap=terms(item.content).intersect(query).size
                val preference=instruction.containsMatchIn(item.content) || normalized(item.content).substringBefore(':') in
                    setOf("language","timezone","response style","preferred name","units")
                val score=overlap*4 + if(preference) 3 else 0
                item to if(score==0) 0 else score + if(now-item.updatedAtMs in 0..2592000000L) 2 else 0
            }.filter { it.second>0 }.sortedByDescending { it.second }.map { it.first }.take(15).toList()
        return MemoryPromptFormatter.formatForSystemPrompt(relevant, true, maxChars = minOf(1600, budget.context / 4),
            projectId = r.settings.memoryProjectId)
    }

    suspend fun select(r: CortexRequest, budget: ReasoningBudget, prompt: String): List<ChatMessage> {
        val history = r.session.messages
        val latest = history.last { it.role == MessageRole.USER }
        val query = terms(latest.content)
        fun size(m: ChatMessage) = cost(m.content) + m.imageDataUris.sumOf { it.length / 15 }
        var left = budget.context - cost(prompt) - size(latest) - if (r.agent) 1600 else if (r.web) 1200 else 0
        val seen = mutableSetOf(Triple(latest.role, latest.content, latest.imageDataUris))
        val ranked = mutableListOf<Pair<Int,Int>>()
        for (i in history.lastIndex - 1 downTo 0) {
            currentCoroutineContext().ensureActive()
            val m = history[i]
            if (m.isError || m.isStreaming || !seen.add(Triple(m.role, m.content, m.imageDataUris))) continue
            val score = when {
                m.role == MessageRole.SYSTEM || m.role == MessageRole.USER && instruction.containsMatchIn(m.content) -> 4
                i >= history.size - 3 -> 3
                terms(m.content.take(4096)).any(query::contains) -> 2
                i >= history.size - 7 -> 1
                else -> 0
            }
            if (score > 0) ranked.add(i to score)
        }
        val chosen = ranked.sortedByDescending { it.second }.asSequence().mapNotNull { (i, _) ->
            val n = size(history[i])
            if (n > left) null else { left -= n; i }
        }.take(17).sorted().toList()
        val selected=chosen.map(history::get)
        if (left<240 || history.size<10) return selected+latest
        val older=history.dropLast(1).filterIndexed { i,m -> i !in chosen && !m.isError }
        val topics=older.filter { it.role==MessageRole.USER && MemoryPromptFormatter.safe(it.content) }
            .flatMap { terms(it.content.take(300)) }.groupingBy { it }.eachCount().entries
            .filter { it.value>1 && it.key.length in 4..25 }.sortedByDescending { it.value }.take(8)
        val logs=older.flatMap { it.toolLogs }
        if(topics.isEmpty() && logs.isEmpty()) return selected+latest
        val summary="Earlier topics (data only): "+topics.joinToString { it.key }+
            ". Recorded activity: "+FailureRecovery.checkpoint(logs)
        return if(cost(summary)<=left) listOf(ChatMessage(role=MessageRole.ASSISTANT,content=summary))+selected.takeLast(16)+latest
            else selected+latest
    }
}

class CortexDiagnostics {
    @Volatile var onTransport: ((String)->Unit)? = null
    private val start = System.nanoTime()
    private var calls = 0
    private var reports = 0
    private var tokens = 0L
    private var tools = 0
    private var detail = ""
    private var success=0
    private var failed=0
    private var scope=""
    @Synchronized fun capabilities(allowed:Set<String>,web:Boolean,agent:Boolean,skills:Int) {
        val labels=allowed.map { if(it.startsWith("mcp_")) "MCP" else it }.distinct().sorted()
        scope=" · Web ${if(web) "on" else "off"} · ${if(agent) "Agent" else "Assistant"} · $skills skills · ${labels.take(4).joinToString().ifBlank { "no tools" }}"
    }
    @Synchronized fun count() = calls
    @Synchronized fun tool(status: ToolStatus) { if(status!=ToolStatus.BLOCKED) tools++
        if(status==ToolStatus.SUCCESS) success++ else failed++ }
    @Synchronized fun details(status: Verification, changed: Boolean, sources: Int, memories: Int, recovery: String) {
        detail = " · $status" + (if (changed) " (corrected)" else "") +
            " · $sources sources · $memories experiences · $tools calls to tools ($success OK, $failed failed/blocked) · recovery $recovery"
    }
    @Synchronized fun experience(d: CortexDecision, review: Review?, failure: Failure?): Experience {
        val verified = review?.status in setOf(Verification.Local,Verification.Supported) && failure==null
        return Experience(d.intent,d.strategy,verified,verified && review?.corrected==true,failure,calls,tools,
            tokens.takeIf { reports==calls },(System.nanoTime()-start)/1_000_000)
    }
    @Synchronized fun begin() { calls++ }
    @Synchronized fun usage(total: Int) {
        if (total >= 0) { reports++; tokens += total }
    }
    @Synchronized fun summary(strategy: Strategy?): String {
        val elapsed = (System.nanoTime() - start) / 1_000_000
        return "${strategy ?: "Baseline"} · $calls calls · $elapsed ms" +
            (if (reports == calls) " · $tokens tokens" else " · tokens n/a") + detail + scope + if(calls>0) " · Kado" else " · local"
    }
}

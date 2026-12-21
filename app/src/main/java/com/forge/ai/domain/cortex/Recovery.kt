package com.forge.ai.domain.cortex

import com.forge.ai.domain.model.*
import kotlinx.serialization.Serializable

enum class Failure { Quota, Auth, Network, Timeout, Interrupted, Tool, Invalid }
object FailureRecovery {
    fun classify(message: String): Failure = when {
        Regex("429|quota|rate limit",RegexOption.IGNORE_CASE).containsMatchIn(message) -> Failure.Quota
        Regex("401|403|sign-in|denied inference",RegexOption.IGNORE_CASE).containsMatchIn(message) -> Failure.Auth
        Regex("timeout|timed out",RegexOption.IGNORE_CASE).containsMatchIn(message) -> Failure.Timeout
        Regex("partial|interrupted|stream ended",RegexOption.IGNORE_CASE).containsMatchIn(message) -> Failure.Interrupted
        Regex("network|connection|complete the Kado request",RegexOption.IGNORE_CASE).containsMatchIn(message) -> Failure.Network
        "tool" in message.lowercase() -> Failure.Tool
        else -> Failure.Invalid
    }
    fun retry(failure: Failure, attempts: Int, started: Boolean) =
        !started && attempts<1 && failure in setOf(Failure.Network,Failure.Timeout)
    fun checkpoint(logs: List<ToolExecutionLog>) = logs.groupingBy { it.status }.eachCount()
        .entries.joinToString { "${it.key} ${it.value}" }
    fun resume(logs: List<ToolExecutionLog>) = if (logs.isEmpty()) null else buildString {
        append("Checkpoint · ${checkpoint(logs)}. No actions replayed.")
        val next = logs.indexOfFirst { it.status!=ToolStatus.SUCCESS }
        if (next>=0) append(" Check step ${next+1} before continuing.")
        append(" Review saved results in the activity log and confirm the current state before requesting another change.")
    }
}

@Serializable
data class Experience(val intent: Intent, val strategy: Strategy, val verified: Boolean, val corrected: Boolean,
    val failure: Failure?, val calls: Int, val tools: Int, val tokens: Long?, val durationMs: Long,
    val timestamp: Long = System.currentTimeMillis())

class ExperienceStore {
    fun retain(items: List<Experience>, now: Long = System.currentTimeMillis()) =
        items.filter { now-it.timestamp in 0..2592000000L }.takeLast(32)
    fun append(session: ChatSession, item: Experience) = session.copy(experiences = retain(session.experiences + item))
}
class ExperienceRetriever(private val store: ExperienceStore = ExperienceStore()) {
    fun relevant(session: ChatSession, intent: Intent) = store.retain(session.experiences)
        .filter { it.intent==intent && it.verified && it.failure==null }.takeLast(3)
}

class CortexEvaluator {
    fun record(d: CortexDecision, diagnostics: CortexDiagnostics, review: Review?, failure: Failure?) =
        diagnostics.experience(d,review,failure)
}

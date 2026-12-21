package com.forge.ai.domain.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import com.forge.ai.data.local.redactProviderError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull

/** Common bounded scheduler for streamed local model-agent flows. */
class UnifiedExecutionRuntime(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val retryLimit: Int = 2,
    private val globalToolsEnabled: () -> Boolean = { true }
) {
    fun toolsEnabled(): Boolean = globalToolsEnabled()
    fun run(
        executionId: String,
        timeoutOverrideMs: Long = timeoutMs,
        retryPredicate: (Throwable) -> Boolean = { failure ->
            val message = failure.message.orEmpty()
            message.contains("429") || message.contains("rate", true) || message.contains("timeout", true) ||
                message.contains("tempor", true) || Regex("\\b5[0-9]{2}\\b").containsMatchIn(message)
        },
        block: () -> Flow<AgentEvent>
    ): Flow<AgentEvent> =
        kotlinx.coroutines.flow.flow {
            var attempt = 0
            while (true) {
                var emittedContent = false
                var invokedTool = false
                try {
                    withTimeoutOrNull(timeoutOverrideMs.coerceIn(1_000L, timeoutMs.coerceAtLeast(1_000L))) {
                        block().collect { event ->
                            if (event is AgentEvent.ContentDelta || event is AgentEvent.FinalContent) emittedContent = true
                            if (event is AgentEvent.ToolStarted) invokedTool = true
                            emit(event)
                        }
                        true
                    } ?: emit(AgentEvent.Error("Model timeout. Review any recorded activity before continuing."))
                    break
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    val message = failure.message.orEmpty()
                    if (attempt < retryLimit && !emittedContent && !invokedTool && retryPredicate(failure)) {
                        val delayMs = (1_000L shl attempt).coerceAtMost(4_000L)
                        emit(AgentEvent.Status("Retrying transient provider error (attempt ${attempt + 1}/$retryLimit)"))
                        attempt++
                        kotlinx.coroutines.delay(delayMs)
                    } else {
                        emit(AgentEvent.Error("Execution $executionId failed: ${redactProviderError(message.ifBlank { failure.javaClass.simpleName })}"))
                        break
                    }
                }
            }
        }.flowOn(Dispatchers.IO)

    companion object { const val DEFAULT_TIMEOUT_MS = 180_000L }
}

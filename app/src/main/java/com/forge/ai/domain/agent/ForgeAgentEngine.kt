package com.forge.ai.domain.agent

import com.forge.ai.domain.cortex.*
import com.forge.ai.data.remote.KadoClient
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.domain.model.InferenceMessage
import com.forge.ai.domain.model.ToolExecutionLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed interface AgentEvent {
    data class ProviderChanged(val provider: String, val model: String) : AgentEvent
    data class Status(val text: String) : AgentEvent
    data class ContentDelta(val text: String) : AgentEvent
    data class FinalContent(val text: String) : AgentEvent
    data class ToolStarted(val log: ToolExecutionLog, val persisted: kotlinx.coroutines.CompletableDeferred<Boolean>? = null) : AgentEvent
    data class ToolFinished(val log: ToolExecutionLog) : AgentEvent
    data class Error(val message: String) : AgentEvent
}

class ForgeAgentEngine(
    private val kadoClient: KadoClient,
    private val scheduler: UnifiedExecutionRuntime
) {

    fun runAssistant(
        history: List<ChatMessage>,
        settings: ForgeSettings,
        budget: ReasoningBudget? = null, diagnostics: CortexDiagnostics? = null
    ): Flow<AgentEvent> = scheduler.run("chat", UnifiedExecutionRuntime.DEFAULT_TIMEOUT_MS) { flow {
        val basePrompt = settings.systemPrompt.ifBlank { ForgeSettings.DEFAULT_ASSISTANT_PROMPT }
        val messages = buildInferenceHistory(
            history = history,
            systemPrompt = basePrompt
        )

        var reportedModel: String? = null
        var responseModel = ""
        var hasContent = false
        try {
            budget?.check(messages, null)
            kadoClient.streamChat(messages, settings.temperature.toDouble(), budget?.output ?: 2048, diagnostics, onModel = { responseModel = it })
                .batchText()
                .collect { chunk ->
                    if (reportedModel != responseModel) {
                        emit(AgentEvent.ProviderChanged("Kado", responseModel))
                        reportedModel = responseModel
                    }
                    hasContent = true
                    emit(AgentEvent.ContentDelta(chunk))
                }
            if (reportedModel != responseModel) emit(AgentEvent.ProviderChanged("Kado", responseModel))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            emit(AgentEvent.Error(KadoClient.failureMessage(failure) +
                if (hasContent) " Partial response retained." else ""))
        }
    } }

    private fun buildInferenceHistory(
        history: List<ChatMessage>,
        systemPrompt: String
    ): List<InferenceMessage> {
        val list = mutableListOf(InferenceMessage(role = "system", content = systemPrompt))
        history
            .filter { !it.isError && (it.content.isNotBlank() || it.imageDataUris.isNotEmpty()) }
            .takeLast(18)
            .let { messages ->
                val budget = 36_000
                val selected = ArrayDeque<ChatMessage>()
                var size = 0
                for (msg in messages.asReversed()) {
                    val messageSize = msg.content.length + msg.imageDataUris.sumOf { it.length / 5 }
                    if (selected.isNotEmpty() && size + messageSize > budget) break
                    selected.addFirst(msg)
                    size += messageSize
                }
                selected.toList()
            }
            .forEach { msg ->
                val roleStr = when (msg.role) {
                    MessageRole.USER -> "user"
                    MessageRole.ASSISTANT -> "assistant"
                    MessageRole.SYSTEM -> "system"
                }
                list.add(
                    InferenceMessage(
                        role = roleStr,
                        content = msg.content,
                        imageDataUris = if (msg.role == MessageRole.USER) msg.imageDataUris else emptyList()
                    )
                )
            }
        return list
    }
}

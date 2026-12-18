package com.forge.ai.domain.agent

import com.forge.ai.data.remote.NvidiaNimClient
import com.forge.ai.domain.model.BrainMode
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.domain.model.NimMessage
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.domain.tools.ToolRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.UUID

sealed interface AgentEvent {
    data class Status(val text: String) : AgentEvent
    data class ModelSwitched(val modelId: String) : AgentEvent
    data class ContentDelta(val text: String) : AgentEvent
    data class FinalContent(val text: String) : AgentEvent
    data class ToolStarted(val log: ToolExecutionLog) : AgentEvent
    data class ToolFinished(val log: ToolExecutionLog) : AgentEvent
    data class Error(val message: String) : AgentEvent
}

class ForgeAgentEngine(
    private val nimClient: NvidiaNimClient,
    private val toolRegistry: ToolRegistry
) {

    fun runAssistant(
        history: List<ChatMessage>,
        settings: ForgeSettings
    ): Flow<AgentEvent> = flow {
        val basePrompt = settings.systemPrompt.ifBlank { ForgeSettings.DEFAULT_ASSISTANT_PROMPT }
        val nimMessages = buildNimHistory(
            history = history,
            systemPrompt = basePrompt
        )

        val hasFailover = settings.autoFailoverEnabled &&
            settings.failoverApiKey.isNotBlank() &&
            settings.failoverBaseUrl.isNotBlank() &&
            settings.failoverModel.isNotBlank()

        var emittedAnyToken = false
        val primaryResult = runCatching {
            nimClient.streamChat(
                apiKey = settings.apiKey,
                baseUrl = settings.baseUrl,
                model = settings.selectedModel,
                messages = nimMessages,
                temperature = settings.temperature.toDouble()
            ).collect { chunk ->
                emittedAnyToken = true
                emit(AgentEvent.ContentDelta(chunk))
            }
        }

        primaryResult.onFailure { primaryErr ->
            if (primaryErr is CancellationException) throw primaryErr
            if (!emittedAnyToken && hasFailover) {
                emit(AgentEvent.Status("Switching to backup provider..."))
                emit(AgentEvent.ModelSwitched(settings.failoverModel))
                runCatching {
                    nimClient.streamChat(
                        apiKey = settings.failoverApiKey,
                        baseUrl = settings.failoverBaseUrl,
                        model = settings.failoverModel,
                        messages = nimMessages,
                        temperature = settings.temperature.toDouble()
                    ).collect { chunk ->
                        emit(AgentEvent.ContentDelta(chunk))
                    }
                }.onFailure { backupErr ->
                    if (backupErr is CancellationException) throw backupErr
                    val raw = backupErr.message ?: primaryErr.message ?: "Provider streaming failed"
                    emit(AgentEvent.Error(NvidiaNimClient.sanitizeProviderError(raw)))
                }
            } else {
                emit(AgentEvent.Error(NvidiaNimClient.sanitizeProviderError(primaryErr.message ?: "Unknown streaming error")))
            }
        }
    }

    fun runAgent(
        history: List<ChatMessage>,
        settings: ForgeSettings
    ): Flow<AgentEvent> = flow {
        val prompt = when (settings.brainMode) {
            BrainMode.DEEP_RESEARCH -> ForgeSettings.DEEP_RESEARCH_PROMPT
            else -> ForgeSettings.DEFAULT_AGENT_PROMPT
        }
        val nimMessages = buildNimHistory(
            history = history,
            systemPrompt = prompt
        ).toMutableList()

        val toolDefs = if (settings.toolsAccess == "Off") emptyList() else toolRegistry.definitions()

        val hasFailover = settings.autoFailoverEnabled &&
            settings.failoverApiKey.isNotBlank() &&
            settings.failoverBaseUrl.isNotBlank() &&
            settings.failoverModel.isNotBlank()
        var usingFailover = false

        runCatching {
            for (step in 1..settings.maxAgentSteps) {
                emit(AgentEvent.Status(if (step == 1) "1. Planning structure" else "2. Building HTML/CSS/JS"))
                val activeKey = if (usingFailover) settings.failoverApiKey else settings.apiKey
                val activeUrl = if (usingFailover) settings.failoverBaseUrl else settings.baseUrl
                val activeModel = if (usingFailover) settings.failoverModel else settings.selectedModel

                if (step == 1) {
                    emit(AgentEvent.Status("2. Building HTML/CSS/JS"))
                }

                val assistantMsg = try {
                    chatCompleteWithTokenFallback(
                        apiKey = activeKey,
                        baseUrl = activeUrl,
                        model = activeModel,
                        messages = nimMessages,
                        tools = toolDefs,
                        temperature = settings.temperature.toDouble().coerceAtMost(0.5)
                    )
                } catch (primaryErr: Throwable) {
                    if (primaryErr is CancellationException) throw primaryErr
                    if (!usingFailover && hasFailover) {
                        usingFailover = true
                        emit(AgentEvent.Status("Switching to backup provider..."))
                        emit(AgentEvent.ModelSwitched(settings.failoverModel))
                        chatCompleteWithTokenFallback(
                            apiKey = settings.failoverApiKey,
                            baseUrl = settings.failoverBaseUrl,
                            model = settings.failoverModel,
                            messages = nimMessages,
                            tools = toolDefs,
                            temperature = settings.temperature.toDouble().coerceAtMost(0.5)
                        )
                    } else {
                        throw primaryErr
                    }
                }

                val calls = assistantMsg.toolCalls.orEmpty()
                if (calls.isEmpty()) {
                    emit(AgentEvent.Status("3. Ready to preview"))
                    emit(AgentEvent.FinalContent(assistantMsg.content.orEmpty()))
                    return@flow
                }

                nimMessages.add(
                    NimMessage(
                        role = "assistant",
                        content = assistantMsg.content,
                        toolCalls = calls
                    )
                )

                val startLogs = calls.map { call ->
                    val log = ToolExecutionLog(
                        id = UUID.randomUUID().toString(),
                        toolName = call.function.name,
                        argumentsJson = call.function.arguments,
                        status = ToolStatus.RUNNING
                    )
                    emit(AgentEvent.ToolStarted(log))
                    call to log
                }

                val toolLabel = formatLiveToolStatus(calls.first().function.name)
                emit(AgentEvent.Status(toolLabel))

                val completed = coroutineScope {
                    startLogs.map { (call, startLog) ->
                        async {
                            val t0 = System.currentTimeMillis()
                            val result = toolRegistry.execute(
                                toolName = call.function.name,
                                argumentsJson = call.function.arguments
                            )
                            val elapsed = System.currentTimeMillis() - t0
                            val doneLog = startLog.copy(
                                output = result.output,
                                status = if (result.isError) ToolStatus.ERROR else ToolStatus.SUCCESS,
                                durationMs = elapsed
                            )
                            Triple(call, doneLog, result.output)
                        }
                    }.awaitAll()
                }

                completed.forEach { (call, doneLog, output) ->
                    emit(AgentEvent.ToolFinished(doneLog))
                    nimMessages.add(
                        NimMessage(
                            role = "tool",
                            toolCallId = call.id,
                            name = call.function.name,
                            content = output
                        )
                    )
                }
            }

            emit(
                AgentEvent.FinalContent(
                    "Reached max agent steps (${settings.maxAgentSteps}). " +
                        "Check the tool execution cards above for intermediate results."
                )
            )
        }.onFailure { err ->
            if (err is CancellationException) throw err
            emit(AgentEvent.Error(NvidiaNimClient.sanitizeProviderError(err.message ?: "Agent execution failed")))
        }
    }

    private suspend fun chatCompleteWithTokenFallback(
        apiKey: String,
        baseUrl: String,
        model: String,
        messages: List<NimMessage>,
        tools: List<com.forge.ai.domain.model.NimToolDefinition>?,
        temperature: Double
    ): NimMessage {
        return try {
            nimClient.chatComplete(
                apiKey = apiKey,
                baseUrl = baseUrl,
                model = model,
                messages = messages,
                tools = tools,
                temperature = temperature,
                maxTokens = 8192
            )
        } catch (err: Throwable) {
            if (err is CancellationException) throw err
            val msg = err.message.orEmpty()
            if (msg.contains("400") || msg.contains("max_tokens", ignoreCase = true)) {
                nimClient.chatComplete(
                    apiKey = apiKey,
                    baseUrl = baseUrl,
                    model = model,
                    messages = messages,
                    tools = tools,
                    temperature = temperature,
                    maxTokens = 4096
                )
            } else {
                throw err
            }
        }
    }

    private fun formatLiveToolStatus(toolName: String): String = when (toolName) {
        "web_search", "browser_search" -> "Searching web..."
        "browser_navigate" -> "Opening website..."
        "fetch_url", "browser_snapshot", "browser_click", "browser_type", "browser_scroll" -> "Reading page..."
        "browser_extract" -> "Extracting data..."
        "map_lookup", "map_route" -> "Checking map..."
        "use_skill" -> "Applying skill..."
        "manage_tasks" -> "Updating plan..."
        "run_utility" -> "Running tool..."
        "workspace_file_write", "workspace_file_read", "workspace_file_list", "workspace_file_delete" -> "Checking files..."
        else -> "Running tool..."
    }

    private fun buildNimHistory(
        history: List<ChatMessage>,
        systemPrompt: String
    ): List<NimMessage> {
        val list = mutableListOf(NimMessage(role = "system", content = systemPrompt))
        history
            .filter { !it.isError && (it.content.isNotBlank() || it.imageDataUris.isNotEmpty()) }
            .takeLast(18)
            .forEach { msg ->
                val roleStr = when (msg.role) {
                    MessageRole.USER -> "user"
                    MessageRole.ASSISTANT -> "assistant"
                    MessageRole.SYSTEM -> "system"
                }
                list.add(
                    NimMessage(
                        role = roleStr,
                        content = msg.content,
                        imageDataUris = if (msg.role == MessageRole.USER) msg.imageDataUris else emptyList()
                    )
                )
            }
        return list
    }
}

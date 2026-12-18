package com.forge.ai.domain.agent

import com.forge.ai.data.remote.McpClient
import com.forge.ai.data.remote.NvidiaNimClient
import com.forge.ai.data.remote.TermuxShellBridge
import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ForgeSettings
import com.forge.ai.domain.model.McpApprovalMode
import com.forge.ai.domain.model.McpPendingApproval
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.domain.model.McpToolSchema
import com.forge.ai.domain.model.MessageRole
import com.forge.ai.domain.model.NimFunctionSchema
import com.forge.ai.domain.model.NimMessage
import com.forge.ai.domain.model.NimToolDefinition
import com.forge.ai.domain.model.ToolExecutionLog
import com.forge.ai.domain.model.ToolStatus
import com.forge.ai.domain.tools.AgentTool
import com.forge.ai.domain.tools.ShellSafetyGuard
import com.forge.ai.domain.tools.ShellSafetyTier
import com.forge.ai.domain.tools.WebTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

class McpAgentLoop(
    private val nimClient: NvidiaNimClient,
    private val mcpClient: McpClient,
    private val cooldownTracker: ProviderCooldownTracker = ProviderCooldownTracker()
) {
    fun runWithMcpTools(
        history: List<ChatMessage>,
        settings: ForgeSettings,
        activeServers: List<McpServerConfig>,
        discoveredTools: Map<String, List<McpToolSchema>>,
        sessionIds: Map<String, String?>,
        tokenProvider: (McpServerConfig) -> String,
        onRequestApproval: suspend (McpPendingApproval) -> Boolean,
        localTools: List<AgentTool> = emptyList(),
        shellBridge: TermuxShellBridge? = null
    ): Flow<AgentEvent> = flow {
        val (mcpNimTools, toolLookup) = buildToolDefinitions(activeServers, discoveredTools, MAX_EXPOSED_TOOLS)
        val localLookup = localTools.associateBy { it.name }
        val localNimTools = localTools.map {
            NimToolDefinition(
                type = "function",
                function = NimFunctionSchema(name = it.name, description = it.description, parameters = it.parametersSchema)
            )
        }
        val shellToolDef = if (settings.shellBridgeEnabled && shellBridge != null) {
            listOf(
                NimToolDefinition(
                    type = "function",
                    function = NimFunctionSchema(
                        name = "run_shell",
                        description = "Run a shell command inside ~/forge-workspace/ on the connected Termux bridge.",
                        parameters = buildJsonObject {
                            put("type", "object")
                            putJsonObject("properties") {
                                putJsonObject("command") { put("type", "string") }
                                putJsonObject("timeout_sec") { put("type", "integer") }
                            }
                            put("required", buildJsonArray { add(JsonPrimitive("command")) })
                        }
                    )
                )
            )
        } else emptyList()

        val nimTools = (localNimTools + shellToolDef + mcpNimTools).take(MAX_EXPOSED_TOOLS)
        val allToolNames = nimTools.map { it.function.name }.toSet()
        if (nimTools.isEmpty()) {
            emitStandardStream(history, settings)
            return@flow
        }

        val effectiveSystemPrompt = if (localTools.isNotEmpty()) {
            settings.systemPrompt + "\n\nTool Use Rule: Do NOT call list_files or workspace tools for general chat or creation prompts (such as \"build a website\") unless the user attached a file, mentioned an existing workspace path, or explicitly asked to inspect files."
        } else {
            settings.systemPrompt
        }
        val nimMessages = buildHistory(history, effectiveSystemPrompt).toMutableList()
        val hasFailover = settings.autoFailoverEnabled &&
            settings.failoverApiKey.isNotBlank() &&
            settings.failoverBaseUrl.isNotBlank() &&
            settings.failoverModel.isNotBlank()
        var usingFailover = hasFailover &&
            cooldownTracker.isCoolingDown(settings.baseUrl, settings.selectedModel)
        var lastCallSignature: String? = null
        var consecutiveRepeatCount = 0

        for (round in 1..MAX_ROUNDS) {
            emit(AgentEvent.Status(if (round == 1) "Thinking…" else "Synthesizing results…"))
            val activeKey = if (usingFailover) settings.failoverApiKey else settings.apiKey
            val activeUrl = if (usingFailover) settings.failoverBaseUrl else settings.baseUrl
            val activeModel = if (usingFailover) settings.failoverModel else settings.selectedModel

            val assistantMsg = try {
                nimClient.chatComplete(
                    apiKey = activeKey,
                    baseUrl = activeUrl,
                    model = activeModel,
                    messages = nimMessages,
                    tools = nimTools,
                    temperature = settings.temperature.toDouble().coerceAtMost(0.5)
                )
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                val msg = err.message.orEmpty()
                cooldownTracker.recordFailureFromMessage(activeUrl, activeModel, msg)

                // If provider/model rejects function calling on round 1, gracefully fall back to standard stream
                if (round == 1 && isFunctionCallingUnsupportedError(msg)) {
                    emitStandardStream(history, settings)
                    return@flow
                }

                if (!usingFailover && hasFailover) {
                    usingFailover = true
                    emit(AgentEvent.Status("Switching to backup provider..."))
                    emit(AgentEvent.ModelSwitched(settings.failoverModel))
                    try {
                        nimClient.chatComplete(
                            apiKey = settings.failoverApiKey,
                            baseUrl = settings.failoverBaseUrl,
                            model = settings.failoverModel,
                            messages = nimMessages,
                            tools = nimTools,
                            temperature = settings.temperature.toDouble().coerceAtMost(0.5)
                        )
                    } catch (backupErr: Throwable) {
                        if (backupErr is CancellationException) throw backupErr
                        cooldownTracker.recordFailureFromMessage(settings.failoverBaseUrl, settings.failoverModel, backupErr.message)
                        emit(AgentEvent.Error(NvidiaNimClient.sanitizeProviderError(backupErr.message ?: "Provider error")))
                        return@flow
                    }
                } else {
                    emit(AgentEvent.Error(NvidiaNimClient.sanitizeProviderError(msg.ifBlank { "Provider error" })))
                    return@flow
                }
            }

            val rawCalls = assistantMsg.toolCalls.orEmpty()
            val calls = if (rawCalls.isNotEmpty()) {
                rawCalls
            } else {
                ToolCallJsonRescue.rescueToolCallsFromText(assistantMsg.content.orEmpty(), allToolNames)
            }
            if (calls.isEmpty()) {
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

            for (call in calls) {
                val entry = toolLookup[call.function.name]
                val localTool = localLookup[call.function.name]
                val isShell = call.function.name == "run_shell"
                val isWebTool = call.function.name == "web_search" || call.function.name == "fetch_url"
                val displayName = when {
                    isShell -> "Termux · run_shell"
                    isWebTool -> "Web · ${call.function.name}"
                    localTool != null -> "Workspace · ${localTool.name}"
                    entry != null -> "${entry.first.name} · ${entry.second.name}"
                    else -> call.function.name
                }
                val logId = UUID.randomUUID().toString()
                val callSignature = "${call.function.name}::${call.function.arguments.trim()}"
                if (callSignature == lastCallSignature) {
                    consecutiveRepeatCount++
                } else {
                    lastCallSignature = callSignature
                    consecutiveRepeatCount = 1
                }
                emit(AgentEvent.Status(humanRunningStatus(call.function.name, call.function.arguments)))
                emit(
                    AgentEvent.ToolStarted(
                        ToolExecutionLog(
                            id = logId,
                            toolName = displayName,
                            argumentsJson = call.function.arguments,
                            status = ToolStatus.RUNNING
                        )
                    )
                )

                val toolOutput: String
                val toolSuccess: Boolean
                val durationMs: Long

                if (consecutiveRepeatCount > 2) {
                    toolOutput = "Already called with same arguments; proceed with a different action or answer the user"
                    toolSuccess = false
                    durationMs = 1L
                } else if (isShell && settings.shellBridgeEnabled && shellBridge != null) {
                    val argsObj = parseArgsObject(call.function.arguments)
                    val cmd = argsObj["command"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val timeoutSec = argsObj["timeout_sec"]?.jsonPrimitive?.intOrNull ?: 30
                    val safety = ShellSafetyGuard.classify(cmd)
                    when (safety.tier) {
                        ShellSafetyTier.BLOCKED -> {
                            toolOutput = "Blocked: ${safety.reason}"
                            toolSuccess = false
                            durationMs = 1L
                        }
                        ShellSafetyTier.CONFIRM_REQUIRED -> {
                            val approved = onRequestApproval(
                                McpPendingApproval(
                                    serverName = "Termux Shell",
                                    toolName = "run_shell",
                                    argumentsJson = cmd
                                )
                            )
                            if (!approved) {
                                toolOutput = "Shell command denied by user."
                                toolSuccess = false
                                durationMs = 1L
                            } else {
                                val res = shellBridge.exec(settings.shellBridgeUrl, settings.shellBridgeToken, cmd, timeoutSec)
                                toolSuccess = res.ok
                                durationMs = res.durationMs
                                toolOutput = "exit=${res.exitCode}\nstdout:\n${res.stdout}\nstderr:\n${res.stderr}".trim()
                            }
                        }
                        ShellSafetyTier.SAFE_AUTO -> {
                            val res = shellBridge.exec(settings.shellBridgeUrl, settings.shellBridgeToken, cmd, timeoutSec)
                            toolSuccess = res.ok
                            durationMs = res.durationMs
                            toolOutput = "exit=${res.exitCode}\nstdout:\n${res.stdout}\nstderr:\n${res.stderr}".trim()
                        }
                    }
                } else if (localTool != null) {
                    val t0 = System.currentTimeMillis()
                    val argsObj = parseArgsObject(call.function.arguments)
                    val res = localTool.execute(argsObj)
                    durationMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    toolSuccess = !res.isError
                    toolOutput = res.output
                } else if (entry == null) {
                    toolOutput = "Error: Unknown tool '${call.function.name}'"
                    toolSuccess = false
                    durationMs = 1L
                } else {
                    val (server, schema) = entry
                    val needsApproval = server.approvalMode == McpApprovalMode.ASK_BEFORE_RUNNING || server.requiresAuth
                    val approved = if (needsApproval) {
                        onRequestApproval(
                            McpPendingApproval(
                                serverName = server.name,
                                toolName = schema.name,
                                argumentsJson = call.function.arguments
                            )
                        )
                    } else true

                    if (!approved) {
                        toolOutput = "Tool call denied by user."
                        toolSuccess = false
                        durationMs = 1L
                    } else {
                        val argsObj = parseArgsObject(call.function.arguments)
                        val res = mcpClient.callTool(
                            serverUrl = server.url,
                            bearerToken = tokenProvider(server),
                            sessionId = sessionIds[server.id],
                            toolName = schema.name,
                            arguments = argsObj
                        )
                        toolSuccess = res.ok
                        durationMs = res.durationMs
                        toolOutput = if (res.isToolError) {
                            "Tool returned error (please adjust arguments and retry if needed): ${res.outputText}"
                        } else {
                            res.outputText
                        }
                    }
                }

                emit(
                    AgentEvent.ToolFinished(
                        ToolExecutionLog(
                            id = logId,
                            toolName = displayName,
                            argumentsJson = call.function.arguments,
                            output = toolOutput.take(800),
                            status = if (toolSuccess) ToolStatus.SUCCESS else ToolStatus.ERROR,
                            durationMs = durationMs
                        )
                    )
                )

                nimMessages.add(
                    NimMessage(
                        role = "tool",
                        toolCallId = call.id,
                        name = call.function.name,
                        content = toolOutput
                    )
                )
            }
        }

        // Max rounds reached: ask model for final tool-free summary so user never gets a blank reply
        val activeKey = if (usingFailover) settings.failoverApiKey else settings.apiKey
        val activeUrl = if (usingFailover) settings.failoverBaseUrl else settings.baseUrl
        val activeModel = if (usingFailover) settings.failoverModel else settings.selectedModel
        nimMessages.add(
            NimMessage(
                role = "user",
                content = "Now summarize the findings and results from the tool outputs clearly."
            )
        )
        runCatching {
            val finalMsg = nimClient.chatComplete(
                apiKey = activeKey,
                baseUrl = activeUrl,
                model = activeModel,
                messages = nimMessages,
                tools = null,
                temperature = settings.temperature.toDouble()
            )
            val text = finalMsg.content?.trim().orEmpty()
                .ifEmpty { "Completed tool execution across $MAX_ROUNDS steps. Expand the tool log above for details." }
            emit(AgentEvent.FinalContent(text))
        }.onFailure { err ->
            if (err is CancellationException) throw err
            emit(AgentEvent.Error(NvidiaNimClient.sanitizeProviderError(err.message ?: "Agent summary failed")))
        }
    }

    private suspend fun kotlinx.coroutines.flow.FlowCollector<AgentEvent>.emitStandardStream(
        history: List<ChatMessage>,
        settings: ForgeSettings
    ) {
        val nimMessages = buildHistory(history, settings.systemPrompt)
        val hasFailover = settings.autoFailoverEnabled &&
            settings.failoverApiKey.isNotBlank() &&
            settings.failoverBaseUrl.isNotBlank() &&
            settings.failoverModel.isNotBlank()
        var emitted = false
        runCatching {
            nimClient.streamChat(
                apiKey = settings.apiKey,
                baseUrl = settings.baseUrl,
                model = settings.selectedModel,
                messages = nimMessages,
                temperature = settings.temperature.toDouble()
            ).collect { chunk ->
                emitted = true
                emit(AgentEvent.ContentDelta(chunk))
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            if (!emitted && hasFailover) {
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
                    emit(AgentEvent.Error(NvidiaNimClient.sanitizeProviderError(backupErr.message ?: "Provider error")))
                }
            } else {
                emit(AgentEvent.Error(NvidiaNimClient.sanitizeProviderError(err.message ?: "Provider error")))
            }
        }
    }

    private fun buildHistory(history: List<ChatMessage>, systemPrompt: String): List<NimMessage> {
        val list = mutableListOf(NimMessage(role = "system", content = systemPrompt))
        history.forEach { msg ->
            when (msg.role) {
                MessageRole.USER -> list.add(
                    NimMessage(
                        role = "user",
                        content = msg.content,
                        imageDataUris = msg.imageDataUris
                    )
                )
                MessageRole.ASSISTANT -> if (msg.content.isNotBlank() && !msg.isError) {
                    list.add(NimMessage(role = "assistant", content = msg.content))
                }
                MessageRole.SYSTEM -> Unit
            }
        }
        return list
    }

    private fun humanRunningStatus(toolName: String, argumentsJson: String): String {
        val args = parseArgsObject(argumentsJson)
        return when (toolName) {
            "list_files" -> "Listing workspace files…"
            "unzip_archive" -> {
                val target = args["zip_path"]?.jsonPrimitive?.contentOrNull?.substringAfterLast('/')
                if (!target.isNullOrBlank()) "Extracting $target…" else "Extracting archive…"
            }
            "read_file" -> {
                val target = args["path"]?.jsonPrimitive?.contentOrNull?.substringAfterLast('/')
                if (!target.isNullOrBlank()) "Reading $target…" else "Reading file…"
            }
            "search_in_files" -> {
                val q = args["query"]?.jsonPrimitive?.contentOrNull?.take(24)
                if (!q.isNullOrBlank()) "Searching \"$q\"…" else "Searching files…"
            }
            "write_file" -> {
                val target = args["path"]?.jsonPrimitive?.contentOrNull?.substringAfterLast('/')
                if (!target.isNullOrBlank()) "Updating $target…" else "Writing file…"
            }
            "create_zip" -> "Creating archive…"
            "run_shell" -> "Running shell command…"
            "ask_wiki_question" -> {
                val repo = args["repoName"]?.jsonPrimitive?.contentOrNull
                if (!repo.isNullOrBlank()) "Querying DeepWiki · $repo…" else "Querying DeepWiki…"
            }
            "web_search" -> {
                val q = args["query"]?.jsonPrimitive?.contentOrNull?.take(24)
                if (!q.isNullOrBlank()) "Searching \"$q\"…" else "Searching web…"
            }
            "fetch_url" -> {
                val u = args["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val domain = WebTools.extractDomain(u)
                if (domain.isNotBlank() && domain != u) "Reading $domain…" else "Reading page…"
            }
            else -> "Running ${toolName.replace('_', ' ')}…"
        }
    }

    companion object {
        const val MAX_ROUNDS = 8
        const val MAX_EXPOSED_TOOLS = 20
        private val json = Json { ignoreUnknownKeys = true }

        fun buildToolDefinitions(
            activeServers: List<McpServerConfig>,
            discoveredTools: Map<String, List<McpToolSchema>>,
            maxTools: Int = MAX_EXPOSED_TOOLS
        ): Pair<List<NimToolDefinition>, Map<String, Pair<McpServerConfig, McpToolSchema>>> {
            val defs = mutableListOf<NimToolDefinition>()
            val lookup = mutableMapOf<String, Pair<McpServerConfig, McpToolSchema>>()

            for (server in activeServers.filter { it.enabled }) {
                val tools = discoveredTools[server.id].orEmpty()
                for (tool in tools) {
                    if (defs.size >= maxTools) break
                    val safeName = sanitizeFunctionName("mcp_${server.id}_${tool.name}")
                    defs.add(
                        NimToolDefinition(
                            type = "function",
                            function = NimFunctionSchema(
                                name = safeName,
                                description = "[${server.name}] ${tool.description}".take(512),
                                parameters = tool.inputSchemaJson
                            )
                        )
                    )
                    lookup[safeName] = server to tool
                }
                if (defs.size >= maxTools) break
            }
            return defs to lookup
        }

        private fun sanitizeFunctionName(raw: String): String =
            raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64)

        private fun parseArgsObject(rawJson: String): JsonObject =
            runCatching { json.parseToJsonElement(rawJson).jsonObject }
                .getOrDefault(buildJsonObject {})

        private fun isFunctionCallingUnsupportedError(msg: String): Boolean {
            val lower = msg.lowercase()
            return lower.contains("tool") && (lower.contains("not support") || lower.contains("400") || lower.contains("invalid"))
        }
    }
}

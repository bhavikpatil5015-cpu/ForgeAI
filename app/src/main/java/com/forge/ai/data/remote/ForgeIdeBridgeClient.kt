package com.forge.ai.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

data class ForgeIdeHealthResult(
    val ok: Boolean,
    val statusCode: Int,
    val latencyMs: Long,
    val label: String,
    val providersSummary: String = ""
)

data class ForgeIdeDagNode(
    val id: String,
    val title: String,
    val assignedAgent: String,
    val status: String,
    val retries: Int = 0
)

data class ForgeIdeDiff(
    val nodeId: String,
    val filePath: String,
    val unifiedDiff: String,
    val confidence: Double = 0.0,
    val decision: String? = null,
    val appliedCheckpointId: String? = null
)

data class ForgeIdeClarification(
    val requestId: String,
    val question: String,
    val options: List<String>
)

data class ForgeIdeState(
    val connected: Boolean = false,
    val connecting: Boolean = false,
    val phase: String = "IDLE",
    val activeProvider: String = "",
    val dagNodes: List<ForgeIdeDagNode> = emptyList(),
    val diffs: List<ForgeIdeDiff> = emptyList(),
    val clarification: ForgeIdeClarification? = null,
    val canRollback: Boolean = false,
    val verificationOutput: String = "",
    val verificationPassed: Boolean? = null,
    val verificationExitCode: Int? = null,
    val verificationDurationMs: Long? = null,
    val isVerifying: Boolean = false,
    val lastStatusMessage: String = "",
    val errorMessage: String? = null
)

sealed interface ForgeIdeServerEvent {
    data class PhaseChanged(val from: String, val to: String, val reason: String) : ForgeIdeServerEvent
    data class ProviderStatus(
        val providerName: String,
        val model: String,
        val statusCode: Int,
        val latencyMs: Long,
        val isFailover: Boolean
    ) : ForgeIdeServerEvent
    data class ContextRetrieved(val filesIndexed: Int, val chunksSelected: Int, val tokensUsed: Int) : ForgeIdeServerEvent
    data class DagCreated(val nodes: List<ForgeIdeDagNode>) : ForgeIdeServerEvent
    data class NodeUpdated(val node: ForgeIdeDagNode) : ForgeIdeServerEvent
    data class ClarificationRequired(val request: ForgeIdeClarification) : ForgeIdeServerEvent
    data class DiffProposed(val diff: ForgeIdeDiff) : ForgeIdeServerEvent
    data class DiffDecisionAck(val nodeId: String, val filePath: String, val decision: String) : ForgeIdeServerEvent
    data class DiffApplied(val nodeId: String, val filePath: String, val checkpointId: String, val canRollback: Boolean) : ForgeIdeServerEvent
    data class RollbackAck(val checkpointId: String, val restoredFiles: List<String>, val canRollback: Boolean) : ForgeIdeServerEvent
    data class VerificationOutput(
        val stream: String,
        val text: String,
        val done: Boolean,
        val exitCode: Int?,
        val durationMs: Long?,
        val passed: Boolean?
    ) : ForgeIdeServerEvent
    data class VerificationResult(val passed: Boolean, val exitCode: Int, val summary: String) : ForgeIdeServerEvent
    data class Error(val message: String) : ForgeIdeServerEvent
}

class ForgeIdeBridgeClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val _state = MutableStateFlow(ForgeIdeState())
    val state: StateFlow<ForgeIdeState> = _state.asStateFlow()

    private var webSocket: WebSocket? = null
    private var currentWsUrl: String? = null
    private val pendingOutgoing = mutableListOf<String>()

    suspend fun testBridge(baseUrl: String): ForgeIdeHealthResult = withContext(Dispatchers.IO) {
        val cleanUrl = baseUrl.trim().trimEnd('/').ifBlank { "http://127.0.0.1:8787" }
        val t0 = System.currentTimeMillis()
        try {
            val healthReq = Request.Builder().url("$cleanUrl/health").get().build()
            val (healthCode, healthBody) = httpClient.newCall(healthReq).execute().use { resp ->
                resp.code to (resp.body?.string().orEmpty())
            }
            val latencyMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)

            val providersBody = if (healthCode == 200) {
                runCatching {
                    val provReq = Request.Builder().url("$cleanUrl/providers/status").get().build()
                    httpClient.newCall(provReq).execute().use { resp ->
                        if (resp.isSuccessful) resp.body?.string() else null
                    }
                }.getOrNull()
            } else {
                null
            }

            parseHealthAndProviders(healthCode, healthBody, providersBody, latencyMs)
        } catch (e: Exception) {
            val latencyMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            ForgeIdeHealthResult(
                ok = false,
                statusCode = 0,
                latencyMs = latencyMs,
                label = "Offline • ${e.message?.take(60) ?: "Connection failed"}"
            )
        }
    }

    suspend fun fetchWorkspaceFiles(baseUrl: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = baseUrl.trim().trimEnd('/').ifBlank { "http://127.0.0.1:8787" }
            val req = Request.Builder().url("$cleanUrl/api/files").get().build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(body).jsonObject
                val filesArr = obj["files"]?.jsonArray ?: JsonArray(emptyList())
                filesArr.mapNotNull { it.jsonObject["filePath"]?.jsonPrimitive?.contentOrNull }
            }
        }
    }

    fun connectWebSocket(baseUrl: String) {
        val wsUrl = toWebSocketUrl(baseUrl)
        if (webSocket != null && currentWsUrl == wsUrl && (_state.value.connected || _state.value.connecting)) {
            return
        }
        webSocket?.close(1000, "Reconnecting")
        currentWsUrl = wsUrl
        _state.update { it.copy(connecting = true, errorMessage = null) }

        val request = Request.Builder().url(wsUrl).build()
        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _state.update { it.copy(connected = true, connecting = false, errorMessage = null) }
                val queued = synchronized(pendingOutgoing) {
                    val copy = pendingOutgoing.toList()
                    pendingOutgoing.clear()
                    copy
                }
                queued.forEach { webSocket.send(it) }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val event = parseServerEvent(text) ?: return
                applyEvent(event)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _state.update {
                    it.copy(
                        connected = false,
                        connecting = false,
                        errorMessage = if (code != 1000) "ForgeIDE Server Offline ($code)" else it.errorMessage
                    )
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                synchronized(pendingOutgoing) { pendingOutgoing.clear() }
                _state.update {
                    it.copy(
                        connected = false,
                        connecting = false,
                        errorMessage = "ForgeIDE Server Offline (${t.message ?: "unreachable"})"
                    )
                }
            }
        })
    }

    fun disconnectWebSocket() {
        webSocket?.close(1000, "Client disconnected")
        webSocket = null
        currentWsUrl = null
        _state.update { it.copy(connected = false, connecting = false) }
    }

    fun launchTask(
        baseUrl: String,
        prompt: String,
        apiKey: String = "",
        baseUrlOverride: String = "",
        modelId: String = ""
    ) {
        _state.update {
            it.copy(
                dagNodes = emptyList(),
                diffs = emptyList(),
                clarification = null,
                errorMessage = null,
                lastStatusMessage = "Launching task..."
            )
        }
        val payload = buildJsonObject {
            put("type", "run_task")
            put("prompt", prompt)
            put("tokenBudget", 3000)
            if (apiKey.isNotBlank()) put("apiKey", apiKey)
            if (baseUrlOverride.isNotBlank()) put("baseUrl", baseUrlOverride)
            if (modelId.isNotBlank()) put("model", modelId)
        }.toString()
        sendOrQueue(baseUrl, payload)
    }

    fun sendClarification(requestId: String, answer: String) {
        val payload = buildJsonObject {
            put("type", "clarification_response")
            put("requestId", requestId)
            put("answer", answer)
        }.toString()
        webSocket?.send(payload)
        _state.update { it.copy(clarification = null) }
    }

    fun sendDiffDecision(nodeId: String, filePath: String, decision: String) {
        val payload = buildJsonObject {
            put("type", "diff_decision")
            put("nodeId", nodeId)
            put("filePath", filePath)
            put("decision", decision)
        }.toString()
        webSocket?.send(payload)
    }

    fun sendRollback() {
        val payload = buildJsonObject { put("type", "rollback") }.toString()
        webSocket?.send(payload)
    }

    fun runVerification(baseUrl: String, preset: String = "auto") {
        _state.update {
            it.copy(
                isVerifying = true,
                verificationOutput = "",
                verificationPassed = null,
                verificationExitCode = null,
                verificationDurationMs = null
            )
        }
        val payload = buildJsonObject {
            put("type", "run_verification")
            put("preset", preset)
        }.toString()
        sendOrQueue(baseUrl, payload)
    }

    fun cancelVerification() {
        val payload = buildJsonObject { put("type", "cancel_verification") }.toString()
        webSocket?.send(payload)
    }

    fun cancelTask() {
        val payload = buildJsonObject { put("type", "cancel") }.toString()
        webSocket?.send(payload)
    }

    private fun sendOrQueue(baseUrl: String, payload: String) {
        val ws = webSocket
        if (ws != null && _state.value.connected) {
            ws.send(payload)
        } else {
            synchronized(pendingOutgoing) {
                pendingOutgoing.add(payload)
            }
            connectWebSocket(baseUrl)
        }
    }

    private fun applyEvent(event: ForgeIdeServerEvent) {
        _state.update { cur ->
            when (event) {
                is ForgeIdeServerEvent.PhaseChanged -> cur.copy(
                    phase = event.to,
                    lastStatusMessage = "${event.from} -> ${event.to}: ${event.reason}",
                    errorMessage = if (event.to == "FAILED") event.reason else cur.errorMessage
                )
                is ForgeIdeServerEvent.ProviderStatus -> cur.copy(
                    activeProvider = buildString {
                        append(event.providerName)
                        if (event.isFailover) append(" [FAILOVER]")
                        append(" • ${event.latencyMs}ms")
                    }
                )
                is ForgeIdeServerEvent.ContextRetrieved -> cur.copy(
                    lastStatusMessage = "Indexed ${event.filesIndexed} files · ${event.chunksSelected} chunks (${event.tokensUsed} tok)"
                )
                is ForgeIdeServerEvent.DagCreated -> cur.copy(dagNodes = event.nodes)
                is ForgeIdeServerEvent.NodeUpdated -> {
                    val updated = cur.dagNodes.map { if (it.id == event.node.id) event.node else it }
                    cur.copy(dagNodes = updated)
                }
                is ForgeIdeServerEvent.ClarificationRequired -> cur.copy(clarification = event.request)
                is ForgeIdeServerEvent.DiffProposed -> cur.copy(diffs = listOf(event.diff) + cur.diffs)
                is ForgeIdeServerEvent.DiffDecisionAck -> cur.copy(
                    diffs = cur.diffs.map {
                        if (it.nodeId == event.nodeId && it.filePath == event.filePath) {
                            it.copy(decision = event.decision)
                        } else it
                    }
                )
                is ForgeIdeServerEvent.DiffApplied -> cur.copy(
                    canRollback = event.canRollback,
                    diffs = cur.diffs.map {
                        if (it.nodeId == event.nodeId && it.filePath == event.filePath) {
                            it.copy(decision = "approve", appliedCheckpointId = event.checkpointId)
                        } else it
                    },
                    lastStatusMessage = "Applied ${event.filePath} (${event.checkpointId})"
                )
                is ForgeIdeServerEvent.RollbackAck -> cur.copy(
                    canRollback = event.canRollback,
                    lastStatusMessage = "Rolled back ${event.restoredFiles.joinToString(", ")}"
                )
                is ForgeIdeServerEvent.VerificationOutput -> cur.copy(
                    verificationOutput = (cur.verificationOutput + event.text).takeLast(24_000),
                    isVerifying = !event.done,
                    verificationExitCode = event.exitCode ?: cur.verificationExitCode,
                    verificationDurationMs = event.durationMs ?: cur.verificationDurationMs,
                    verificationPassed = event.passed ?: cur.verificationPassed
                )
                is ForgeIdeServerEvent.VerificationResult -> cur.copy(
                    verificationPassed = event.passed,
                    verificationExitCode = event.exitCode,
                    lastStatusMessage = event.summary
                )
                is ForgeIdeServerEvent.Error -> cur.copy(errorMessage = event.message)
            }
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun toWebSocketUrl(baseUrl: String): String {
            val clean = baseUrl.trim().trimEnd('/').ifBlank { "http://127.0.0.1:8787" }
            val wsBase = when {
                clean.startsWith("https://") -> "wss://" + clean.removePrefix("https://")
                clean.startsWith("http://") -> "ws://" + clean.removePrefix("http://")
                clean.startsWith("ws://") || clean.startsWith("wss://") -> clean
                else -> "ws://$clean"
            }
            return if (wsBase.endsWith("/ws/ide")) wsBase else "$wsBase/ws/ide"
        }

        fun parseHealthAndProviders(
            healthCode: Int,
            healthBody: String,
            providersBody: String?,
            latencyMs: Long
        ): ForgeIdeHealthResult {
            if (healthCode != 200) {
                return ForgeIdeHealthResult(
                    ok = false,
                    statusCode = healthCode,
                    latencyMs = latencyMs,
                    label = "Failed • HTTP $healthCode • ${latencyMs} ms"
                )
            }
            val healthStatus = runCatching {
                json.parseToJsonElement(healthBody).jsonObject["status"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            if (healthStatus != "ok") {
                return ForgeIdeHealthResult(
                    ok = false,
                    statusCode = healthCode,
                    latencyMs = latencyMs,
                    label = "Unexpected health payload • ${latencyMs} ms"
                )
            }

            val providersSummary = if (!providersBody.isNullOrBlank()) {
                runCatching {
                    val arr = json.parseToJsonElement(providersBody).jsonObject["providers"]?.jsonArray
                        ?: JsonArray(emptyList())
                    val configured = arr.mapNotNull { el ->
                        val obj = el.jsonObject
                        val isConf = obj["configured"]?.jsonPrimitive?.booleanOrNull == true
                        if (!isConf) return@mapNotNull null
                        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "Provider"
                        val model = obj["model"]?.jsonPrimitive?.contentOrNull?.substringAfterLast('/') ?: ""
                        if (model.isNotEmpty()) "$name ($model)" else name
                    }
                    if (configured.isEmpty()) "No API keys configured on ForgeIDE"
                    else "Active: ${configured.joinToString(", ")}"
                }.getOrDefault("")
            } else ""

            return ForgeIdeHealthResult(
                ok = true,
                statusCode = 200,
                latencyMs = latencyMs,
                label = "Connected • 200 • $latencyMs ms",
                providersSummary = providersSummary
            )
        }

        fun parseServerEvent(jsonText: String): ForgeIdeServerEvent? {
            return runCatching {
                val obj = json.parseToJsonElement(jsonText).jsonObject
                when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                    "phase_changed" -> ForgeIdeServerEvent.PhaseChanged(
                        from = obj.str("from"),
                        to = obj.str("to"),
                        reason = obj.str("reason")
                    )
                    "provider_status" -> ForgeIdeServerEvent.ProviderStatus(
                        providerName = obj.str("providerName"),
                        model = obj.str("model"),
                        statusCode = obj["statusCode"]?.jsonPrimitive?.intOrNull ?: 0,
                        latencyMs = obj["latencyMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                        isFailover = obj["isFailover"]?.jsonPrimitive?.booleanOrNull == true
                    )
                    "context_retrieved" -> ForgeIdeServerEvent.ContextRetrieved(
                        filesIndexed = obj["filesIndexed"]?.jsonPrimitive?.intOrNull ?: 0,
                        chunksSelected = obj["chunksSelected"]?.jsonPrimitive?.intOrNull ?: 0,
                        tokensUsed = obj["tokensUsed"]?.jsonPrimitive?.intOrNull ?: 0
                    )
                    "dag_created" -> {
                        val nodes = obj["dag"]?.jsonObject?.get("nodes")?.jsonArray?.map {
                            parseDagNode(it.jsonObject)
                        } ?: emptyList()
                        ForgeIdeServerEvent.DagCreated(nodes)
                    }
                    "node_updated" -> {
                        val nodeObj = obj["node"]?.jsonObject ?: return@runCatching null
                        ForgeIdeServerEvent.NodeUpdated(parseDagNode(nodeObj))
                    }
                    "clarification_required" -> {
                        val req = obj["request"]?.jsonObject ?: return@runCatching null
                        val options = req["options"]?.jsonArray?.mapNotNull {
                            it.jsonPrimitive.contentOrNull
                        } ?: emptyList()
                        ForgeIdeServerEvent.ClarificationRequired(
                            ForgeIdeClarification(
                                requestId = req.str("requestId"),
                                question = req.str("question"),
                                options = options
                            )
                        )
                    }
                    "diff_proposed" -> {
                        val d = obj["diff"]?.jsonObject ?: return@runCatching null
                        ForgeIdeServerEvent.DiffProposed(
                            ForgeIdeDiff(
                                nodeId = d.str("nodeId"),
                                filePath = d.str("filePath"),
                                unifiedDiff = d.str("unifiedDiff"),
                                confidence = d["confidence"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                            )
                        )
                    }
                    "diff_decision_ack" -> ForgeIdeServerEvent.DiffDecisionAck(
                        nodeId = obj.str("nodeId"),
                        filePath = obj.str("filePath"),
                        decision = obj.str("decision")
                    )
                    "diff_applied" -> ForgeIdeServerEvent.DiffApplied(
                        nodeId = obj.str("nodeId"),
                        filePath = obj.str("filePath"),
                        checkpointId = obj.str("checkpointId"),
                        canRollback = obj["canRollback"]?.jsonPrimitive?.booleanOrNull == true
                    )
                    "rollback_ack" -> ForgeIdeServerEvent.RollbackAck(
                        checkpointId = obj.str("checkpointId"),
                        restoredFiles = obj["restoredFiles"]?.jsonArray?.mapNotNull {
                            it.jsonPrimitive.contentOrNull
                        } ?: emptyList(),
                        canRollback = obj["canRollback"]?.jsonPrimitive?.booleanOrNull == true
                    )
                    "verification_output" -> ForgeIdeServerEvent.VerificationOutput(
                        stream = obj.str("stream"),
                        text = obj.str("text"),
                        done = obj["done"]?.jsonPrimitive?.booleanOrNull == true,
                        exitCode = obj["exitCode"]?.jsonPrimitive?.intOrNull,
                        durationMs = obj["durationMs"]?.jsonPrimitive?.longOrNull,
                        passed = obj["passed"]?.jsonPrimitive?.booleanOrNull
                    )
                    "verification_result" -> {
                        val r = obj["report"]?.jsonObject ?: return@runCatching null
                        ForgeIdeServerEvent.VerificationResult(
                            passed = r["passed"]?.jsonPrimitive?.booleanOrNull == true,
                            exitCode = r["exitCode"]?.jsonPrimitive?.intOrNull ?: 1,
                            summary = r.str("summary")
                        )
                    }
                    "error" -> ForgeIdeServerEvent.Error(obj.str("message"))
                    else -> null
                }
            }.getOrNull()
        }

        private fun parseDagNode(obj: JsonObject) = ForgeIdeDagNode(
            id = obj.str("id"),
            title = obj.str("title"),
            assignedAgent = obj.str("assignedAgent"),
            status = obj.str("status"),
            retries = obj["retries"]?.jsonPrimitive?.intOrNull ?: 0
        )

        private fun JsonObject.str(key: String): String =
            this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
    }
}

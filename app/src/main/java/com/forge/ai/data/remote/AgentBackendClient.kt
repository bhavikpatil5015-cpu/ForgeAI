package com.forge.ai.data.remote

import com.forge.ai.domain.model.ChatMessage
import com.forge.ai.domain.model.ForgeMode
import com.forge.ai.domain.model.MessageRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

sealed interface BackendSseEvent {
    data class Mode(val mode: ForgeMode) : BackendSseEvent
    data class Status(val label: String) : BackendSseEvent
    data class Step(val title: String, val status: String) : BackendSseEvent
    data class Token(val text: String) : BackendSseEvent
    data class Done(val sources: List<String>) : BackendSseEvent
    data class Error(val message: String) : BackendSseEvent
}

@Serializable
private data class BackendHistoryItem(val role: String, val content: String)

@Serializable
private data class BackendStreamPayload(
    val message: String,
    val history: List<BackendHistoryItem>,
    val model_id: String? = null,
    val base_url: String? = null,
    val api_key: String? = null
)

class AgentBackendClient(
    private val httpClient: OkHttpClient = NvidiaNimClient.defaultClient()
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun checkHealth(backendUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = backendUrl.trim().trimEnd('/')
            require(clean.startsWith("http://") || clean.startsWith("https://")) {
                "Backend URL must start with http:// or https://"
            }
            val req = Request.Builder().url("$clean/health").get().build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $raw")
                val obj = json.parseToJsonElement(raw) as? JsonObject
                val status = obj?.get("status")?.jsonPrimitive?.contentOrNull ?: "unknown"
                val mode = obj?.get("sandbox_mode")?.jsonPrimitive?.contentOrNull ?: "?"
                val detail = obj?.get("sandbox_detail")?.jsonPrimitive?.contentOrNull ?: ""
                "Backend $status ($mode) — $detail"
            }
        }
    }

    fun streamChat(
        backendUrl: String,
        message: String,
        history: List<ChatMessage>,
        modelId: String?,
        baseUrl: String?,
        apiKey: String?
    ): Flow<BackendSseEvent> = flow {
        val clean = backendUrl.trim().trimEnd('/')
        val historyItems = history
            .filter { !it.isError && it.content.isNotBlank() }
            .takeLast(12)
            .map {
                BackendHistoryItem(
                    role = if (it.role == MessageRole.USER) "user" else "assistant",
                    content = it.content
                )
            }

        val payload = BackendStreamPayload(
            message = message,
            history = historyItems,
            model_id = modelId?.takeIf { it.isNotBlank() },
            base_url = baseUrl?.takeIf { it.isNotBlank() },
            api_key = apiKey?.takeIf { it.isNotBlank() }
        )

        val req = Request.Builder()
            .url("$clean/v1/chat/stream")
            .header("Accept", "text/event-stream")
            .post(json.encodeToString(payload).toRequestBody(jsonMedia))
            .build()

        val call = httpClient.newCall(req)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    emit(BackendSseEvent.Error("Backend HTTP ${resp.code}: ${err.take(200)}"))
                    return@flow
                }
                val source = resp.body?.source() ?: run {
                    emit(BackendSseEvent.Error("Empty response from Agent Backend"))
                    return@flow
                }

                while (currentCoroutineContext().isActive && !source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue

                    val obj = runCatching { json.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: continue
                    val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: continue
                    when (type) {
                        "mode" -> {
                            val m = obj["mode"]?.jsonPrimitive?.contentOrNull
                            emit(BackendSseEvent.Mode(if (m == "agent") ForgeMode.AGENT else ForgeMode.ASSISTANT))
                        }
                        "status" -> {
                            val label = obj["label"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (label.isNotEmpty()) emit(BackendSseEvent.Status(label))
                        }
                        "step" -> {
                            val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "tool"
                            val st = obj["status"]?.jsonPrimitive?.contentOrNull ?: "running"
                            emit(BackendSseEvent.Step(title, st))
                        }
                        "token" -> {
                            val txt = obj["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (txt.isNotEmpty()) emit(BackendSseEvent.Token(txt))
                        }
                        "done" -> {
                            emit(BackendSseEvent.Done(emptyList()))
                            return@flow
                        }
                        "error" -> {
                            val msg = obj["message"]?.jsonPrimitive?.contentOrNull ?: "Backend error"
                            emit(BackendSseEvent.Error(msg))
                            return@flow
                        }
                    }
                }
            }
        } catch (e: Exception) {
            emit(BackendSseEvent.Error("Backend connection failed: ${e.message}"))
        } finally {
            call.cancel()
        }
    }.flowOn(Dispatchers.IO)
}

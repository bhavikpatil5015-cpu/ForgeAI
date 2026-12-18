package com.forge.ai.data.remote

import com.forge.ai.domain.model.NimApiError
import com.forge.ai.domain.model.NimChatRequest
import com.forge.ai.domain.model.NimChatResponse
import com.forge.ai.domain.model.NimMessage
import com.forge.ai.domain.model.NimModelsListResponse
import com.forge.ai.domain.model.NimToolDefinition
import com.forge.ai.domain.model.NvidiaModelPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

data class ConnectionTestResult(
    val isSuccess: Boolean,
    val statusCode: Int?,
    val latencyMs: Long,
    val label: String
)

class NvidiaNimClient(
    private val httpClient: OkHttpClient = defaultClient()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    internal fun encodeChatRequestJson(payload: NimChatRequest): String {
        if (payload.messages.none { it.imageDataUris.isNotEmpty() }) {
            return json.encodeToString(payload)
        }
        val root = json.encodeToJsonElement(payload).jsonObject.toMutableMap()
        val rawMessages = root["messages"]?.jsonArray ?: return json.encodeToString(payload)
        val updatedMessages = buildJsonArray {
            rawMessages.forEachIndexed { idx, el ->
                val msg = payload.messages.getOrNull(idx)
                if (msg == null || msg.imageDataUris.isEmpty()) {
                    add(el)
                } else {
                    val obj = el.jsonObject.toMutableMap()
                    val text = msg.content.orEmpty().ifBlank { "Describe or analyze this image." }
                    obj["content"] = buildJsonArray {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", text)
                        })
                        msg.imageDataUris.forEach { dataUri ->
                            add(buildJsonObject {
                                put("type", "image_url")
                                putJsonObject("image_url") {
                                    put("url", dataUri)
                                }
                            })
                        }
                    }
                    add(JsonObject(obj))
                }
            }
        }
        root["messages"] = updatedMessages
        return json.encodeToString(JsonObject(root))
    }

    fun streamChat(
        apiKey: String,
        baseUrl: String,
        model: String,
        messages: List<NimMessage>,
        temperature: Double = 0.4,
        maxTokens: Int = 2048
    ): Flow<String> = flow {
        require(apiKey.isNotBlank()) {
            "NVIDIA API key is missing. Open Settings to add your nvapi-... key."
        }

        val payload = NimChatRequest(
            model = model,
            messages = messages,
            temperature = temperature,
            maxTokens = maxTokens,
            stream = true
        )

        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "text/event-stream")
            .post(encodeChatRequestJson(payload).toRequestBody(jsonMediaType))
            .build()

        val call = httpClient.newCall(request)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val errBody = response.body?.string().orEmpty()
                    throw IOException(formatHttpError(response.code, errBody))
                }

                val source = response.body?.source() ?: throw IOException("Empty response body from NVIDIA NIM.")
                var inReasoning = false

                while (currentCoroutineContext().isActive && !source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (data == "[DONE]") break

                    val chunk = runCatching {
                        json.decodeFromString<NimChatResponse>(data)
                    }.getOrNull() ?: continue

                    chunk.error?.message?.let { throw IOException("NVIDIA NIM error: $it") }

                    val delta = chunk.choices.firstOrNull()?.delta ?: continue
                    val reasoning = delta.reasoningContent
                    if (!reasoning.isNullOrEmpty()) {
                        if (!inReasoning) {
                            inReasoning = true
                            emit("<think>\n")
                        }
                        emit(reasoning)
                    }

                    val content = delta.content
                    if (!content.isNullOrEmpty()) {
                        if (inReasoning) {
                            inReasoning = false
                            emit("\n</think>\n\n")
                        }
                        emit(content)
                    }
                }
                if (inReasoning) {
                    emit("\n</think>\n")
                }
            }
        } finally {
            call.cancel()
        }
    }.flowOn(Dispatchers.IO)

    suspend fun chatComplete(
        apiKey: String,
        baseUrl: String,
        model: String,
        messages: List<NimMessage>,
        tools: List<NimToolDefinition>? = null,
        temperature: Double = 0.3,
        maxTokens: Int = 2048
    ): NimMessage = withContext(Dispatchers.IO) {
        require(apiKey.isNotBlank()) {
            "NVIDIA API key is missing. Open Settings to add your nvapi-... key."
        }

        val payload = NimChatRequest(
            model = model,
            messages = messages,
            temperature = temperature,
            maxTokens = maxTokens,
            stream = false,
            tools = tools?.takeIf { it.isNotEmpty() },
            toolChoice = if (!tools.isNullOrEmpty()) "auto" else null
        )

        val request = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/chat/completions")
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "application/json")
            .post(encodeChatRequestJson(payload).toRequestBody(jsonMediaType))
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(formatHttpError(response.code, rawBody))
            }

            val parsed = json.decodeFromString<NimChatResponse>(rawBody)
            parsed.error?.message?.let { throw IOException("NVIDIA NIM error: $it") }

            parsed.choices.firstOrNull()?.message
                ?: throw IOException("NVIDIA NIM returned no choices.")
        }
    }

    suspend fun fetchLiveModels(
        apiKey: String,
        baseUrl: String
    ): Result<List<NvidiaModelPreset>> = withContext(Dispatchers.IO) {
        runCatching {
            val reqBuilder = Request.Builder()
                .url("${baseUrl.trimEnd('/')}/models")
                .header("Accept", "application/json")
            if (apiKey.isNotBlank()) {
                reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException(formatHttpError(response.code, raw))
                }
                val parsed = json.decodeFromString<NimModelsListResponse>(raw)
                val excluded = listOf(
                    "embed", "guard", "safety", "retriever",
                    "clip", "detector", "translate", "calibration", "pii"
                )
                parsed.data
                    .filter { model ->
                        model.id !in com.forge.ai.domain.model.NvidiaModelCatalog.retiredModels &&
                            excluded.none { kw -> model.id.lowercase().contains(kw) }
                    }
                    .map { model ->
                        val shortName = model.id.substringAfterLast("/")
                            .replace("-", " ")
                            .replaceFirstChar { it.uppercase() }
                        val owner = model.ownedBy ?: model.id.substringBefore("/", "nvidia")
                        val badge = buildString {
                            append(owner)
                            if (model.supportsTools == true) append(" • Tools")
                        }
                        NvidiaModelPreset(
                            id = model.id,
                            displayName = shortName,
                            badge = badge,
                            supportsTools = model.supportsTools ?: true
                        )
                    }
                    .sortedWith(
                        compareByDescending<NvidiaModelPreset> { it.badge.contains("Tools") }
                            .thenBy { it.id }
                    )
            }
        }
    }

    suspend fun testConnectionDetailed(
        apiKey: String,
        baseUrl: String,
        model: String
    ): ConnectionTestResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        val cleanUrl = baseUrl.trim().trimEnd('/')
        val cleanModel = model.trim()

        if (cleanKey.isEmpty()) {
            return@withContext ConnectionTestResult(
                isSuccess = false,
                statusCode = null,
                latencyMs = 0L,
                label = "Failed • Missing API key"
            )
        }
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return@withContext ConnectionTestResult(
                isSuccess = false,
                statusCode = null,
                latencyMs = 0L,
                label = "Failed • Invalid Base URL"
            )
        }

        val payload = NimChatRequest(
            model = cleanModel,
            messages = listOf(NimMessage(role = "user", content = "hi")),
            temperature = 0.0,
            maxTokens = 5,
            stream = false
        )

        val request = Request.Builder()
            .url("$cleanUrl/chat/completions")
            .header("Authorization", "Bearer $cleanKey")
            .header("Accept", "application/json")
            .post(encodeChatRequestJson(payload).toRequestBody(jsonMediaType))
            .build()

        val testClient = httpClient.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()

        val startMs = System.currentTimeMillis()
        try {
            testClient.newCall(request).execute().use { response ->
                val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val rawBody = response.body?.string().orEmpty()
                parseConnectionResponse(response.code, rawBody, latency, cleanUrl, cleanModel)
            }
        } catch (t: Throwable) {
            val latency = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            formatConnectionException(t, latency)
        }
    }

    fun parseConnectionResponse(
        statusCode: Int,
        rawBody: String,
        latencyMs: Long,
        baseUrl: String = "",
        model: String = ""
    ): ConnectionTestResult {
        if (statusCode in 200..299) {
            return ConnectionTestResult(
                isSuccess = true,
                statusCode = statusCode,
                latencyMs = latencyMs,
                label = "Connected • $statusCode • $latencyMs ms"
            )
        }
        val isOpenRouterFree = statusCode == 429 &&
            (baseUrl.contains("openrouter.ai", ignoreCase = true) || model.endsWith(":free", ignoreCase = true))
        val shortMsg = if (isOpenRouterFree) {
            "Rate limited — try openrouter/free or rely on NVIDIA NIM backup"
        } else {
            extractShortError(statusCode, rawBody)
        }
        return ConnectionTestResult(
            isSuccess = false,
            statusCode = statusCode,
            latencyMs = latencyMs,
            label = "Failed • $statusCode • $shortMsg • $latencyMs ms"
        )
    }

    fun formatConnectionException(t: Throwable, latencyMs: Long): ConnectionTestResult {
        val shortMsg = when (t) {
            is SocketTimeoutException -> "Request timed out"
            else -> t.message?.take(60)?.ifBlank { null } ?: "Network error"
        }
        return ConnectionTestResult(
            isSuccess = false,
            statusCode = null,
            latencyMs = latencyMs,
            label = "Failed • $shortMsg • $latencyMs ms"
        )
    }

    private fun extractShortError(code: Int, body: String): String {
        val parsed = runCatching {
            json.decodeFromString<NimApiError>(body).let { it.detail ?: it.message }
        }.getOrNull() ?: runCatching {
            json.decodeFromString<NimChatResponse>(body).error?.let { it.detail ?: it.message }
        }.getOrNull()

        val fallback = when (code) {
            401 -> "Invalid API key"
            403 -> "Access denied"
            404 -> "Model or endpoint not found"
            429 -> "Rate limit exceeded"
            else -> if (code >= 500) "Server error" else "Request failed"
        }
        return sanitizeProviderError((parsed?.take(55)?.trim()?.ifBlank { null }) ?: fallback)
    }

    private fun formatHttpError(code: Int, body: String): String {
        val rawMessage = runCatching {
            val asError = json.decodeFromString<NimApiError>(body)
            asError.detail ?: asError.message
        }.getOrNull() ?: runCatching {
            json.decodeFromString<NimChatResponse>(body).error?.let { it.detail ?: it.message }
        }.getOrNull() ?: body.take(240)

        val apiMessage = sanitizeProviderError(rawMessage)

        return when (code) {
            401 -> "Authentication failed (401). Check your API key in Settings."
            403 -> "Access denied (403) for this model or key. $apiMessage".trim()
            404 -> "Model or endpoint not found (404). Switch model or check provider URL. $apiMessage".trim()
            410 -> "Model retired (410). Switch model in the selector. $apiMessage".trim()
            429 -> "Rate limit exceeded (429). Please wait a moment and retry."
            else -> "Provider HTTP $code: $apiMessage".trim()
        }
    }

    companion object {
        private val UUID_REGEX = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
        private val ACCOUNT_REGEX = Regex("(?i)\\b(for\\s+account|account\\s+id|function)\\s+['\"]?[a-zA-Z0-9_\\-]{6,}['\"]?")

        fun sanitizeProviderError(raw: String): String {
            return raw
                .replace(UUID_REGEX, "")
                .replace(ACCOUNT_REGEX, "")
                .replace(Regex("\\s{2,}"), " ")
                .trim(' ', '.', ':', ',', ';')
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .addInterceptor(RetryInterceptor(maxRetries = 3, initialDelayMs = 800L))
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}

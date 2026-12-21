package com.forge.ai.data.remote

import com.forge.ai.domain.cortex.*
import com.forge.ai.domain.model.InferenceMessage
import com.forge.ai.domain.model.InferenceToolDefinition
import com.forge.ai.domain.model.InferenceChatResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

class KadoFailure(val status: Int, val retryAfterMs: Long = 0) : IOException("Kado request failed ($status)") {

}

data class ConnectionTestResult(val isSuccess: Boolean, val statusCode: Int?, val latencyMs: Long, val label: String)

class KadoClient internal constructor(
    private val tokenProvider: suspend (rejected: String?) -> String,
    private val http: OkHttpClient
) {
    constructor(auth: KadoAuthManager) : this(
        auth::accessToken,
        auth.client.newBuilder().followRedirects(false).retryOnConnectionFailure(false)
            .eventListenerFactory { call ->
                val report=call.request().tag(CortexDiagnostics::class.java)?.onTransport
                object:okhttp3.EventListener() {
                    private var connecting=false
                    override fun connectStart(call:Call, inetSocketAddress:java.net.InetSocketAddress, proxy:java.net.Proxy) {
                        report?.invoke(if(connecting) "Reconnecting…" else "Connecting…")
                        connecting=true
                    }
                    override fun connectionAcquired(call:Call,connection:okhttp3.Connection) {
                        report?.invoke("Thinking…")
                    }
                }
            }
            .readTimeout(45, java.util.concurrent.TimeUnit.SECONDS).build()
    )

    companion object {
        const val INFERENCE_URL = "https://api.kado.so/v1/chat/completions"
        const val MODEL = "kado"

        fun failureMessage(failure: Throwable): String = when (failure) {
            is KadoFailure -> when (failure.status) {
                401 -> "Kado sign-in is required. Reconnect in Settings."
                403 -> "Kado denied inference for this account."
                413 -> "This request exceeds Kado's 2 MiB limit."
                429 -> "Kado rate limit or quota reached. Try again in ${(failure.retryAfterMs + 999) / 1000} seconds."
                else -> "Kado inference failed (HTTP ${failure.status})."
            }
            is IOException -> failure.message?.takeIf { it.startsWith("Kado ") }
                ?: "Could not complete the Kado request. Try again."
            else -> "Kado returned an invalid response."
        }
    }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    @Volatile private var blockedUntilMs: Long = 0

    internal fun encodeMessage(message: InferenceMessage): JsonObject {
        val encoded = json.encodeToJsonElement(InferenceMessage.serializer(), message).jsonObject
        if (message.role != "user" || message.imageDataUris.isEmpty()) return encoded
        return buildJsonObject {
            encoded.forEach { (key, value) -> put(key, value) }
            putJsonArray("content") {
                message.content?.takeIf { it.isNotBlank() }?.let { text ->
                    add(buildJsonObject { put("type", "text"); put("text", text) })
                }
                message.imageDataUris.forEach { url ->
                    add(buildJsonObject {
                        put("type", "image_url")
                        put("image_url", buildJsonObject { put("url", url) })
                    })
                }
            }
        }
    }

    private suspend fun execute(call: Call): Response = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) continuation.resume(response) { _, value, _ -> value.close() }
                else response.close()
            }
        })
    }

    suspend fun chatComplete(messages: List<InferenceMessage>, tools: List<InferenceToolDefinition>?,
                             temperature: Double, maxTokens: Int = 2048, diagnostics: CortexDiagnostics? = null): InferenceMessage = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("model", MODEL)
            put("temperature", temperature)
            put("max_completion_tokens", maxTokens)
            put("messages", JsonArray(messages.map(::encodeMessage)))
            if (!tools.isNullOrEmpty()) {
                put("tools", JsonArray(tools.map { json.encodeToJsonElement(InferenceToolDefinition.serializer(), it) }))
                put("tool_choice", "auto")
            }
        }
        withInferenceResponse(payload, diagnostics) { response ->
                val parsed = json.decodeFromString<InferenceChatResponse>(response.body?.string().orEmpty())
                parsed.usage?.get("total_tokens")?.toString()?.toIntOrNull()?.let { diagnostics?.usage(it) }
                val choice = parsed.choices.firstOrNull()
                val message = choice?.message
                if (parsed.error != null || choice?.finishReason in setOf("length", "content_filter") ||
                    message == null || (message.content.isNullOrBlank() && message.toolCalls.isNullOrEmpty())) {
                    throw IOException("Kado returned an incomplete response.")
                }
                message.copy(responseModel = parsed.model.orEmpty())
        }
    }

    fun streamChat(messages: List<InferenceMessage>, temperature: Double, maxTokens: Int = 2048,
                   diagnostics: CortexDiagnostics? = null, onModel: (String) -> Unit = {}): Flow<String> = flow {
        val payload = buildJsonObject {
            put("model", MODEL)
            put("stream", true)
            put("temperature", temperature)
            put("max_completion_tokens", maxTokens)
            put("messages", JsonArray(messages.map(::encodeMessage)))
        }
        withInferenceResponse(payload, diagnostics) { response ->
                val source = response.body?.source() ?: throw IOException("Empty Kado response")
                var completed = false
                var receivedContent = false
                val pending=StringBuilder()
                while (currentCoroutineContext().isActive && !source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") { completed = true; break }
                    if (data.isEmpty()) continue
                    pending.appendLine(data)
                    if (pending.length>1048576) throw IOException("Oversized Kado event")
                    val chunk = try { json.parseToJsonElement(pending.toString()).jsonObject }
                        catch (_:IllegalArgumentException) { continue }
                    pending.clear()
                    if (chunk["error"] != null) throw IOException("Kado stream returned an error.")
                    chunk["model"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let(onModel)
                    (chunk["usage"] as? JsonObject)?.get("total_tokens")?.toString()?.toIntOrNull()?.let { diagnostics?.usage(it) }
                    val choices = chunk["choices"]?.jsonArray ?: continue
                    val choice = choices.firstOrNull()?.jsonObject ?: continue
                    if (choice["finish_reason"]?.jsonPrimitive?.contentOrNull in setOf("length", "content_filter")) {
                        throw IOException("Kado ended the response before completion.")
                    }
                    val delta = choice["delta"]?.jsonObject
                    val content = delta?.get("content")?.jsonPrimitive?.contentOrNull
                    if (!content.isNullOrEmpty()) { receivedContent = true; emit(Result.success(content)) }
                }
                if (!completed || !receivedContent || pending.isNotEmpty()) throw IOException("Kado stream ended without a complete text response")
        }
    }.catch { failure ->
        // Deliver a terminal error in order behind buffered deltas across the IO boundary.
        if (failure is CancellationException || failure !is Exception) throw failure
        emit(Result.failure(failure))
    }.flowOn(Dispatchers.IO).map { it.getOrThrow() }

    @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
    private suspend fun <T> withInferenceResponse(payload: JsonObject, diagnostics: CortexDiagnostics?, consume: suspend (Response) -> T): T {
        val requestBody = json.encodeToString(payload).toByteArray()
        if (requestBody.size > 2 * 1024 * 1024) throw KadoFailure(413)
        var rejectedToken: String? = null
        repeat(2) {
            val remaining = blockedUntilMs - System.currentTimeMillis()
            if (remaining > 0) throw KadoFailure(429, remaining)
            val token = tokenProvider(rejectedToken).takeIf { it.startsWith("kado_eu_") } ?: throw KadoFailure(401)
            val call = http.newCall(Request.Builder().url(INFERENCE_URL)
                .tag(CortexDiagnostics::class.java, diagnostics)
                .header("Authorization", "Bearer $token")
                .header("Accept", if (payload["stream"]?.jsonPrimitive?.content == "true") "text/event-stream" else "application/json")
                .post(requestBody.toRequestBody("application/json; charset=utf-8".toMediaType())).build())
            val cancellation = currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion(
                onCancelling = true, invokeImmediately = true
            ) { if (it != null) call.cancel() }
            try {
                if (rejectedToken == null) diagnostics?.begin()
                execute(call).use { response ->
                    if (response.isSuccessful) return consume(response)
                    if (response.code == 401 && rejectedToken == null) {
                        rejectedToken = token
                        return@use
                    }
                    val retry = response.header("Retry-After")
                    val now = System.currentTimeMillis()
                    val delayMs = retry?.toLongOrNull()?.takeIf { it >= 0 && it <= Long.MAX_VALUE / 1000 }
                        ?.times(1000) ?: runCatching {
                        ZonedDateTime.parse(retry, DateTimeFormatter.RFC_1123_DATE_TIME)
                            .toInstant().toEpochMilli() - now
                    }.getOrNull()
                    val waitMs = if (response.code == 429) (delayMs ?: 60_000).coerceIn(1_000, Long.MAX_VALUE - now) else 0
                    if (waitMs > 0) synchronized(this) { blockedUntilMs = maxOf(blockedUntilMs, now + waitMs) }
                    throw KadoFailure(response.code, waitMs)
                }
            } finally {
                cancellation?.dispose()
                call.cancel()
            }
        }
        throw KadoFailure(401)
    }

    suspend fun testConnection(): ConnectionTestResult {
        val start = System.currentTimeMillis()
        return try {
            val reply = chatComplete(listOf(InferenceMessage("user", "Reply with OK.")), null, 0.0, maxTokens = 128)
            val model = reply.responseModel.ifBlank { "Model not reported" }
            ConnectionTestResult(true, 200, System.currentTimeMillis() - start, "Kado inference verified · $model")
        } catch (cancel: CancellationException) { throw cancel }
        catch (failure: KadoFailure) {
            ConnectionTestResult(false, failure.status, System.currentTimeMillis() - start,
                failureMessage(failure))
        }
        catch (_: Exception) { ConnectionTestResult(false, null, System.currentTimeMillis() - start, "Kado unavailable") }
    }
}

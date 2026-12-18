package com.forge.ai.browser

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tier B optional remote Chromium/Playwright CDP WebSocket client.
 * Falls back transparently to Tier A WebView when unconfigured or unreachable.
 */
class CdpBrowserClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val msgId = AtomicInteger(1)
    private var socket: WebSocket? = null
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<String>>()

    suspend fun connectIfReachable(wsEndpoint: String): Boolean = withContext(Dispatchers.IO) {
        val clean = wsEndpoint.trim()
        if (!clean.startsWith("ws://") && !clean.startsWith("wss://")) return@withContext false

        if (socket != null) return@withContext true

        val connected = CompletableDeferred<Boolean>()
        val req = Request.Builder().url(clean).build()
        val ws = httpClient.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                connected.complete(true)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val obj = json.parseToJsonElement(text).jsonObject
                    val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@runCatching
                    pending.remove(id)?.complete(text)
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socket = null
                if (!connected.isCompleted) connected.complete(false)
                pending.values.forEach { it.completeExceptionally(t) }
                pending.clear()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socket = null
            }
        })

        val ok = runCatching { withTimeout(5_000L) { connected.await() } }.getOrDefault(false)
        if (ok) socket = ws else ws.cancel()
        ok
    }

    suspend fun evaluate(expression: String): String {
        val ws = socket ?: error("CDP not connected")
        val id = msgId.getAndIncrement()
        val deferred = CompletableDeferred<String>()
        pending[id] = deferred

        val payload = buildJsonObject {
            put("id", id)
            put("method", "Runtime.evaluate")
            putJsonObject("params") {
                put("expression", expression)
                put("returnByValue", true)
            }
        }.toString()

        ws.send(payload)
        val raw = withTimeout(12_000L) { deferred.await() }
        val obj = json.parseToJsonElement(raw).jsonObject
        return obj["result"]?.jsonObject
            ?.get("result")?.jsonObject
            ?.get("value")?.jsonPrimitive?.contentOrNull
            ?: raw
    }

    suspend fun navigate(url: String): String {
        val ws = socket ?: error("CDP not connected")
        val id = msgId.getAndIncrement()
        val deferred = CompletableDeferred<String>()
        pending[id] = deferred

        val payload = buildJsonObject {
            put("id", id)
            put("method", "Page.navigate")
            putJsonObject("params") {
                put("url", url)
            }
        }.toString()

        ws.send(payload)
        return withTimeout(15_000L) { deferred.await() }
    }

    fun close() {
        socket?.close(1000, "Session finished")
        socket = null
        pending.clear()
    }
}

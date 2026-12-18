package com.forge.ai.data.remote

import com.forge.ai.domain.model.McpToolSchema
import com.forge.ai.domain.tools.WebBrowserHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class McpToolsDiscoveryResult(
    val ok: Boolean,
    val tools: List<McpToolSchema> = emptyList(),
    val sessionId: String? = null,
    val ttlMs: Long = 300_000L,
    val latencyMs: Long = 0L,
    val errorMessage: String? = null
)

data class McpToolCallResult(
    val ok: Boolean,
    val outputText: String,
    val isProtocolError: Boolean = false,
    val isToolError: Boolean = false,
    val durationMs: Long = 0L
)

private data class McpHttpResponse(
    val httpCode: Int,
    val sessionId: String?,
    val payloadJson: JsonObject?,
    val rawError: String? = null
)

class McpClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val reqId = AtomicInteger(1)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun discoverTools(
        serverId: String,
        serverName: String,
        serverUrl: String,
        bearerToken: String = ""
    ): McpToolsDiscoveryResult = withContext(Dispatchers.IO) {
        if (!WebBrowserHelper.isSafePublicHttpsUrl(serverUrl)) {
            return@withContext McpToolsDiscoveryResult(
                ok = false,
                errorMessage = "Blocked unsafe or non-HTTPS MCP URL"
            )
        }

        val t0 = System.currentTimeMillis()
        var sessionId: String? = null

        // Try 2025-11-25 initialize handshake first (many servers like DeepWiki/GitHub support or require it)
        val initBody = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", reqId.getAndIncrement())
            put("method", "initialize")
            put("params", buildJsonObject {
                put("protocolVersion", "2025-11-25")
                put("capabilities", buildJsonObject {})
                put("clientInfo", buildJsonObject {
                    put("name", "ForgeAI")
                    put("version", "1.0.0")
                })
            })
        }

        val initResp = postJsonRpc(serverUrl, bearerToken, null, initBody.toString())
        if (initResp.sessionId != null) {
            sessionId = initResp.sessionId
        }

        if (initResp.httpCode in 200..299 && initResp.payloadJson?.get("error") == null) {
            // Send notifications/initialized (best-effort)
            val notifBody = buildJsonObject {
                put("jsonrpc", "2.0")
                put("method", "notifications/initialized")
            }
            postJsonRpc(serverUrl, bearerToken, sessionId, notifBody.toString())
        }

        // Now request tools/list (works for both 2026-07-28 direct & 2025-11-25 initialized)
        val listBody = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", reqId.getAndIncrement())
            put("method", "tools/list")
            put("params", buildJsonObject {})
        }

        val listResp = postJsonRpc(serverUrl, bearerToken, sessionId, listBody.toString())
        val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        if (listResp.sessionId != null) {
            sessionId = listResp.sessionId
        }

        if (listResp.httpCode !in 200..299 || listResp.payloadJson == null) {
            return@withContext McpToolsDiscoveryResult(
                ok = false,
                latencyMs = latency,
                errorMessage = listResp.rawError ?: "HTTP ${listResp.httpCode}"
            )
        }

        val parsed = parseToolsListResponse(serverId, serverName, listResp.payloadJson)
        parsed.copy(sessionId = sessionId, latencyMs = latency)
    }

    suspend fun callTool(
        serverUrl: String,
        bearerToken: String,
        sessionId: String?,
        toolName: String,
        arguments: JsonObject
    ): McpToolCallResult = withContext(Dispatchers.IO) {
        if (!WebBrowserHelper.isSafePublicHttpsUrl(serverUrl)) {
            return@withContext McpToolCallResult(
                ok = false,
                outputText = "Blocked unsafe MCP server URL",
                isProtocolError = true
            )
        }

        val t0 = System.currentTimeMillis()
        val callBody = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", reqId.getAndIncrement())
            put("method", "tools/call")
            put("params", buildJsonObject {
                put("name", toolName)
                put("arguments", arguments)
            })
        }

        val resp = postJsonRpc(serverUrl, bearerToken, sessionId, callBody.toString())
        val duration = (System.currentTimeMillis() - t0).coerceAtLeast(1L)

        if (resp.httpCode !in 200..299 || resp.payloadJson == null) {
            return@withContext McpToolCallResult(
                ok = false,
                outputText = resp.rawError ?: "MCP HTTP ${resp.httpCode}",
                isProtocolError = true,
                durationMs = duration
            )
        }

        parseToolCallResponse(resp.payloadJson).copy(durationMs = duration)
    }

    private fun postJsonRpc(
        serverUrl: String,
        bearerToken: String,
        sessionId: String?,
        bodyJson: String
    ): McpHttpResponse {
        val builder = Request.Builder()
            .url(serverUrl)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .post(bodyJson.toRequestBody(jsonMediaType))

        if (bearerToken.isNotBlank()) {
            builder.header("Authorization", "Bearer ${bearerToken.trim()}")
        }
        if (!sessionId.isNullOrBlank()) {
            builder.header("Mcp-Session-Id", sessionId)
        }

        return try {
            httpClient.newCall(builder.build()).execute().use { resp ->
                val respSession = resp.header("Mcp-Session-Id") ?: resp.header("mcp-session-id")
                val source = resp.body?.source()
                val rawText = if (source != null) {
                    source.request(MAX_RESPONSE_BYTES)
                    val len = minOf(source.buffer.size, MAX_RESPONSE_BYTES)
                    source.buffer.readByteArray(len).toString(Charsets.UTF_8)
                } else ""

                if (!resp.isSuccessful) {
                    return McpHttpResponse(
                        httpCode = resp.code,
                        sessionId = respSession,
                        payloadJson = null,
                        rawError = "HTTP ${resp.code}: ${rawText.take(180)}"
                    )
                }

                if (rawText.isBlank()) {
                    return McpHttpResponse(resp.code, respSession, buildJsonObject {})
                }

                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                val parsedObj = if (contentType.contains("text/event-stream") || rawText.trimStart().startsWith("data:") || rawText.trimStart().startsWith("event:")) {
                    extractSseJsonObject(rawText)
                } else {
                    runCatching { json.parseToJsonElement(rawText).jsonObject }.getOrNull()
                }

                McpHttpResponse(
                    httpCode = resp.code,
                    sessionId = respSession,
                    payloadJson = parsedObj,
                    rawError = if (parsedObj == null) "Malformed MCP response" else null
                )
            }
        } catch (e: Exception) {
            McpHttpResponse(
                httpCode = 0,
                sessionId = sessionId,
                payloadJson = null,
                rawError = e.message ?: "MCP network error"
            )
        }
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 256 * 1024L
        private val json = Json { ignoreUnknownKeys = true }

        fun extractSseJsonObject(sseText: String): JsonObject? {
            val dataLines = sseText.lines()
                .map { it.trim() }
                .filter { it.startsWith("data:") }
                .map { it.removePrefix("data:").trim() }
                .filter { it.isNotEmpty() && it != "[DONE]" }

            for (candidate in dataLines.asReversed()) {
                val obj = runCatching { json.parseToJsonElement(candidate).jsonObject }.getOrNull()
                if (obj != null && (obj.containsKey("result") || obj.containsKey("error"))) {
                    return obj
                }
            }
            return dataLines.lastOrNull()?.let {
                runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull()
            }
        }

        fun parseToolsListResponse(
            serverId: String,
            serverName: String,
            rpcObj: JsonObject
        ): McpToolsDiscoveryResult {
            val errorObj = rpcObj["error"]?.jsonObject
            if (errorObj != null) {
                val msg = errorObj["message"]?.jsonPrimitive?.contentOrNull ?: "MCP tools/list error"
                return McpToolsDiscoveryResult(ok = false, errorMessage = msg)
            }

            val resultObj = rpcObj["result"]?.jsonObject ?: return McpToolsDiscoveryResult(
                ok = false,
                errorMessage = "Missing result in tools/list"
            )

            // Support 2026-07-28 ttlMs & 2025-11-25 tools array
            val ttlMs = resultObj["ttlMs"]?.jsonPrimitive?.longOrNull ?: 300_000L
            val toolsArr = resultObj["tools"]?.jsonArray ?: JsonArray(emptyList())

            val parsedTools = toolsArr.mapNotNull { el ->
                val t = el.jsonObject
                val name = t["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                val desc = t["description"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val schema = t["inputSchema"]?.jsonObject ?: buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {})
                }
                McpToolSchema(
                    serverId = serverId,
                    serverName = serverName,
                    name = name,
                    description = desc,
                    inputSchemaJson = schema
                )
            }

            return McpToolsDiscoveryResult(
                ok = true,
                tools = parsedTools,
                ttlMs = ttlMs
            )
        }

        fun parseToolCallResponse(rpcObj: JsonObject): McpToolCallResult {
            val errorObj = rpcObj["error"]?.jsonObject
            if (errorObj != null) {
                val code = errorObj["code"]?.jsonPrimitive?.intOrNull
                val msg = errorObj["message"]?.jsonPrimitive?.contentOrNull ?: "JSON-RPC protocol error"
                return McpToolCallResult(
                    ok = false,
                    outputText = if (code != null) "Protocol error ($code): $msg" else msg,
                    isProtocolError = true
                )
            }

            val resultObj = rpcObj["result"]?.jsonObject
                ?: return McpToolCallResult(ok = false, outputText = "Empty MCP tool result", isProtocolError = true)

            val isError = resultObj["isError"]?.jsonPrimitive?.booleanOrNull == true
            val contentArr = resultObj["content"]?.jsonArray ?: JsonArray(emptyList())
            val textParts = contentArr.mapNotNull { item ->
                val obj = item.jsonObject
                obj["text"]?.jsonPrimitive?.contentOrNull
                    ?: (obj["data"] as? JsonPrimitive)?.contentOrNull
            }
            val joined = textParts.joinToString("\n").ifBlank { resultObj.toString() }.take(8000)

            return McpToolCallResult(
                ok = !isError,
                outputText = joined,
                isProtocolError = false,
                isToolError = isError
            )
        }
    }
}

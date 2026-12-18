package com.forge.ai.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class ShellExecResult(
    val ok: Boolean,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val durationMs: Long
)

class TermuxShellBridge(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun testBridge(bridgeUrl: String, token: String): ConnectionTestResult = withContext(Dispatchers.IO) {
        val cleanUrl = bridgeUrl.trim().trimEnd('/').ifBlank { "http://127.0.0.1:8765" }
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext ConnectionTestResult(
                isSuccess = false,
                statusCode = null,
                latencyMs = 0L,
                label = "Failed • Missing Auth Token"
            )
        }
        val t0 = System.currentTimeMillis()
        try {
            val req = Request.Builder()
                .url("$cleanUrl/health")
                .header("Authorization", "Bearer $cleanToken")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                if (resp.isSuccessful) {
                    ConnectionTestResult(true, resp.code, latency, "Connected • ${resp.code} • $latency ms")
                } else {
                    ConnectionTestResult(false, resp.code, latency, "Failed • HTTP ${resp.code} • $latency ms")
                }
            }
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            ConnectionTestResult(false, null, latency, "Offline • ${e.message?.take(50) ?: "Unreachable"}")
        }
    }

    suspend fun exec(
        bridgeUrl: String,
        token: String,
        command: String,
        timeoutSec: Int = 30
    ): ShellExecResult = withContext(Dispatchers.IO) {
        val cleanUrl = bridgeUrl.trim().trimEnd('/').ifBlank { "http://127.0.0.1:8765" }
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext ShellExecResult(false, 1, "", "Missing Termux bridge auth token", 0L)
        }

        val payload = buildJsonObject {
            put("command", command)
            put("timeout_sec", timeoutSec.coerceIn(1, 120))
        }.toString()

        val req = Request.Builder()
            .url("$cleanUrl/exec")
            .header("Authorization", "Bearer $cleanToken")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        val t0 = System.currentTimeMillis()
        try {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                if (!resp.isSuccessful) {
                    return@withContext ShellExecResult(false, resp.code, "", "Bridge HTTP ${resp.code}: ${raw.take(200)}", latency)
                }
                val obj = json.parseToJsonElement(raw).jsonObject
                val exitCode = obj["exit_code"]?.jsonPrimitive?.intOrNull ?: 1
                val stdout = obj["stdout"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val stderr = obj["stderr"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val duration = obj["duration_ms"]?.jsonPrimitive?.longOrNull ?: latency
                ShellExecResult(exitCode == 0, exitCode, stdout, stderr, duration)
            }
        } catch (e: Exception) {
            val latency = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            ShellExecResult(false, 1, "", e.message ?: "Bridge connection failed", latency)
        }
    }
}

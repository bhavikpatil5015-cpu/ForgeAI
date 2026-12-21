package com.forge.ai.data.remote

import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

internal class ForgeCloudBackend(
    private val baseUrl: String = "https://forge-ai-api.forgeai08.workers.dev"
) {
    private val http = OkHttpClient.Builder()
        .callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    data class Result(val status: Int, val retryAfterMillis: Long = 0)

    suspend fun health(): Result = get("/health")

    suspend fun verify(accessToken: String): Result = get("/api/me", accessToken)

    private suspend fun get(path: String, accessToken: String? = null): Result = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(checkNotNull(baseUrl.toHttpUrl().resolve(path)))
            .header("Accept", "application/json")
        accessToken?.let { request.header("Authorization", "Bearer $it") }
        try {
            http.newCall(request.build()).execute().use {
                Result(it.code, retryDelay(it.header("Retry-After")))
            }
        } catch (_: IOException) {
            Result(0)
        }
    }

    private fun retryDelay(value: String?): Long {
        if (value == null) return 0
        val seconds = value.toLongOrNull()
        val delay = if (seconds != null) {
            TimeUnit.SECONDS.toMillis(seconds)
        } else {
            runCatching {
                ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli() - System.currentTimeMillis()
            }.getOrDefault(0)
        }
        return delay.coerceAtLeast(0)
    }
}

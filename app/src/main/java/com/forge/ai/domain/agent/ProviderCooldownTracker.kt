package com.forge.ai.domain.agent

import java.util.concurrent.ConcurrentHashMap

class ProviderCooldownTracker {
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    private fun key(baseUrl: String, model: String): String =
        "${baseUrl.trim().trimEnd('/')}::${model.trim()}"

    fun recordFailure(
        baseUrl: String,
        model: String,
        statusCode: Int,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val durationMs = when (statusCode) {
            429 -> 60_000L // 60s
            404 -> 300_000L // 5m
            502, 503, 504, 0 -> 30_000L // 30s
            else -> 15_000L
        }
        cooldownUntilMs[key(baseUrl, model)] = nowMs + durationMs
    }

    fun recordFailureFromMessage(
        baseUrl: String,
        model: String,
        errorMessage: String?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val msg = errorMessage.orEmpty()
        val code = when {
            msg.contains("429") -> 429
            msg.contains("404") -> 404
            msg.contains("502") -> 502
            msg.contains("503") -> 503
            msg.contains("504") -> 504
            msg.contains("timeout", ignoreCase = true) -> 0
            else -> 500
        }
        recordFailure(baseUrl, model, code, nowMs)
    }

    fun isCoolingDown(
        baseUrl: String,
        model: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val k = key(baseUrl, model)
        val until = cooldownUntilMs[k] ?: return false
        if (nowMs >= until) {
            cooldownUntilMs.remove(k)
            return false
        }
        return true
    }

    fun clear(baseUrl: String, model: String) {
        cooldownUntilMs.remove(key(baseUrl, model))
    }
}

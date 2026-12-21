package com.forge.ai.data.remote

import java.net.URI
import java.net.URLDecoder

object KadoOAuthPolicy {
    fun validClientId(value: String): Boolean = Regex("app_[A-Za-z0-9_-]{8,}").matches(value)

    fun validCallback(raw: String, expectedState: String, startedAtMs: Long, nowMs: Long): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        if (uri.scheme != "com.forge.ai" || uri.rawAuthority != null || uri.path != "/oauth/callback" ||
            uri.fragment != null || expectedState.isEmpty() || nowMs - startedAtMs !in 0..300_000) return false
        val parts = uri.rawQuery?.split('&')?.map {
            val pair = it.split('=', limit = 2)
            pair.first() to URLDecoder.decode(pair.getOrElse(1) { "" }, "UTF-8")
        } ?: return false
        if (parts.count { it.first == "state" } != 1 || parts.count { it.first == "code" } != 1) return false
        val actualState = parts.first { it.first == "state" }.second
        val code = parts.first { it.first == "code" }.second
        return java.security.MessageDigest.isEqual(actualState.toByteArray(), expectedState.toByteArray()) &&
            code.startsWith("kado_ac_")
    }
}

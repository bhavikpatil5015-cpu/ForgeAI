package com.forge.ai.domain.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

data class WebPageSource(
    val url: String,
    val title: String,
    val readableText: String
)

class WebBrowserHelper(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {
    suspend fun fetchPages(urls: List<String>): List<WebPageSource> = withContext(Dispatchers.IO) {
        urls.distinct()
            .filter { isSafePublicHttpsUrl(it) }
            .take(3)
            .mapNotNull { url ->
                runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "ForgeAI-BrowserHelper/1.0")
                        .header("Accept", "text/html,application/xhtml+xml,text/plain")
                        .get()
                        .build()

                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val source = resp.body?.source() ?: return@use null
                        source.request(512 * 1024L)
                        val bytes = source.buffer.readByteArray(minOf(source.buffer.size, 512 * 1024L))
                        val html = bytes.toString(Charsets.UTF_8)
                        extractReadableText(html, url)
                    }
                }.getOrNull()
            }
    }

    companion object {
        private val URL_REGEX = Regex("https://[^\\s)\"'>]+", RegexOption.IGNORE_CASE)
        private val TITLE_REGEX = Regex("<title>\\s*([^<]+?)\\s*</title>", RegexOption.IGNORE_CASE)
        private val STRIP_BLOCKS_REGEX = Regex(
            "<(script|style|noscript|svg|iframe|header|footer|nav)[^>]*>[\\s\\S]*?</\\1>",
            RegexOption.IGNORE_CASE
        )
        private val TAG_REGEX = Regex("<[^>]+>")
        private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

        fun extractUrlsFromPrompt(prompt: String): List<String> =
            URL_REGEX.findAll(prompt)
                .map { it.value.trimEnd('.', ',', ';') }
                .filter { isSafePublicHttpsUrl(it) }
                .distinct()
                .take(3)
                .toList()

        fun isSafePublicHttpsUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (!trimmed.startsWith("https://", ignoreCase = true)) return false
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
            val host = uri.host?.lowercase()?.trimEnd('.') ?: return false
            if (host.isEmpty()) return false
            if (host == "localhost" || host.endsWith(".local") || host.endsWith(".internal") ||
                host == "::1" || host == "[::1]" || host == "0.0.0.0"
            ) {
                return false
            }

            val ipv4 = IPV4_REGEX.matchEntire(host)
            if (ipv4 != null) {
                val o1 = ipv4.groupValues[1].toIntOrNull() ?: return false
                val o2 = ipv4.groupValues[2].toIntOrNull() ?: return false
                if (o1 == 10 || o1 == 127 || o1 == 0) return false
                if (o1 == 169 && o2 == 254) return false
                if (o1 == 192 && o2 == 168) return false
                if (o1 == 172 && o2 in 16..31) return false
            }
            return true
        }

        fun extractReadableText(rawHtml: String, url: String): WebPageSource {
            val title = TITLE_REGEX.find(rawHtml)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: runCatching { URI(url).host }.getOrNull()
                ?: url

            val cleaned = rawHtml
                .replace(STRIP_BLOCKS_REGEX, " ")
                .replace(TAG_REGEX, " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace(Regex("\\s+"), " ")
                .trim()
                .take(5000)

            return WebPageSource(
                url = url,
                title = title,
                readableText = cleaned
            )
        }
    }
}

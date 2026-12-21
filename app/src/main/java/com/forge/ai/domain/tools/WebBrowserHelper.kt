package com.forge.ai.domain.tools

import com.forge.ai.browser.PublicUrlPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

data class WebPageSource(
    val url: String,
    val title: String,
    val readableText: String,
    val markup: String? = null
)

class WebBrowserHelper(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .dns(PublicUrlPolicy.checkedDns)
        .build()
) {
    @OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
    suspend fun fetchPages(urls: List<String>, includeMarkup: Boolean = false): List<WebPageSource> = withContext(Dispatchers.IO) {
        urls.distinct()
            .filter { PublicUrlPolicy.validate(it) }
            .take(3)
            .mapNotNull { url ->
                runCatching {
                    var currentUrl = url
                    var redirects = 0
                    var page: WebPageSource? = null
                    while (true) {
                    if (!PublicUrlPolicy.validate(currentUrl)) break
                    val req = Request.Builder().url(currentUrl)
                        .header("User-Agent", "ForgeAI-BrowserHelper/1.0")
                        .header("Accept", "text/html,application/xhtml+xml,text/plain")
                        .get().build()
                    currentCoroutineContext().ensureActive()
                    val call=httpClient.newCall(req)
                    val cancellation=currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion(
                        onCancelling=true,invokeImmediately=true) { if(it!=null) call.cancel() }
                    try {
                    val response = call.execute()
                    val location = response.header("Location")
                    if (response.code in 300..399 && location != null && redirects++ < 4) {
                        response.close()
                        currentUrl = URI(currentUrl).resolve(location).toString()
                        continue
                    }
                    page = response.use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val source = resp.body?.source() ?: return@use null
                        source.request(512 * 1024L)
                        val bytes = source.buffer.readByteArray(minOf(source.buffer.size, 512 * 1024L))
                        val html = bytes.toString(Charsets.UTF_8)
                        extractReadableText(html, currentUrl).copy(markup=if(includeMarkup) html else null)
                    }
                    break
                    } finally { cancellation?.dispose() }
                    }
                    page
                }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()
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
                .map { it.value.trimEnd('.', ',', ';', '!', ']', '}', '।', '，', '。') }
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

        fun productQuery(prompt:String,url:String):String? {
            if(!isSafePublicHttpsUrl(url)) return null
            val uri=URI(url)
            val host=uri.host.lowercase()
            val id=Regex("""(?i)(?:/dp/|/product/|/p/|[?&]pid=)([a-z0-9]{6,32})\b""").find(url)?.groupValues?.get(1)
            if(id!=null) return "$host $id"
            if(!Regex("""(^|\.)(amazon\.[a-z.]+|flipkart\.com|amzn\.to|amzn\.in|fkrt\.it|dl\.flipkart\.com)$""").containsMatchIn(host)) return null
            val name=prompt.substringBefore(url).substringAfterLast('\n').trim()
                .removePrefix("Take a look at this ").removeSuffix(" on Flipkart").trim()
            return name.takeIf { it.length in 5..130 && "://" !in it && com.forge.ai.domain.model.MemoryPromptFormatter.safe(it) }
        }

        fun extractReadableText(rawHtml: String, url: String): WebPageSource {
            val meta=Regex("""(?is)<meta\s+[^>]{1,2048}>""").findAll(rawHtml).take(100).mapNotNull { tag ->
                fun attr(key:String)=Regex("""(?i)\b(?:$key)\s*=\s*["']([^"']{1,800})["']""").find(tag.value)?.groupValues?.get(1)
                val key=attr("property|name")?.lowercase() ?: return@mapNotNull null
                if(key !in setOf("og:title","og:description","description","product:price:amount","product:price:currency","product:availability")) return@mapNotNull null
                key to (attr("content") ?: return@mapNotNull null)
            }.toMap()
            val title = meta["og:title"] ?: TITLE_REGEX.find(rawHtml)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: runCatching { URI(url).host }.getOrNull()
                ?: url

            val article = Regex("""(?is)<(?:article|main)\b[^>]*>(.*?)</(?:article|main)>""")
                .find(rawHtml)?.groupValues?.get(1)?.takeIf { it.length>300 } ?: rawHtml
            val cleaned = article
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
                .take(24000)

            return WebPageSource(
                url = url,
                title = title,
                readableText = (meta.map { (k,v) -> if(k.startsWith("product:")) "$k: $v" else v } + cleaned).distinct().joinToString("\n").trim().take(24000)
            )
        }
    }
}

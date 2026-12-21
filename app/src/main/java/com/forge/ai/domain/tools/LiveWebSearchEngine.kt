package com.forge.ai.domain.tools

import com.forge.ai.domain.model.ChatCitationSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class WebSearchHit(
    val title: String,
    val url: String,
    val snippet: String,
    val domain: String
)

data class LiveWebResearchResult(
    val sources: List<ChatCitationSource>,
    val contextPrompt: String,
    val statusNote: String? = null,
    val bodies: List<String> = emptyList()
)

class LiveWebSearchEngine(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .dns(com.forge.ai.browser.PublicUrlPolicy.checkedDns)
        .followRedirects(false)
        .build()
) {
    suspend fun searchAndRead(
        query: String,
        webHelper: WebBrowserHelper,
        onStatus: (String) -> Unit = {}
    ): LiveWebResearchResult = withContext(Dispatchers.IO) {
        onStatus("Searching web...")
        val failures=java.util.concurrent.atomic.AtomicInteger()
        val hits = coroutineScope {
            queries(query).map { part ->
                async {
                    fun attempt(fetch:()->List<WebSearchHit>) = try { fetch() }
                        catch (_:java.io.IOException) { failures.incrementAndGet(); emptyList() }
                    attempt { searchDuckDuckGo(part) }.ifEmpty { attempt { searchWikipedia(part) } }
                }
            }.awaitAll().flatMap { it.withIndex() }.sortedBy { it.index }.map { it.value }
                .distinctBy { it.url.substringBefore('#').trimEnd('/') }
        }

        if (hits.isEmpty()) {
            return@withContext LiveWebResearchResult(
                sources = emptyList(),
                contextPrompt = "",
                statusNote = if(failures.get()>0) "Network or search service unavailable. Please try again later." else "No matching public sources were found."
            )
        }

        val topHits = hits.sortedByDescending { com.forge.ai.domain.cortex.EvidenceVerifier.priority(it.url) }.take(3)
        onStatus("Reading ${topHits.size} source(s)...")

        val fetchedList = coroutineScope {
            topHits.map { hit ->
                async {
                    val pages = webHelper.fetchPages(listOf(hit.url))
                    hit to pages.firstOrNull()
                }
            }.awaitAll()
        }

        val paired = fetchedList.filter { (hit,page) ->
            page!=null || com.forge.ai.browser.PublicUrlPolicy.validate(hit.url)
        }.distinctBy { (hit,page) -> page?.url ?: hit.url }.distinctBy { (hit,page) ->
            (page?.readableText ?: hit.snippet).trim().lowercase().ifBlank { hit.url }
        }.mapIndexed { idx, (hit, page) ->
            val citation = ChatCitationSource(
                index = idx + 1,
                title = page?.title?.ifBlank { hit.title } ?: hit.title,
                url = page?.url ?: hit.url,
                domain = page?.let { extractDomain(it.url) } ?: hit.domain,
                snippet = hit.snippet
            )
            val bodyText = page?.readableText?.ifBlank { hit.snippet } ?: hit.snippet
            citation to bodyText
        }

        LiveWebResearchResult(
            sources = paired.map { it.first },
            contextPrompt = buildCitationContext(paired), bodies = paired.map { it.second }
        )
    }

    private fun searchDuckDuckGo(query: String): List<WebSearchHit> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val req = Request.Builder()
            .url("https://html.duckduckgo.com/html/?q=$encoded")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
            .header("Accept", "text/html,application/xhtml+xml")
            .get()
            .build()

        return httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw java.io.IOException("Search service unavailable")
                val html = resp.body?.string().orEmpty()
                parseDuckDuckGoHtml(html, maxResults = 5)
            }
    }

    private fun searchWikipedia(query: String): List<WebSearchHit> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        val req = Request.Builder()
            .url("https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&format=json&utf8=1&srlimit=3")
            .header("User-Agent", "ForgeAI-Search/1.0")
            .header("Accept", "application/json")
            .get()
            .build()

        return httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw java.io.IOException("Search service unavailable")
                val raw = resp.body?.string().orEmpty()
                parseWikipediaJson(raw)
            }
    }

    companion object {
        internal fun queries(raw: String): List<String> {
            val q = raw.trim().take(420)
            val parts = q.removePrefix("Compare ").split(Regex("""(?i)\s+(?:vs\.?|versus|compared with)\s+|[;\n]+"""))
                .map { it.trim() }.filter { it.length in 4..180 }.distinct()
            return if (parts.size<2) listOf(q) else (listOf(q)+parts).distinct().take(3)
        }

        private val json = Json { ignoreUnknownKeys = true }
        private val DDG_LINK_REGEX = Regex(
            "<a[^>]*class=\"[^\"]*result__a[^\"]*\"[^>]*href=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</a>",
            RegexOption.IGNORE_CASE
        )
        private val DDG_SNIPPET_REGEX = Regex(
            "<a[^>]*class=\"[^\"]*result__snippet[^\"]*\"[^>]*>([\\s\\S]*?)</a>|<div[^>]*class=\"[^\"]*result__snippet[^\"]*\"[^>]*>([\\s\\S]*?)</div>",
            RegexOption.IGNORE_CASE
        )
        private val TAG_REGEX = Regex("<[^>]+>")

        fun parseDuckDuckGoHtml(html: String, maxResults: Int = 5): List<WebSearchHit> {
            val links = DDG_LINK_REGEX.findAll(html).toList()
            val snippets = DDG_SNIPPET_REGEX.findAll(html).toList()
            val results = mutableListOf<WebSearchHit>()

            for ((idx, linkMatch) in links.withIndex()) {
                if (results.size >= maxResults) break
                val rawHref = linkMatch.groupValues[1]
                val resolvedUrl = unwrapDuckDuckGoUrl(rawHref)
                if (!WebBrowserHelper.isSafePublicHttpsUrl(resolvedUrl)) continue
                if (resolvedUrl.contains("duckduckgo.com/y.js")) continue

                val title = stripTags(linkMatch.groupValues[2])
                if (title.isBlank()) continue

                val snippetRaw = snippets.getOrNull(idx)?.let { m ->
                    m.groupValues[1].ifBlank { m.groupValues[2] }
                }.orEmpty()
                val snippet = stripTags(snippetRaw)
                val domain = extractDomain(resolvedUrl)

                results.add(
                    WebSearchHit(
                        title = title,
                        url = resolvedUrl,
                        snippet = snippet,
                        domain = domain
                    )
                )
            }
            return results
        }

        fun parseWikipediaJson(jsonText: String): List<WebSearchHit> {
            return runCatching {
                val root = json.parseToJsonElement(jsonText).jsonObject
                val arr = root["query"]?.jsonObject?.get("search")?.jsonArray ?: return@runCatching emptyList()
                arr.mapNotNull { el ->
                    val obj = el.jsonObject
                    val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (title.isEmpty()) return@mapNotNull null
                    val slug = URLEncoder.encode(title.replace(" ", "_"), "UTF-8")
                    val url = "https://en.wikipedia.org/wiki/$slug"
                    val snippet = stripTags(obj["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    WebSearchHit(
                        title = title,
                        url = url,
                        snippet = snippet,
                        domain = "en.wikipedia.org"
                    )
                }
            }.getOrDefault(emptyList())
        }

        fun buildCitationContext(sources: List<Pair<ChatCitationSource, String>>): String {
            if (sources.isEmpty()) return ""
            val sb = StringBuilder()
            sb.append("Use the following live web sources to answer accurately. Cite supporting facts inline with [1], [2], etc. If the sources do not cover something, state that clearly without fabricating citations.\n\n")
            sources.forEach { (src, text) ->
                sb.append("[${src.index}] ${src.title} (${src.domain}) - ${src.url}\n")
                sb.append(text.take(2500))
                sb.append("\n\n")
            }
            return sb.toString().trim()
        }

        fun unwrapDuckDuckGoUrl(rawHref: String): String {
            val cleaned = rawHref.replace("&amp;", "&").trim()
            val uddgIdx = cleaned.indexOf("uddg=")
            if (uddgIdx >= 0) {
                val encoded = cleaned.substring(uddgIdx + 5).substringBefore("&")
                return runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(cleaned)
            }
            return if (cleaned.startsWith("//")) "https:$cleaned" else cleaned
        }

        fun extractDomain(url: String): String =
            runCatching { URI(url).host?.removePrefix("www.") ?: url }.getOrDefault(url)

        private fun stripTags(raw: String): String =
            raw.replace(TAG_REGEX, " ")
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace(Regex("\\s+"), " ")
                .trim()
    }
}

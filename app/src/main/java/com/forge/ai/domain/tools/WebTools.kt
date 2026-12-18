package com.forge.ai.domain.tools

import com.forge.ai.domain.model.ChatCitationSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class WebTools(
    private val googleCseApiKeyProvider: () -> String = { "" },
    private val googleCseCxProvider: () -> String = { "" },
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()
) {

    fun asAgentTools(): List<AgentTool> = listOf(
        WebSearchAgentTool(),
        FetchUrlAgentTool()
    )

    private inner class WebSearchAgentTool : AgentTool {
        override val name: String = "web_search"
        override val description: String =
            "Search the live web for up-to-date facts, news, pricing, releases, or documentation."

        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "Search query keywords")
                }
                putJsonObject("max_results") {
                    put("type", "integer")
                    put("description", "Maximum results (default 5, max 8)")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        }

        override suspend fun execute(args: JsonObject): ToolResult = withContext(Dispatchers.IO) {
            val query = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (query.isEmpty()) return@withContext ToolResult("Missing 'query' argument.", isError = true)
            val maxResults = (args["max_results"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 5)
                .coerceIn(1, 8)

            runCatching {
                val cseKey = googleCseApiKeyProvider().trim()
                val cseCx = googleCseCxProvider().trim()
                if (cseKey.isNotEmpty() && cseCx.isNotEmpty()) {
                    val cseResults = searchGoogleCse(query, cseKey, cseCx, maxResults)
                    if (cseResults.isNotEmpty()) {
                        return@withContext ToolResult(formatResultsJson("google_cse", cseResults))
                    }
                }

                val ddgResults = searchDuckDuckGoHtml(query, maxResults)
                if (ddgResults.isNotEmpty()) {
                    return@withContext ToolResult(formatResultsJson("duckduckgo", ddgResults))
                }

                val wikiResults = searchWikipediaOpenSearch(query, maxResults)
                if (wikiResults.isNotEmpty()) {
                    return@withContext ToolResult(formatResultsJson("wikipedia", wikiResults))
                }

                ToolResult(formatResultsJson("none", emptyList()))
            }.getOrElse { err ->
                ToolResult("Web search failed: ${err.message}", isError = true)
            }
        }
    }

    private inner class FetchUrlAgentTool : AgentTool {
        override val name: String = "fetch_url"
        override val description: String =
            "Fetch a public http:// or https:// web page and return clean readable text/Markdown."

        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("url") {
                    put("type", "string")
                    put("description", "Public http:// or https:// URL to read")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("url")) })
        }

        override suspend fun execute(args: JsonObject): ToolResult = withContext(Dispatchers.IO) {
            val rawUrl = args["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!isSafeExternalHttpUrl(rawUrl)) {
                return@withContext ToolResult(
                    "Blocked unsafe or unsupported URL. Only public http:// and https:// URLs are allowed.",
                    isError = true
                )
            }

            runCatching {
                val jinaText = fetchViaJinaReader(rawUrl)
                if (jinaText.isNotBlank()) {
                    return@withContext ToolResult(truncateOutput(jinaText))
                }

                val directText = fetchDirectCleanText(rawUrl)
                if (directText.isNotBlank()) {
                    return@withContext ToolResult(truncateOutput(directText))
                }

                ToolResult("(Empty page content)")
            }.getOrElse { err ->
                ToolResult("Failed to fetch URL: ${err.message}", isError = true)
            }
        }
    }

    private fun searchGoogleCse(
        query: String,
        apiKey: String,
        cx: String,
        maxResults: Int
    ): List<WebSearchItem> {
        val encodedQ = URLEncoder.encode(query, "UTF-8")
        val encodedCx = URLEncoder.encode(cx, "UTF-8")
        val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
        val url = "https://www.googleapis.com/customsearch/v1?key=$encodedKey&cx=$encodedCx&q=$encodedQ&num=$maxResults"

        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()

        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val items = root["items"]?.jsonArray ?: return@use emptyList()
                items.mapNotNull { el ->
                    val obj = el.jsonObject
                    val link = obj["link"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (!isSafeExternalHttpUrl(link)) return@mapNotNull null
                    WebSearchItem(
                        title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { extractDomain(link) },
                        url = link,
                        snippet = obj["snippet"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty(),
                        domain = extractDomain(link)
                    )
                }.take(maxResults)
            }
        }.getOrDefault(emptyList())
    }

    private fun searchDuckDuckGoHtml(query: String, maxResults: Int): List<WebSearchItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://html.duckduckgo.com/html/?q=$encoded")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val html = resp.body?.string().orEmpty()
                val titles = DDG_TITLE_REGEX.findAll(html).toList()
                val snippets = DDG_SNIPPET_REGEX.findAll(html).toList()
                if (titles.isEmpty()) return@use emptyList()

                titles.mapIndexedNotNull { idx, match ->
                    val resolvedUrl = unwrapDdgRedirect(match.groupValues[1])
                    if (!isSafeExternalHttpUrl(resolvedUrl)) return@mapIndexedNotNull null
                    val cleanTitle = stripHtmlToText(match.groupValues[2]).ifBlank { extractDomain(resolvedUrl) }
                    val snippet = snippets.getOrNull(idx)?.groupValues?.get(1)?.let(::stripHtmlToText).orEmpty()
                    WebSearchItem(
                        title = cleanTitle,
                        url = resolvedUrl,
                        snippet = snippet,
                        domain = extractDomain(resolvedUrl)
                    )
                }.distinctBy { it.url }.take(maxResults)
            }
        }.getOrDefault(emptyList())
    }

    private fun searchWikipediaOpenSearch(query: String, maxResults: Int): List<WebSearchItem> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://en.wikipedia.org/w/api.php?action=opensearch&search=$encoded&limit=$maxResults&namespace=0&format=json")
            .header("User-Agent", USER_AGENT)
            .get()
            .build()

        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonArray
                if (arr.size < 4) return@use emptyList()
                val titles = arr[1].jsonArray
                val descs = arr[2].jsonArray
                val urls = arr[3].jsonArray
                titles.indices.mapNotNull { i ->
                    val u = urls.getOrNull(i)?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (!isSafeExternalHttpUrl(u)) return@mapNotNull null
                    WebSearchItem(
                        title = titles[i].jsonPrimitive.contentOrNull.orEmpty().ifBlank { "Wikipedia" },
                        url = u,
                        snippet = descs.getOrNull(i)?.jsonPrimitive?.contentOrNull.orEmpty(),
                        domain = extractDomain(u)
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchViaJinaReader(url: String): String {
        val req = Request.Builder()
            .url("https://r.jina.ai/$url")
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/plain, text/markdown")
            .get()
            .build()

        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                resp.body?.string()?.trim().orEmpty()
            }
        }.getOrDefault("")
    }

    private fun fetchDirectCleanText(url: String): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "text/html,application/xhtml+xml,text/plain,application/json")
            .get()
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}")
            }
            val source = resp.body?.source() ?: return ""
            source.request(MAX_RAW_BYTES)
            val bytes = source.buffer.readByteArray(minOf(source.buffer.size, MAX_RAW_BYTES))
            val raw = bytes.toString(Charsets.UTF_8)
            val contentType = resp.header("Content-Type").orEmpty()
            return if (contentType.contains("html", ignoreCase = true) || raw.contains("<html", ignoreCase = true)) {
                stripHtmlToText(raw)
            } else {
                raw.trim()
            }
        }
    }

    private fun formatResultsJson(providerUsed: String, results: List<WebSearchItem>): String {
        val payload = buildJsonObject {
            put("provider_used", providerUsed)
            put("results", buildJsonArray {
                results.forEach { item ->
                    add(buildJsonObject {
                        put("title", item.title)
                        put("url", item.url)
                        put("snippet", item.snippet)
                        put("domain", item.domain)
                    })
                }
            })
        }
        return json.encodeToString(payload)
    }

    private data class WebSearchItem(
        val title: String,
        val url: String,
        val snippet: String,
        val domain: String
    )

    companion object {
        const val MAX_FETCH_CHARS = 12_000
        private const val MAX_RAW_BYTES = 512 * 1024L
        private const val USER_AGENT = "ForgeAI-Android/1.0"

        private val json = Json { ignoreUnknownKeys = true }
        private val URL_IN_TEXT_REGEX = Regex("https?://[^\\s)\"'>]+", RegexOption.IGNORE_CASE)
        private val LIVE_QUERY_REGEX = Regex(
            "\\b(latest|today|news|price|pricing|google|search|release|released|current|2026)\\b",
            RegexOption.IGNORE_CASE
        )
        private val IPV4_REGEX = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
        private val STRIP_BLOCKS_REGEX = Regex(
            "<(script|style|noscript|svg|iframe|nav|header|footer)[^>]*>[\\s\\S]*?</\\1>",
            RegexOption.IGNORE_CASE
        )
        private val TAG_REGEX = Regex("<[^>]+>")
        private val DDG_TITLE_REGEX = Regex(
            """<a[^>]*class="result__a"[^>]*href="([^"]+)"[^>]*>(.*?)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )
        private val DDG_SNIPPET_REGEX = Regex(
            """<a[^>]*class="result__snippet"[^>]*>(.*?)</a>""",
            RegexOption.DOT_MATCHES_ALL
        )

        fun shouldAutoEnableWeb(prompt: String): Boolean {
            val clean = prompt.trim()
            if (clean.isEmpty()) return false
            return URL_IN_TEXT_REGEX.containsMatchIn(clean) || LIVE_QUERY_REGEX.containsMatchIn(clean)
        }

        fun isSafeExternalHttpUrl(rawUrl: String): Boolean {
            val trimmed = rawUrl.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) &&
                !trimmed.startsWith("https://", ignoreCase = true)
            ) {
                return false
            }
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase()?.trimEnd('.')?.removePrefix("[")?.removeSuffix("]") ?: return false
            if (host.isEmpty()) return false
            if (host == "localhost" || host == "::1" || host == "0.0.0.0" ||
                host.endsWith(".local") || host.endsWith(".internal")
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

        fun stripHtmlToText(rawHtml: String): String = rawHtml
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

        fun truncateOutput(text: String, maxChars: Int = MAX_FETCH_CHARS): String {
            val clean = text.trim()
            if (clean.length <= maxChars) return clean
            return clean.take(maxChars) + "\n...[truncated]"
        }

        fun extractDomain(url: String): String =
            runCatching { URI(url).host?.removePrefix("www.") ?: url }.getOrDefault(url)

        fun unwrapDdgRedirect(rawUrl: String): String {
            val clean = rawUrl.trim()
            val normalized = if (clean.startsWith("//")) "https:$clean" else clean
            val uddgIdx = normalized.indexOf("uddg=")
            if (uddgIdx >= 0) {
                val encoded = normalized.substring(uddgIdx + 5).substringBefore('&')
                val decoded = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
                if (!decoded.isNullOrBlank()) return decoded
            }
            return normalized
        }

        fun deduplicateCitations(sources: List<ChatCitationSource>): List<ChatCitationSource> {
            val seen = LinkedHashSet<String>()
            val result = mutableListOf<ChatCitationSource>()
            for (src in sources) {
                val normUrl = src.url.trim().trimEnd('/')
                if (normUrl.isBlank() || !isSafeExternalHttpUrl(normUrl)) continue
                if (seen.add(normUrl)) {
                    result.add(
                        src.copy(
                            index = result.size + 1,
                            url = normUrl,
                            domain = src.domain.ifBlank { extractDomain(normUrl) }
                        )
                    )
                }
            }
            return result
        }

        fun extractCitationsFromToolResult(
            toolName: String,
            argumentsJson: String,
            outputText: String
        ): List<ChatCitationSource> {
            val rawName = toolName.substringAfterLast(" · ").trim()
            val out = mutableListOf<ChatCitationSource>()
            when (rawName) {
                "web_search" -> {
                    runCatching {
                        val obj = json.parseToJsonElement(outputText).jsonObject
                        val arr = obj["results"] as? JsonArray ?: return@runCatching
                        arr.forEach { el ->
                            val item = el.jsonObject
                            val url = item["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val snippet = item["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val domain = item["domain"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (isSafeExternalHttpUrl(url)) {
                                out.add(
                                    ChatCitationSource(
                                        index = out.size + 1,
                                        title = title.ifBlank { domain.ifBlank { extractDomain(url) } },
                                        url = url,
                                        domain = domain.ifBlank { extractDomain(url) },
                                        snippet = snippet
                                    )
                                )
                            }
                        }
                    }
                }
                "fetch_url" -> {
                    val url = runCatching {
                        json.parseToJsonElement(argumentsJson).jsonObject["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    }.getOrDefault("")
                    if (isSafeExternalHttpUrl(url)) {
                        val domain = extractDomain(url)
                        out.add(
                            ChatCitationSource(
                                index = 1,
                                title = domain,
                                url = url,
                                domain = domain
                            )
                        )
                    }
                }
                "ask_wiki_question" -> {
                    val repo = runCatching {
                        json.parseToJsonElement(argumentsJson).jsonObject["repoName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    }.getOrDefault("")
                    if (repo.isNotBlank() && '/' in repo) {
                        val url = "https://deepwiki.com/$repo"
                        out.add(
                            ChatCitationSource(
                                index = 1,
                                title = "DeepWiki · $repo",
                                url = url,
                                domain = "deepwiki.com"
                            )
                        )
                    }
                }
            }
            return out
        }
    }
}

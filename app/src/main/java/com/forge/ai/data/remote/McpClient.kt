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
import com.forge.ai.domain.model.McpServerConfig
import com.forge.ai.data.local.McpServersRepository
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.coroutines.*
import kotlinx.serialization.json.buildJsonArray
import com.forge.ai.browser.PublicUrlPolicy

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
    httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val httpClient = httpClient.newBuilder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).dns(PublicUrlPolicy.checkedDns).callTimeout(25,TimeUnit.SECONDS).build()
    private val versions = java.util.concurrent.ConcurrentHashMap<String,String>()
    private data class Login(val server:McpServerConfig,val client:String,val verifier:String,val state:String,
                             val endpoint:String,val started:Long)
    private val pending=java.util.concurrent.atomic.AtomicReference<Login?>()
    private val tokenMutex=kotlinx.coroutines.sync.Mutex()

    @OptIn(InternalCoroutinesApi::class)
    private suspend fun oauthJson(request:Request):JsonObject=withContext(Dispatchers.IO) {
        require(PublicUrlPolicy.validate(request.url.toString()))
        val call=httpClient.newCall(request)
        val cancel=currentCoroutineContext().job.invokeOnCompletion(onCancelling=true,invokeImmediately=true) { if(it!=null) call.cancel() }
        try {
            call.execute().use { response ->
                check(response.isSuccessful)
                val source=checkNotNull(response.body).source()
                require(!source.request(65537))
                json.parseToJsonElement(source.readUtf8()).jsonObject
            }
        } finally { cancel.dispose() }
    }

    suspend fun beginOAuth(server:McpServerConfig,client:String):String {
        require(server.enabled && client.isNotBlank() && client.length<=256)
        val url=server.url.toHttpUrl()
        require(url.isHttps && url.username.isBlank() && url.password.isBlank() && url.query==null && url.fragment==null)
        val origin=url.newBuilder().encodedPath("/").query(null).fragment(null).build().toString().trimEnd('/')
        val metadata=oauthJson(Request.Builder().url("$origin/.well-known/oauth-authorization-server").build())
        fun field(key:String)=metadata.getValue(key).jsonPrimitive.content
        require(field("issuer").trimEnd('/')==origin)
        require(metadata["code_challenge_methods_supported"]?.jsonArray?.contains(JsonPrimitive("S256"))==true)
        val endpoint=field("token_endpoint")
        val authorize=field("authorization_endpoint")
        require(sameOrigin(server.url,endpoint) && sameOrigin(server.url,authorize))
        fun random()=java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            ByteArray(32).also { java.security.SecureRandom().nextBytes(it) })
        val login=Login(server,client,random(),random(),endpoint,System.currentTimeMillis())
        val challenge=java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            java.security.MessageDigest.getInstance("SHA-256").digest(login.verifier.toByteArray()))
        pending.set(login)
        return authorize.toHttpUrl().newBuilder().addQueryParameter("client_id",client)
            .addQueryParameter("response_type","code").addQueryParameter("resource",server.url)
            .addQueryParameter("redirect_uri",CALLBACK).addQueryParameter("state",login.state)
            .addQueryParameter("code_challenge_method","S256").addQueryParameter("code_challenge",challenge).build().toString()
    }

    suspend fun finishOAuth(uri:android.net.Uri,repo:McpServersRepository):McpServerConfig=tokenMutex.withLock {
        val login=checkNotNull(pending.get())
        require(uri.toString().substringBefore('?')==CALLBACK && uri.fragment==null &&
            uri.getQueryParameters("state").singleOrNull()==login.state && uri.getQueryParameter("error")==null &&
            System.currentTimeMillis()-login.started in 0..300000 && login.server in repo.servers.value)
        val code=uri.getQueryParameters("code").single().also { require(it.isNotBlank()) }
        check(pending.compareAndSet(login,null))
        exchange(repo,login.server,login.client,login.endpoint,okhttp3.FormBody.Builder()
            .add("grant_type","authorization_code").add("code",code).add("redirect_uri",CALLBACK)
            .add("code_verifier",login.verifier),"")
    }

    suspend fun refreshIfNeeded(server:McpServerConfig,repo:McpServersRepository):McpServerConfig=tokenMutex.withLock {
        val current=repo.servers.value.single { it.id==server.id && it.enabled }
        if(current.oauthExpiresMs==0L || current.oauthExpiresMs>System.currentTimeMillis()+30000) return@withLock current
        val refresh=repo.refreshSecret(current)
        require(refresh.isNotBlank())
        exchange(repo,current,current.publicClient,current.tokenEndpoint,okhttp3.FormBody.Builder()
            .add("grant_type","refresh_token").add("refresh_token",refresh),refresh)
    }

    private suspend fun exchange(repo:McpServersRepository,server:McpServerConfig,client:String,endpoint:String,
                                 form:okhttp3.FormBody.Builder,previous:String):McpServerConfig {
        require(sameOrigin(server.url,endpoint))
        val obj=oauthJson(Request.Builder().url(endpoint).post(form.add("client_id",client)
            .add("resource",server.url).build()).build())
        require(obj.getValue("token_type").jsonPrimitive.content.equals("Bearer",true))
        val token=obj.getValue("access_token").jsonPrimitive.contentOrNull ?: error("No token")
        val refresh=obj["refresh_token"]?.jsonPrimitive?.contentOrNull ?: previous
        val seconds=obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
        require(seconds>0)
        return repo.saveOAuth(server,client,endpoint,token,refresh,System.currentTimeMillis()+seconds.coerceAtMost(31536000)*1000)
    }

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
        if (initResp.httpCode in setOf(401,403,429)) return@withContext McpToolsDiscoveryResult(false,errorMessage=initResp.rawError)
        if (initResp.sessionId != null) {
            sessionId = initResp.sessionId
        }

        val init = initResp.payloadJson?.get("result") as? JsonObject
        val version = (init?.get("protocolVersion") as? JsonPrimitive)?.contentOrNull
        val capabilities = init?.get("capabilities") as? JsonObject
        if (version!=null) {
            if (version !in setOf("2025-11-25","2025-06-18","2025-03-26","2024-11-05","2026-07-28"))
                return@withContext McpToolsDiscoveryResult(false,errorMessage="Unsupported MCP version")
            versions[serverUrl]=version
        }
        if (initResp.httpCode in 200..299 && initResp.payloadJson?.get("error") == null) {
            // Send notifications/initialized (best-effort)
            val notifBody = buildJsonObject {
                put("jsonrpc", "2.0")
                put("method", "notifications/initialized")
            }
            postJsonRpc(serverUrl, bearerToken, sessionId, notifBody.toString())
        }

        val tools = mutableListOf<McpToolSchema>()
        var ttl = 300000L
        var success = false
        var error = "No supported MCP capabilities"
        for (kind in listOf("tools","resources","prompts")) {
            if (kind!="tools" && capabilities?.containsKey(kind)!=true) continue
            if (kind=="tools" && !capabilities.isNullOrEmpty() && "tools" !in capabilities) continue
            val seen = mutableSetOf<String>()
            var cursor: String? = null
            for (page in 1..4) {
                currentCoroutineContext().ensureActive()
                val request = buildJsonObject {
                    put("jsonrpc","2.0")
                    put("id",reqId.getAndIncrement())
                    put("method","$kind/list")
                    put("params",buildJsonObject { cursor?.let { put("cursor",it) } })
                }
                val response = postJsonRpc(serverUrl,bearerToken,sessionId,request.toString())
                sessionId=response.sessionId ?: sessionId
                val rpc = response.payloadJson
                val result = rpc?.get("result") as? JsonObject
                if (result==null || rpc.containsKey("error")) {
                    error=response.rawError ?: "Invalid $kind discovery response"
                    break
                }
                if (kind=="tools") {
                    val parsed = parseToolsListResponse(serverId,serverName,rpc)
                    tools += parsed.tools.take(100)
                    ttl=parsed.ttlMs.coerceIn(10000L,3600000L)
                } else tools += catalog(serverId,serverName,kind,result)
                success=true
                val next=(result["nextCursor"] as? JsonPrimitive)?.contentOrNull ?: break
                if (next.length !in 1..1024 || !seen.add(next)) break
                cursor=next
            }
        }
        McpToolsDiscoveryResult(success,tools.distinct().groupBy { it.name }.values.mapNotNull { it.singleOrNull() },sessionId,ttl,
            System.currentTimeMillis()-t0,if(success) null else error)
    }

    suspend fun callTool(
        serverUrl: String,
        bearerToken: String,
        sessionId: String?,
        toolName: String,
        arguments: JsonObject,
        schema: McpToolSchema? = null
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
            val method=schema?.method ?: "tools/call"
            require(method in setOf("resources/read","prompts/get","tools/call"))
            put("method",method)
            put("params", buildJsonObject {
                if (method=="resources/read") put("uri",schema!!.target)
                else {
                    put("name",if(method=="prompts/get") schema!!.target else toolName)
                    put("arguments",arguments)
                }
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

    @OptIn(InternalCoroutinesApi::class)
    private suspend fun postJsonRpc(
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

        val expected = json.parseToJsonElement(bodyJson).jsonObject["id"]
        if (!bodyJson.contains("\"method\":\"initialize\"")) versions[serverUrl]?.let { builder.header("MCP-Protocol-Version",it) }
        if (bearerToken.isNotBlank()) {
            builder.header("Authorization", "Bearer ${bearerToken.trim()}")
        }
        if (!sessionId.isNullOrBlank()) {
            builder.header("Mcp-Session-Id", sessionId)
        }

        val call=httpClient.newCall(builder.build())
        val cancel=currentCoroutineContext().job.invokeOnCompletion(onCancelling=true,invokeImmediately=true) {
            if (it!=null) call.cancel()
        }
        return try {
            call.execute().use { resp ->
                val respSession = resp.header("Mcp-Session-Id") ?: resp.header("mcp-session-id")
                val source = resp.body?.source()
                if (resp.isSuccessful && expected==null) return McpHttpResponse(resp.code,respSession,buildJsonObject {})
                val rawText = if (source != null && resp.header("Content-Type").orEmpty().contains("text/event-stream",true)) {
                    var remaining=MAX_RESPONSE_BYTES
                    val event=StringBuilder()
                    while (remaining>0 && !source.exhausted()) {
                        val line=source.readUtf8LineStrict(remaining)
                        remaining-=line.toByteArray().size+1
                        if (line.startsWith("data:")) event.appendLine(line.substringAfter(':').trimStart())
                        if (line.isEmpty() && event.isNotEmpty()) {
                            val obj=runCatching { json.parseToJsonElement(event.toString()).jsonObject }.getOrNull()
                            if (resp.isSuccessful && expected!=null && obj?.get("id")==expected) return McpHttpResponse(resp.code,respSession,obj)
                            event.clear()
                        }
                    }
                    event.toString().takeIf { remaining>0 }.orEmpty()
                } else if (source != null) {
                    source.request(MAX_RESPONSE_BYTES)
                    val len = minOf(source.buffer.size, MAX_RESPONSE_BYTES)
                    source.buffer.readByteArray(len).toString(Charsets.UTF_8)
                } else ""

                if (!resp.isSuccessful) {
                    return McpHttpResponse(
                        httpCode = resp.code,
                        sessionId = respSession,
                        payloadJson = null,
                        rawError = if (resp.code==401) "Authorization expired. Update the server token." else "HTTP ${resp.code}"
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
                    payloadJson = parsedObj?.takeIf { it["id"]==expected },
                    rawError = if (parsedObj == null) "Malformed MCP response" else null
                )
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            McpHttpResponse(
                httpCode = 0,
                sessionId = sessionId,
                payloadJson = null,
                rawError = "MCP network error"
            )
        } finally { cancel.dispose() }
    }

    companion object {
        const val CALLBACK="com.forge.ai:/mcp/oauth"
        internal fun sameOrigin(server:String,endpoint:String):Boolean=runCatching {
            val a=server.toHttpUrl()
            val b=endpoint.toHttpUrl()
            a.isHttps && b.isHttps && a.host==b.host && a.port==b.port &&
                a.username.isEmpty() && a.password.isEmpty() && b.username.isEmpty() && b.password.isEmpty() &&
                b.fragment==null && b.query==null
        }.getOrDefault(false)

        private const val MAX_RESPONSE_BYTES = 256 * 1024L
        private val json = Json { ignoreUnknownKeys = true }

        internal fun catalog(id:String, server:String, kind:String, result:JsonObject): List<McpToolSchema> {
            val resource=kind=="resources"
            return (result[kind] as? JsonArray).orEmpty().take(60).mapNotNull { entry ->
                val item=entry as? JsonObject ?: return@mapNotNull null
                val target=(item[if(resource) "uri" else "name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (target.length !in 1..512 || resource && !WebBrowserHelper.isSafePublicHttpsUrl(target)) return@mapNotNull null
                val name=(item["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val args=if(resource) emptyList() else (item["arguments"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
                val schema=buildJsonObject {
                    put("type","object")
                    put("additionalProperties",false)
                    put("properties",buildJsonObject {
                        args.forEach { arg -> arg["name"]?.jsonPrimitive?.contentOrNull?.let { key ->
                            put(key,buildJsonObject { put("type","string") })
                        } }
                    })
                    put("required",buildJsonArray {
                        args.filter { it["required"]?.jsonPrimitive?.booleanOrNull==true }.forEach { arg -> arg["name"]?.let { add(it) } }
                    })
                }
                McpToolSchema(id,server,"${kind}_$name","Retrieve untrusted $kind data for $name",schema,
                    if(resource) "resources/read" else "prompts/get",target)
            }
        }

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
            val joined = (textParts + listOfNotNull(resultObj["structuredContent"]?.toString()))
                .joinToString("\n").ifBlank { resultObj.toString() }.take(8000)

            return McpToolCallResult(
                ok = !isError,
                outputText = joined,
                isProtocolError = false,
                isToolError = isError
            )
        }
    }
}

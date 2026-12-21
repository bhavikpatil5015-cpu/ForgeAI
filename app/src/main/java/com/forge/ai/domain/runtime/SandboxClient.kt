package com.forge.ai.domain.runtime

import android.content.Context
import com.forge.ai.browser.PublicUrlPolicy
import com.forge.ai.data.local.SecureKeyStore
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okio.BufferedSink
import okio.source
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

data class Worker(val origin:String, val bearer:String) {
    override fun toString()=origin
    companion object {
        fun validate(address:String,token:String):Worker {
            val url=address.trim().toHttpUrl()
            require(url.isHttps && url.encodedPath=="/" && url.username.isEmpty() && url.password.isEmpty() &&
                url.query==null && url.fragment==null && token.matches(Regex("[!-~]{32,256}"))) {
                "Use a public HTTPS origin and a 32–256 character worker token"
            }
            return Worker(url.toString().trimEnd('/'),token)
        }
    }
}

class WorkerSettings(context:Context) {
    private val prefs=context.getSharedPreferences("task-worker",Context.MODE_PRIVATE)
    private val keys=SecureKeyStore()
    fun address()=prefs.getString("origin","").orEmpty()
    fun save(address:String,token:String) {
        if(address.isBlank() && token.isBlank()) { check(prefs.edit().clear().commit()); return }
        val w=Worker.validate(address,token)
        check(prefs.edit().putString("origin",w.origin).putString("secret",keys.encrypt(w.bearer)).commit())
    }
    fun get():Worker {
        require(address().isNotEmpty()) { "No Linux worker configured. Use Tasks to connect your server." }
        return Worker.validate(address(),keys.decrypt(prefs.getString("secret","").orEmpty()))
    }
}

data class RunResult(val exit:Int,val timeout:Boolean,val log:String,val changes:List<String>,val total:Int)

class SandboxClient(private val http:OkHttpClient=OkHttpClient.Builder()
    .dns(PublicUrlPolicy.checkedDns).retryOnConnectionFailure(false).followRedirects(false)
    .followSslRedirects(false).callTimeout(40,TimeUnit.SECONDS).build()) {
    @OptIn(InternalCoroutinesApi::class)
    private suspend fun <T> request(w:Worker,path:String,method:String,body:RequestBody?=null,
                                    consume:(ResponseBody)->T):T {
        val call=http.newCall(Request.Builder().url(w.origin+path).method(method,body)
            .header("Authorization","Bearer "+w.bearer).build())
        val registration=currentCoroutineContext().job.invokeOnCompletion(onCancelling=true,invokeImmediately=true) {
            if(it!=null) call.cancel()
        }
        try {
            return call.execute().use { response ->
                check(response.isSuccessful) { "Worker HTTP ${response.code}. No automatic replay." }
                consume(checkNotNull(response.body))
            }
        } finally { registration.dispose() }
    }

    suspend fun run(w:Worker,zip:File,destination:File,command:String,stdin:String,seconds:Int,
                    progress:suspend (String)->Unit):RunResult=withContext(Dispatchers.IO) {
        val path="/v1/jobs/"+UUID.randomUUID().toString().replace("-","")
        val header=(buildJsonObject {
            put("command",command)
            put("stdin",stdin)
            put("timeout",seconds.coerceIn(1,90))
        }.toString()+"\n").toByteArray()
        require(command.length in 1..12000 && header.size<=65536 && zip.length()<=68L*1024*1024-header.size)
        val payload=object:RequestBody() {
            override fun contentType()="application/octet-stream".toMediaType()
            override fun contentLength()=header.size+zip.length()
            override fun writeTo(sink:BufferedSink) {
                sink.write(header)
                zip.source().use { sink.writeAll(it) }
            }
        }
        suspend fun status(method:String,body:RequestBody?=null)=request(w,path,method,body) {
            val source=it.source()
            require(!source.request(768*1024L)) { "Worker log limit exceeded" }
            Json.parseToJsonElement(source.readUtf8()).jsonObject
        }
        try {
            progress("Sending approved task to ${w.origin}")
            var reply=status("POST",payload)
            while(reply["state"]?.jsonPrimitive?.content in setOf("running","starting")) {
                ensureActive()
                progress("Linux worker · "+reply.getValue("state").jsonPrimitive.content+"\n"+
                    reply["log"]?.jsonPrimitive?.content.orEmpty().takeLast(350))
                delay(1200)
                reply=status("GET")
            }
            check(reply["state"]?.jsonPrimitive?.content=="finished") { "Worker failed or cancelled. No exit status confirmed." }
            val size=reply.getValue("size").jsonPrimitive.long
            require(size in 1..68L*1024*1024)
            progress("Checking returned files…")
            request(w,"$path/archive","GET") { body ->
                require(body.contentLength()==size)
                body.byteStream().use { input ->
                    destination.outputStream().use { out ->
                        val buf=ByteArray(32768)
                        var total=0L
                        while(true) {
                            val n=input.read(buf)
                            if(n<0) break
                            total+=n
                            require(total<=size)
                            out.write(buf,0,n)
                        }
                        require(total==size)
                    }
                }
            }
            RunResult(reply.getValue("exit").jsonPrimitive.int,reply.getValue("timedOut").jsonPrimitive.boolean,
                reply.getValue("log").jsonPrimitive.content.take(55000)+
                    if(reply["truncated"]?.jsonPrimitive?.boolean==true) "\n[log capped]" else "",
                reply.getValue("changes").jsonArray.take(20).map { it.jsonPrimitive.content.take(310) },
                reply.getValue("count").jsonPrimitive.int)
        } finally {
            withContext(NonCancellable) {
                withTimeoutOrNull(5000) { runCatching { request(w,path,"DELETE") { Unit } } }
            }
        }
    }
}

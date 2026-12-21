package com.forge.ai.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.util.Base64
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream

data class BrowserActionOutcome(
    val url: String,
    val title: String,
    val summary: String,
    val errorCount: Int = 0
)

class WebViewBrowserEngine(private val context: Context,private val helper:com.forge.ai.domain.tools.WebBrowserHelper) {

    private val json = Json { ignoreUnknownKeys = true }
    private var webView: WebView? = null
    private var pageLoadDeferred: CompletableDeferred<Unit>? = null
    private var lastUrl: String = ""
    private var lastTextHash: Int = 0
    private var pageErrors: Int = 0

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun getOrCreateWebView(): WebView = withContext(Dispatchers.Main) {
        webView?.let { return@withContext it }

        val wv = WebView(context.applicationContext).apply {
            settings.javaScriptEnabled = true
            // All remote bytes arrive through the checked, redirect-limited HTTP client.
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = true
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            settings.loadsImagesAutomatically = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.userAgentString =
                "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

            // Offscreen layout dimensions so getBoundingClientRect() works reliably
            measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, 1080, 1920)

            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    return WebResourceResponse("text/plain","UTF-8",ByteArrayInputStream(ByteArray(0)))
                }

                override fun shouldOverrideUrlLoading(view:WebView?,request:WebResourceRequest?) = true

                override fun onPageFinished(view: WebView?, url: String?) {
                    pageLoadDeferred?.complete(Unit)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    if (request?.isForMainFrame == true) {
                        pageErrors++
                        pageLoadDeferred?.complete(Unit)
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    // Automatic crash recovery: discard dead WebView cleanly
                    webView = null
                    pageLoadDeferred?.complete(Unit)
                    return true
                }
            }
        }
        webView = wv
        wv
    }

    suspend fun navigate(url: String, waitForIdle: Boolean = true, timeoutMs: Long = 15_000L): BrowserActionOutcome {
        require(withContext(Dispatchers.IO) { PublicUrlPolicy.validate(url) }) {
            "Unsafe browser destination"
        }
        val page = helper.fetchPages(listOf(url),includeMarkup=true).singleOrNull()
            ?: error("Destination or redirect could not be loaded")
        pageErrors = 0
        val wv = getOrCreateWebView()
        val deferred = CompletableDeferred<Unit>()
        pageLoadDeferred = deferred
        val policy = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; form-action 'none'; base-uri 'none'; frame-src 'none'\">"
        try {
            withContext(Dispatchers.Main) {
                wv.loadDataWithBaseURL(null,policy+page.markup.orEmpty(),"text/html","UTF-8",null)
            }
            withTimeout(timeoutMs) { deferred.await() }
            if(waitForIdle) settle()
            check(pageErrors==0 && webView===wv) { "Document failed to load" }
        } finally {
            pageLoadDeferred=null
            withContext(kotlinx.coroutines.NonCancellable+Dispatchers.Main) { wv.stopLoading() }
        }
        lastUrl=page.url
        lastTextHash=0
        observed=emptyList()
        return BrowserActionOutcome(lastUrl,page.title,"Loaded isolated document ${page.title} ($lastUrl)")
    }

    private var observed = emptyList<DomNode>()
    private suspend fun settle(): String {
        var previous=""
        repeat(12) {
            delay(120)
            val state=evaluateJs("""document.readyState==='complete' && !document.querySelector('[aria-busy="true"]') ?
                JSON.stringify([location.href,document.body?.innerText?.slice(0,5000),document.querySelectorAll('*').length,
                [...document.querySelectorAll(':checked,[aria-expanded=true]')].slice(0,40).map(e=>e.outerHTML.slice(0,80))]):null""")
            if(state!="null" && state==previous) return state
            previous=state
        }
        error("Page is still changing. Inspect again.")
    }

    suspend fun target(id:Int):DomNode {
        val old=observed.singleOrNull { it.id==id } ?: error("Take a new browser snapshot first")
        val fresh=DomBridgeScripts.parseDomSnapshot(evaluateJs(DomBridgeScripts.SNAPSHOT_SCRIPT))
        return DomBridgeScripts.recover(old,fresh.nodes) ?: error("Target changed or ambiguous. Inspect again.")
    }

    suspend fun snapshot(includeScreenshot: Boolean = false): Pair<DomSnapshot, String?> {
        val raw = evaluateJs(DomBridgeScripts.SNAPSHOT_SCRIPT)
        val snap = runCatching { DomBridgeScripts.parseDomSnapshot(raw) }
            .getOrElse { DomSnapshot(title = "", url = lastUrl, text = raw.take(1500)) }

        observed=snap.nodes
        val newHash = snap.text.hashCode()
        val deltaText = if (lastUrl.isNotBlank() && newHash == lastTextHash && snap.text.isNotEmpty()) {
            "(Page text unchanged since last snapshot)"
        } else {
            lastTextHash = newHash
            snap.text
        }

        val jpegBase64 = if (includeScreenshot) captureViewportJpegBase64() else null
        return snap.copy(url=lastUrl,text = deltaText) to jpegBase64
    }

    suspend fun click(nodeId:Int): BrowserActionOutcome {
        val before=settle()
        val result=parseOkResult(evaluateJs(DomBridgeScripts.clickScript(nodeId)))
        val changed=result.first && settle()!=before
        observed=emptyList()
        return BrowserActionOutcome(lastUrl,"",if(changed) "Page state changed. Inspect the new snapshot."
            else "No change verified. Do not repeat automatically.",if(changed) 0 else 1)
    }

    suspend fun type(nodeId:Int,text:String,submit:Boolean): BrowserActionOutcome {
        val result=parseOkResult(evaluateJs(DomBridgeScripts.typeScript(nodeId,text,submit)))
        val value=kotlinx.serialization.json.JsonPrimitive(text)
        delay(180)
        observed=emptyList()
        val ok=result.first && evaluateJs("""document.querySelector('[data-forge-id="$nodeId"]')?.value===$value""")=="true"
        return BrowserActionOutcome(lastUrl,"",if(ok) "Field value verified locally" else "Field unchanged or unverified",if(ok) 0 else 1)
    }

    suspend fun scroll(direction:String,amount:Int): BrowserActionOutcome {
        val ok=parseOkResult(evaluateJs(DomBridgeScripts.scrollScript(direction,amount.coerceIn(1,3000)))).first
        return BrowserActionOutcome(lastUrl,"",if(ok) "Viewport moved" else "Scroll boundary reached",if(ok) 0 else 1)
    }

    suspend fun extract(target: String): String {
        val raw = evaluateJs(DomBridgeScripts.extractScript(target))
        val unquoted = raw.trim().let {
            if (it.startsWith("\"") && it.endsWith("\"")) {
                runCatching { json.decodeFromString<String>(it) }.getOrDefault(it)
            } else it
        }
        return unquoted.take(6500)
    }

    private suspend fun evaluateJs(script: String): String = withContext(Dispatchers.Main) {
        val wv = getOrCreateWebView()
        val deferred = CompletableDeferred<String>()
        wv.evaluateJavascript(script) { value ->
            deferred.complete(value ?: "")
        }
        withTimeout(10_000L) { deferred.await() }
    }

    private suspend fun captureViewportJpegBase64(): String? = withContext(Dispatchers.Main) {
        val wv = webView ?: return@withContext null
        runCatching {
            val bmp = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.scale(0.5f, 0.5f)
            wv.draw(canvas)
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 70, out)
            bmp.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun parseOkResult(raw: String): Pair<Boolean, String> {
        return runCatching {
            val unquoted = if (raw.startsWith("\"") && raw.endsWith("\"")) {
                json.decodeFromString<String>(raw)
            } else raw
            val obj = json.parseToJsonElement(unquoted).jsonObject
            val ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false
            val err = obj["error"]?.jsonPrimitive?.contentOrNull.orEmpty()
            ok to err
        }.getOrDefault(false to raw)
    }

    suspend fun clearIsolatedStateAndDestroy() = withContext(Dispatchers.Main) {
        webView?.apply {
            stopLoading()
            (parent as? android.view.ViewGroup)?.removeView(this)
            clearHistory()
            removeAllViews()
            destroy()
        }
        webView = null
        lastUrl = ""
        lastTextHash = 0
    }
}

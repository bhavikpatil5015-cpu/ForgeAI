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

data class BrowserActionOutcome(
    val url: String,
    val title: String,
    val summary: String,
    val errorCount: Int = 0
)

class WebViewBrowserEngine(private val context: Context) {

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
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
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
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "Only http:// and https:// URLs are allowed."
        }
        pageErrors = 0
        val wv = getOrCreateWebView()
        val deferred = CompletableDeferred<Unit>()
        pageLoadDeferred = deferred

        withContext(Dispatchers.Main) {
            wv.loadUrl(url)
        }

        if (waitForIdle) {
            runCatching {
                withTimeout(timeoutMs) { deferred.await() }
            }
            delay(450L) // Settle barrier for post-load JS hydration
        }

        val finalUrl = withContext(Dispatchers.Main) { wv.url ?: url }
        val title = withContext(Dispatchers.Main) { wv.title.orEmpty() }
        lastUrl = finalUrl
        return BrowserActionOutcome(
            url = finalUrl,
            title = title,
            summary = "Loaded '$title' ($finalUrl)",
            errorCount = pageErrors
        )
    }

    suspend fun snapshot(includeScreenshot: Boolean = false): Pair<DomSnapshot, String?> {
        val raw = evaluateJs(DomBridgeScripts.SNAPSHOT_SCRIPT)
        val snap = runCatching { DomBridgeScripts.parseDomSnapshot(raw) }
            .getOrElse { DomSnapshot(title = "", url = lastUrl, text = raw.take(1500)) }

        val newHash = snap.text.hashCode()
        val deltaText = if (snap.url == lastUrl && newHash == lastTextHash && snap.text.isNotEmpty()) {
            "(Page text unchanged since last snapshot)"
        } else {
            lastUrl = snap.url
            lastTextHash = newHash
            snap.text
        }

        val jpegBase64 = if (includeScreenshot) captureViewportJpegBase64() else null
        return snap.copy(text = deltaText) to jpegBase64
    }

    suspend fun click(nodeId: Int): BrowserActionOutcome {
        val raw = evaluateJs(DomBridgeScripts.clickScript(nodeId))
        val parsed = parseOkResult(raw)
        delay(650L) // Settle barrier after click
        val wv = getOrCreateWebView()
        val currentUrl = withContext(Dispatchers.Main) { wv.url ?: lastUrl }
        val title = withContext(Dispatchers.Main) { wv.title.orEmpty() }
        val urlChanged = currentUrl != lastUrl
        lastUrl = currentUrl
        return BrowserActionOutcome(
            url = currentUrl,
            title = title,
            summary = if (parsed.first) {
                "Clicked [$nodeId]" + if (urlChanged) " -> navigated to $currentUrl" else " (DOM updated)"
            } else {
                "Click failed: ${parsed.second}"
            },
            errorCount = if (parsed.first) 0 else 1
        )
    }

    suspend fun type(nodeId: Int, text: String, submit: Boolean): BrowserActionOutcome {
        val raw = evaluateJs(DomBridgeScripts.typeScript(nodeId, text, submit))
        val parsed = parseOkResult(raw)
        if (submit) delay(750L) else delay(250L)
        val wv = getOrCreateWebView()
        val currentUrl = withContext(Dispatchers.Main) { wv.url ?: lastUrl }
        val title = withContext(Dispatchers.Main) { wv.title.orEmpty() }
        lastUrl = currentUrl
        return BrowserActionOutcome(
            url = currentUrl,
            title = title,
            summary = if (parsed.first) {
                "Typed into [$nodeId]" + if (submit) " and submitted" else ""
            } else {
                "Type failed: ${parsed.second}"
            },
            errorCount = if (parsed.first) 0 else 1
        )
    }

    suspend fun scroll(direction: String, amount: Int): BrowserActionOutcome {
        val raw = evaluateJs(DomBridgeScripts.scrollScript(direction, amount))
        delay(400L)
        val wv = getOrCreateWebView()
        val currentUrl = withContext(Dispatchers.Main) { wv.url ?: lastUrl }
        val title = withContext(Dispatchers.Main) { wv.title.orEmpty() }
        return BrowserActionOutcome(
            url = currentUrl,
            title = title,
            summary = "Scrolled $direction ($amount px): $raw"
        )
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

    suspend fun inspectNodeLabel(nodeId: Int): String {
        val script = "(function(){ const el = document.querySelector('[data-forge-id=\"$nodeId\"]'); return el ? (el.innerText || el.getAttribute('aria-label') || el.value || '') : ''; })();"
        return evaluateJs(script).trim().trim('"')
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
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        }
        webView?.apply {
            stopLoading()
            loadUrl("about:blank")
            clearHistory()
            removeAllViews()
            destroy()
        }
        webView = null
        lastUrl = ""
        lastTextHash = 0
    }
}

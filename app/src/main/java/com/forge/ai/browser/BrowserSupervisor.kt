package com.forge.ai.browser

import android.content.Context
import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout

data class BrowserConfirmationRequest(
    val actionTitle: String,
    val details: String
)

class BrowserSupervisor(
    private val context: Context,
    private val helper:com.forge.ai.domain.tools.WebBrowserHelper,
    private val cdpClient: CdpBrowserClient = CdpBrowserClient()
) {
    private val mutex=kotlinx.coroutines.sync.Mutex()
    private val tabs=mutableMapOf<Int,WebViewBrowserEngine>()
    private var active=1
    private val webViewEngine get()=tabs.getOrPut(active) { WebViewBrowserEngine(context,helper) }
    private val owner=MutableStateFlow("")
    val session=owner.asStateFlow()

    suspend fun <T> scoped(id:String, block:suspend ()->T):T = mutex.withLock {
        if(owner.value!=id) {
            destroyTabs()
            owner.value=id
        }
        block()
    }

    suspend fun tab(number:Int):String {
        require(number in 1..3)
        active=number
        _activeWebView.value=webViewEngine.getOrCreateWebView()
        return "Selected tab $active. Open tabs: ${tabs.keys.sorted()}"
    }

    private val _activeWebView = MutableStateFlow<WebView?>(null)
    val activeWebView: StateFlow<WebView?> = _activeWebView.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<BrowserConfirmationRequest?>(null)
    val pendingConfirmation: StateFlow<BrowserConfirmationRequest?> = _pendingConfirmation.asStateFlow()

    @Volatile private var confirmationDeferred: CompletableDeferred<Boolean>? = null

    suspend fun navigate(url:String,waitForIdle:Boolean=true):BrowserActionOutcome {
        require(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PublicUrlPolicy.validate(url) })
        check(requestUserConfirmation("Open browser page","Tab $active · $url")) { "Navigation declined" }
        _activeWebView.value=webViewEngine.getOrCreateWebView()
        return webViewEngine.navigate(url,waitForIdle)
    }

    suspend fun snapshot(includeScreenshot:Boolean=false):Pair<DomSnapshot,String?> {
        val result=webViewEngine.snapshot(includeScreenshot)
        check(result.first.url.isNotBlank()) { "Navigate before inspecting this tab" }
        return result
    }

    suspend fun click(nodeId:Int):BrowserActionOutcome {
        val node=webViewEngine.target(nodeId)
        if(node.href.isNotBlank()) {
            val base=webViewEngine.snapshot().first.url
            return navigate(java.net.URI(base).resolve(node.href).toString())
        }
        check(requestUserConfirmation("Confirm browser click","Tab $active · ${node.role} · ${node.label}")) { "Click declined" }
        val fresh=webViewEngine.target(nodeId)
        check(node.copy(id=fresh.id,rect=fresh.rect)==fresh)
        return webViewEngine.click(fresh.id)
    }

    suspend fun type(nodeId:Int,text:String,submit:Boolean):BrowserActionOutcome {
        require(com.forge.ai.domain.model.MemoryPromptFormatter.safe(text)) { "Sensitive input is unsupported" }
        require(!submit && text.length in 1..1500) { "Submissions are unavailable in isolated documents" }
        val node=webViewEngine.target(nodeId)
        check(requestUserConfirmation("Confirm field change","Tab $active · ${node.label} · $text")) { "Change declined" }
        return webViewEngine.type(webViewEngine.target(nodeId).id,text,false)
    }
    suspend fun scroll(direction:String,amount:Int)=webViewEngine.scroll(direction,amount)
    suspend fun extract(target:String)=webViewEngine.extract(target)

    private suspend fun requestUserConfirmation(actionTitle: String, details: String): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        confirmationDeferred = deferred
        _pendingConfirmation.value = BrowserConfirmationRequest(actionTitle, details)
        return try { withTimeoutOrNull(60000) { deferred.await() } ?: false }
        finally {
            confirmationDeferred=null
            _pendingConfirmation.value=null
        }
    }

    fun resolveConfirmation(approved: Boolean) {
        confirmationDeferred?.complete(approved)
        _pendingConfirmation.value = null
    }

    suspend fun cleanup() = mutex.withLock { destroyTabs() }

    private suspend fun destroyTabs() {
        _activeWebView.value=null
        owner.value=""
        cdpClient.close()
        tabs.values.forEach { it.clearIsolatedStateAndDestroy() }
        tabs.clear()
        active=1
    }
}

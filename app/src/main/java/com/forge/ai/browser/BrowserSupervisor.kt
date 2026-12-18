package com.forge.ai.browser

import android.content.Context
import android.webkit.WebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeout

data class BrowserConfirmationRequest(
    val actionTitle: String,
    val details: String
)

class BrowserSupervisor(
    context: Context,
    private val cdpClient: CdpBrowserClient = CdpBrowserClient()
) {
    private val webViewEngine = WebViewBrowserEngine(context)

    private val _activeWebView = MutableStateFlow<WebView?>(null)
    val activeWebView: StateFlow<WebView?> = _activeWebView.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<BrowserConfirmationRequest?>(null)
    val pendingConfirmation: StateFlow<BrowserConfirmationRequest?> = _pendingConfirmation.asStateFlow()

    private var confirmationDeferred: CompletableDeferred<Boolean>? = null

    suspend fun navigate(
        url: String,
        waitForIdle: Boolean = true,
        cdpEndpointUrl: String = ""
    ): BrowserActionOutcome = withRetry {
        if (cdpEndpointUrl.isNotBlank() && cdpClient.connectIfReachable(cdpEndpointUrl)) {
            cdpClient.navigate(url)
            val title = runCatching { cdpClient.evaluate("document.title || ''") }.getOrDefault("")
            val finalUrl = runCatching { cdpClient.evaluate("window.location.href || '$url'") }.getOrDefault(url)
            return@withRetry BrowserActionOutcome(finalUrl, title, "Loaded '$title' via CDP ($finalUrl)")
        }
        val wv = webViewEngine.getOrCreateWebView()
        _activeWebView.value = wv
        webViewEngine.navigate(url, waitForIdle)
    }

    suspend fun snapshot(includeScreenshot: Boolean = false, cdpEndpointUrl: String = ""): Pair<DomSnapshot, String?> =
        withRetry {
            if (cdpEndpointUrl.isNotBlank() && cdpClient.connectIfReachable(cdpEndpointUrl)) {
                val raw = cdpClient.evaluate(DomBridgeScripts.SNAPSHOT_SCRIPT)
                return@withRetry DomBridgeScripts.parseDomSnapshot(raw) to null
            }
            val wv = webViewEngine.getOrCreateWebView()
            _activeWebView.value = wv
            webViewEngine.snapshot(includeScreenshot)
        }

    suspend fun click(nodeId: Int): BrowserActionOutcome {
        val label = runCatching { webViewEngine.inspectNodeLabel(nodeId) }.getOrDefault("")
        if (DomBridgeScripts.isIrreversibleLabel(label)) {
            val approved = requestUserConfirmation(
                actionTitle = "Confirm browser action",
                details = "Agent wants to click '$label' (node #$nodeId)."
            )
            if (!approved) {
                return BrowserActionOutcome("", "", "Action cancelled by user.", errorCount = 1)
            }
        }
        return withRetry { webViewEngine.click(nodeId) }
    }

    suspend fun type(nodeId: Int, text: String, submit: Boolean): BrowserActionOutcome {
        if (submit) {
            val label = runCatching { webViewEngine.inspectNodeLabel(nodeId) }.getOrDefault("")
            if (DomBridgeScripts.isIrreversibleLabel(label) || text.contains("@") && submit) {
                val approved = requestUserConfirmation(
                    actionTitle = "Confirm form submission",
                    details = "Agent wants to submit text into '$label' (node #$nodeId)."
                )
                if (!approved) {
                    return BrowserActionOutcome("", "", "Submission cancelled by user.", errorCount = 1)
                }
            }
        }
        return withRetry { webViewEngine.type(nodeId, text, submit) }
    }

    suspend fun scroll(direction: String, amount: Int): BrowserActionOutcome =
        withRetry { webViewEngine.scroll(direction, amount) }

    suspend fun extract(target: String, cdpEndpointUrl: String = ""): String = withRetry {
        if (cdpEndpointUrl.isNotBlank() && cdpClient.connectIfReachable(cdpEndpointUrl)) {
            return@withRetry cdpClient.evaluate(DomBridgeScripts.extractScript(target))
        }
        webViewEngine.extract(target)
    }

    private suspend fun requestUserConfirmation(actionTitle: String, details: String): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        confirmationDeferred = deferred
        _pendingConfirmation.value = BrowserConfirmationRequest(actionTitle, details)
        return runCatching {
            withTimeout(60_000L) { deferred.await() }
        }.getOrDefault(false).also {
            _pendingConfirmation.value = null
            confirmationDeferred = null
        }
    }

    fun resolveConfirmation(approved: Boolean) {
        confirmationDeferred?.complete(approved)
        _pendingConfirmation.value = null
    }

    suspend fun cleanup() {
        cdpClient.close()
        webViewEngine.clearIsolatedStateAndDestroy()
        _activeWebView.value = null
    }

    private suspend fun <T> withRetry(
        maxAttempts: Int = 2,
        timeoutMs: Long = 15_000L,
        block: suspend () -> T
    ): T {
        var lastErr: Throwable? = null
        var delayMs = 400L
        repeat(maxAttempts) { attempt ->
            try {
                return withTimeout(timeoutMs) { block() }
            } catch (t: Throwable) {
                lastErr = t
                if (attempt < maxAttempts - 1) {
                    delay(delayMs)
                    delayMs *= 2
                }
            }
        }
        throw lastErr ?: IllegalStateException("Browser action failed")
    }
}

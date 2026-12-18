package com.forge.ai

import com.forge.ai.domain.model.AgentProject
import com.forge.ai.domain.tools.WebBrowserHelper
import com.forge.ai.ui.components.extractThinkingBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForgeBuilderUpgradeTest {

    @Test
    fun `AgentProject tracks versions and supports undo`() {
        val v1 = AgentProject().withNewVersion("FreshFruit", "<html>v1</html>")
        assertEquals(1, v1.latestVersion?.version)
        assertFalse(v1.canUndo)

        val v2 = v1.withNewVersion("FreshFruit Green", "<html>v2</html>")
        assertEquals(2, v2.latestVersion?.version)
        assertTrue(v2.canUndo)

        val reverted = v2.undoLastVersion()
        assertEquals(1, reverted.latestVersion?.version)
        assertEquals("<html>v1</html>", reverted.latestVersion?.html)
        assertFalse(reverted.canUndo)
    }

    @Test
    fun `extractThinkingBlock parses closed and streaming think tags`() {
        val closed = "<think>Planning CSS grid\nAdding cart state</think>\n```html\n<!DOCTYPE html></html>\n```"
        val parsed = extractThinkingBlock(closed)
        assertFalse(parsed.isThinkingInProgress)
        assertTrue(parsed.thinkingText.contains("Planning CSS grid"))
        assertTrue(parsed.visibleMarkdown.contains("<!DOCTYPE html>"))

        val streaming = "<think>Drafting layout..."
        val streamingParsed = extractThinkingBlock(streaming)
        assertTrue(streamingParsed.isThinkingInProgress)
        assertEquals("Drafting layout...", streamingParsed.thinkingText)
        assertEquals("", streamingParsed.visibleMarkdown)
    }

    @Test
    fun `WebBrowserHelper blocks private IPs and local URLs and extracts clean text`() {
        assertTrue(WebBrowserHelper.isSafePublicHttpsUrl("https://developer.mozilla.org/en-US/"))
        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("http://example.com"))
        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("file:///etc/passwd"))
        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("https://localhost:8787"))
        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("https://127.0.0.1/admin"))
        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("https://192.168.1.10"))
        assertFalse(WebBrowserHelper.isSafePublicHttpsUrl("https://10.0.0.5"))

        val html = """
            <html>
              <head><title>Fruit Guide</title><script>alert('xss')</script><style>body{color:red}</style></head>
              <body><h1>Seasonal Apples</h1><p>Crisp &amp; fresh.</p></body>
            </html>
        """.trimIndent()
        val source = WebBrowserHelper.extractReadableText(html, "https://example.com/fruits")
        assertEquals("Fruit Guide", source.title)
        assertTrue(source.readableText.contains("Seasonal Apples"))
        assertTrue(source.readableText.contains("Crisp & fresh."))
        assertFalse(source.readableText.contains("alert"))
    }
}

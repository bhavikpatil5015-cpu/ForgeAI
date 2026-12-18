package com.forge.ai

import com.forge.ai.domain.model.ChatCitationSource
import com.forge.ai.domain.tools.WebTools
import com.forge.ai.ui.components.humanizeToolLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebToolsTest {

    @Test
    fun `SSRF guard rejects loopback private link-local and non-http schemes`() {
        assertFalse(WebTools.isSafeExternalHttpUrl("http://localhost:8765/exec"))
        assertFalse(WebTools.isSafeExternalHttpUrl("http://127.0.0.1:8080"))
        assertFalse(WebTools.isSafeExternalHttpUrl("http://192.168.1.1/admin"))
        assertFalse(WebTools.isSafeExternalHttpUrl("http://10.0.0.5/internal"))
        assertFalse(WebTools.isSafeExternalHttpUrl("http://172.16.0.1/status"))
        assertFalse(WebTools.isSafeExternalHttpUrl("http://169.254.169.254/latest/meta-data/"))
        assertFalse(WebTools.isSafeExternalHttpUrl("http://[::1]:8000/"))
        assertFalse(WebTools.isSafeExternalHttpUrl("file:///etc/passwd"))

        assertTrue(WebTools.isSafeExternalHttpUrl("https://kotlinlang.org/docs/home.html"))
        assertTrue(WebTools.isSafeExternalHttpUrl("http://example.com/article"))
    }

    @Test
    fun `autonomous web trigger detects urls and live queries while skipping casual chat`() {
        assertTrue(WebTools.shouldAutoEnableWeb("Summarize https://developer.android.com/compose"))
        assertTrue(WebTools.shouldAutoEnableWeb("What is the latest Kotlin release?"))
        assertTrue(WebTools.shouldAutoEnableWeb("Check current GPU price today"))
        assertTrue(WebTools.shouldAutoEnableWeb("Any AI news in 2026?"))

        assertFalse(WebTools.shouldAutoEnableWeb("hello"))
        assertFalse(WebTools.shouldAutoEnableWeb("explain recursion in kotlin"))
        assertFalse(WebTools.shouldAutoEnableWeb("write a haiku about rain"))
    }

    @Test
    fun `html cleanup strips scripts styles nav and respects truncation cap`() {
        val html = """
            <html>
              <head><style>body { color: red; }</style></head>
              <body>
                <nav>Home | About</nav>
                <script>alert('xss')</script>
                <main><h1>ForgeAI &amp; Kotlin</h1><p>Clean readable content.</p></main>
              </body>
            </html>
        """.trimIndent()

        val cleaned = WebTools.stripHtmlToText(html)
        assertEquals("ForgeAI & Kotlin Clean readable content.", cleaned)

        val oversized = "a".repeat(WebTools.MAX_FETCH_CHARS + 500)
        val truncated = WebTools.truncateOutput(oversized)
        assertTrue(truncated.endsWith("\n...[truncated]"))
        assertTrue(truncated.length <= WebTools.MAX_FETCH_CHARS + 20)
    }

    @Test
    fun `deduplicates citation urls formats domains and humanizes web labels`() {
        val deduped = WebTools.deduplicateCitations(
            listOf(
                ChatCitationSource(1, "Kotlin Docs", "https://www.kotlinlang.org/docs/", ""),
                ChatCitationSource(2, "Kotlin Duplicate", "https://www.kotlinlang.org/docs", ""),
                ChatCitationSource(3, "Blocked Local", "http://127.0.0.1:8080/secret", "127.0.0.1"),
                ChatCitationSource(4, "DeepWiki", "https://deepwiki.com/facebook/react", "deepwiki.com")
            )
        )
        assertEquals(2, deduped.size)
        assertEquals(1, deduped[0].index)
        assertEquals("kotlinlang.org", deduped[0].domain)
        assertEquals(2, deduped[1].index)
        assertEquals("deepwiki.com", deduped[1].domain)

        assertEquals(
            "Searched \"kotlin 2.2\"",
            humanizeToolLabel("Web · web_search", """{"query":"kotlin 2.2"}""")
        )
        assertEquals(
            "Read kotlinlang.org",
            humanizeToolLabel("Web · fetch_url", """{"url":"https://www.kotlinlang.org/docs"}""")
        )
        assertEquals(
            "GitHub · search repositories",
            humanizeToolLabel("GitHub Official · search_repositories", "{}")
        )
    }
}

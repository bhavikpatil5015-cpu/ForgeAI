package com.forge.ai

import com.forge.ai.domain.model.ChatCitationSource
import com.forge.ai.domain.tools.LiveWebSearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveWebSearchTest {

    @Test
    fun `parseDuckDuckGoHtml extracts valid public https results and ignores ads or local links`() {
        val sampleHtml = """
            <div class="result">
              <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fkotlinlang.org%2Fdocs%2Fhome.html">Kotlin Docs</a>
              <a class="result__snippet">Official <b>Kotlin</b> programming language documentation.</a>
            </div>
            <div class="result">
              <a class="result__a" href="https://duckduckgo.com/y.js?ad_provider=test">Sponsored Ad</a>
              <a class="result__snippet">Buy stuff</a>
            </div>
            <div class="result">
              <a class="result__a" href="https://127.0.0.1/admin">Local Admin</a>
              <a class="result__snippet">Should be blocked</a>
            </div>
        """.trimIndent()

        val hits = LiveWebSearchEngine.parseDuckDuckGoHtml(sampleHtml)
        assertEquals(1, hits.size)
        assertEquals("Kotlin Docs", hits[0].title)
        assertEquals("https://kotlinlang.org/docs/home.html", hits[0].url)
        assertEquals("kotlinlang.org", hits[0].domain)
        assertTrue(hits[0].snippet.contains("Official Kotlin"))
    }

    @Test
    fun `parseWikipediaJson extracts search hits cleanly`() {
        val json = """
            {
              "query": {
                "search": [
                  { "title": "Jetpack Compose", "snippet": "A modern <span>Android</span> UI toolkit." }
                ]
              }
            }
        """.trimIndent()

        val hits = LiveWebSearchEngine.parseWikipediaJson(json)
        assertEquals(1, hits.size)
        assertEquals("Jetpack Compose", hits[0].title)
        assertEquals("https://en.wikipedia.org/wiki/Jetpack_Compose", hits[0].url)
        assertEquals("A modern Android UI toolkit.", hits[0].snippet)
    }

    @Test
    fun `buildCitationContext formats numbered sources and citation instructions`() {
        val ctx = LiveWebSearchEngine.buildCitationContext(
            listOf(
                ChatCitationSource(1, "Kotlin Docs", "https://kotlinlang.org", "kotlinlang.org") to "Kotlin is concise.",
                ChatCitationSource(2, "Compose", "https://developer.android.com", "developer.android.com") to "Declarative UI."
            )
        )
        assertTrue(ctx.contains("[1] Kotlin Docs (kotlinlang.org) - https://kotlinlang.org"))
        assertTrue(ctx.contains("Kotlin is concise."))
        assertTrue(ctx.contains("[2] Compose (developer.android.com) - https://developer.android.com"))
        assertTrue(ctx.contains("Cite supporting facts inline with [1], [2]"))
    }
}

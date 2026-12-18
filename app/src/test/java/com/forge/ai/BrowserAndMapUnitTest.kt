package com.forge.ai

import com.forge.ai.browser.DomBridgeScripts
import com.forge.ai.browser.MapGeoService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAndMapUnitTest {

    @Test
    fun `parses DOM snapshot JSON with interactive nodes`() {
        val raw = """
            {
              "title": "Example Shop",
              "url": "https://example.com/search",
              "text": "Welcome to Example Shop",
              "nodes": [
                {"id": 1, "role": "input", "label": "Search products", "href": "", "inputType": "search", "rect": "10,20,300x44"},
                {"id": 2, "role": "button", "label": "Checkout Now", "href": "", "inputType": "", "rect": "10,80,120x44"}
              ]
            }
        """.trimIndent()

        val snap = DomBridgeScripts.parseDomSnapshot(raw)
        assertEquals("Example Shop", snap.title)
        assertEquals(2, snap.nodes.size)
        assertEquals(1, snap.nodes[0].id)
        assertFalse(DomBridgeScripts.isIrreversibleLabel(snap.nodes[0].label))
        assertTrue(DomBridgeScripts.isIrreversibleLabel(snap.nodes[1].label))
    }

    @Test
    fun `deduplicates canonical URLs and filters non-http schemes`() {
        val input = listOf(
            "https://Example.com/docs/",
            "https://example.com/docs",
            "javascript:void(0)",
            "https://example.com/docs?page=2"
        )
        val deduped = DomBridgeScripts.deduplicateUrls(input)
        assertEquals(
            listOf("https://example.com/docs", "https://example.com/docs?page=2"),
            deduped
        )
    }

    @Test
    fun `parses Nominatim place results and OSRM route JSON`() {
        val nominatim = """
            [
              {
                "name": "India Gate",
                "display_name": "India Gate, New Delhi, Delhi, India",
                "lat": "28.6129",
                "lon": "77.2295",
                "type": "monument"
              }
            ]
        """.trimIndent()
        val places = MapGeoService.parseNominatimResults(nominatim)
        assertEquals(1, places.size)
        assertEquals("India Gate", places[0].name)
        assertEquals(28.6129, places[0].lat, 0.001)

        val osrm = """
            {
              "routes": [
                {
                  "distance": 12450.0,
                  "duration": 1320.0,
                  "legs": [
                    {
                      "steps": [
                        {"name": "Rajpath", "distance": 500.0, "maneuver": {"type": "depart"}},
                        {"name": "Ring Road", "distance": 3200.0, "maneuver": {"type": "turn"}}
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val route = MapGeoService.parseOsrmRoute(osrm, "Connaught Place", "India Gate")
        assertEquals(12.5, route.distanceKm, 0.1)
        assertEquals(22, route.durationMinutes)
        assertEquals(2, route.steps.size)
    }
}

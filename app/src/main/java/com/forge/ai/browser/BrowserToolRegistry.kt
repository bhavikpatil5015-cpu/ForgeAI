package com.forge.ai.browser

import com.forge.ai.data.local.SettingsRepository
import com.forge.ai.domain.tools.AgentTool
import com.forge.ai.domain.tools.ToolResult
import com.forge.ai.domain.tools.WebTools
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class BrowserToolRegistry(
    private val supervisor: BrowserSupervisor,
    private val mapGeoService: MapGeoService,
    private val settingsRepository: SettingsRepository,
    private val webTools: WebTools = WebTools()
) {
    private val webSearchTool: AgentTool by lazy {
        webTools.asAgentTools().first { it.name == "web_search" }
    }

    fun tools(): List<AgentTool> = listOf(
        object:AgentTool {
            override val name="browser_tab"
            override val description="Open or switch isolated document tabs 1 to 3. Inspect after switching."
            override val parametersSchema=buildJsonObject {
                put("type","object")
                putJsonObject("properties") { putJsonObject("tab") { put("type","integer") } }
                put("required",buildJsonArray { add(JsonPrimitive("tab")) })
            }
            override suspend fun execute(args:JsonObject)=ToolResult(supervisor.tab(args.getValue("tab").jsonPrimitive.intOrNull ?: 0))
        },
        BrowserNavigateTool(),
        BrowserSearchTool(),
        BrowserSnapshotTool(),
        BrowserClickTool(),
        BrowserTypeTool(),
        BrowserScrollTool(),
        BrowserExtractTool(),
        MapLookupTool(),
        MapRouteTool()
    )

    private inner class BrowserNavigateTool : AgentTool {
        override val name = "browser_navigate"
        override val description = "Open a public HTTPS document with network subresources and submissions blocked and return title, final URL, and load status."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("url") {
                    put("type", "string")
                    put("description", "Public URL starting with https://")
                }
                putJsonObject("wait_for_idle") {
                    put("type", "boolean")
                    put("description", "Wait for page load & JS settle (default true)")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("url")) })
        }

        override suspend fun execute(args: JsonObject): ToolResult {
            val url = args["url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val waitForIdle = args["wait_for_idle"]?.jsonPrimitive?.booleanOrNull ?: true
            return runCatching {
                val out = supervisor.navigate(url, waitForIdle)
                ToolResult(out.summary, isError=out.errorCount>0)
            }.getOrElse { if(it is kotlinx.coroutines.CancellationException) throw it
                ToolResult("Navigation failed: ${it.message}", isError = true) }
        }
    }

    private inner class BrowserSearchTool : AgentTool {
        override val name = "browser_search"
        override val description = "Run a live web search and return ranked clean titles, URLs, and snippets."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "Search query keywords")
                }
                putJsonObject("engine") {
                    put("type", "string")
                    put("description", "Search engine: duckduckgo or google (default duckduckgo)")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        }

        override suspend fun execute(args: JsonObject): ToolResult = webSearchTool.execute(args)
    }

    private inner class BrowserSnapshotTool : AgentTool {
        override val name = "browser_snapshot"
        override val description = "Return compact interactive element map with numeric IDs [1], [2]... plus readable page text delta."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("include_screenshot") {
                    put("type", "boolean")
                    put("description", "Capture downscaled JPEG viewport frame (default false)")
                }
            }
        }

        override suspend fun execute(args: JsonObject): ToolResult {
            val includeShot = args["include_screenshot"]?.jsonPrimitive?.booleanOrNull ?: false
            return runCatching {
                val (snap, jpeg) = supervisor.snapshot(includeShot)
                val formattedNodes = snap.nodes.take(40).joinToString("\n") { n ->
                    "[${n.id}] <${n.role}> \"${n.label}\"" +
                        if (n.href.isNotBlank()) " (${n.href.take(60)})" else ""
                }
                val text = buildString {
                    appendLine("Title: ${snap.title}")
                    appendLine("URL: ${snap.url}")
                    if (jpeg != null) appendLine("Viewport JPEG captured (${jpeg.length} base64 chars)")
                    appendLine("Interactive Nodes:")
                    appendLine(formattedNodes.ifBlank { "(none)" })
                    appendLine("\nReadable Text:\n${snap.text}")
                }
                ToolResult(text.trim())
            }.getOrElse { if(it is kotlinx.coroutines.CancellationException) throw it
                ToolResult("Snapshot failed: ${it.message}", isError = true) }
        }
    }

    private inner class BrowserClickTool : AgentTool {
        override val name = "browser_click"
        override val description = "Click an interactive element by its numeric node_id from browser_snapshot and wait for DOM settle."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("node_id") {
                    put("type", "integer")
                    put("description", "Numeric ID from browser_snapshot")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("node_id")) })
        }

        override suspend fun execute(args: JsonObject): ToolResult {
            val nodeId = args["node_id"]?.jsonPrimitive?.intOrNull
                ?: return ToolResult("Missing integer 'node_id'.", isError = true)
            return runCatching {
                val out = supervisor.click(nodeId)
                ToolResult(out.summary, isError = out.errorCount > 0)
            }.getOrElse { if(it is kotlinx.coroutines.CancellationException) throw it
                ToolResult("Click failed: ${it.message}", isError = true) }
        }
    }

    private inner class BrowserTypeTool : AgentTool {
        override val name = "browser_type"
        override val description = "Set a text/search field or select-one option by value in an isolated page. No submission."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("node_id") {
                    put("type", "integer")
                    put("description", "Numeric ID of input element")
                }
                putJsonObject("text") {
                    put("type", "string")
                    put("description", "Text to enter")
                }
                putJsonObject("submit") {
                    put("type", "boolean")
                    put("description", "Whether to submit after typing (default false)")
                }
            }
            put("required", buildJsonArray {
                add(JsonPrimitive("node_id"))
                add(JsonPrimitive("text"))
            })
        }

        override suspend fun execute(args: JsonObject): ToolResult {
            val nodeId = args["node_id"]?.jsonPrimitive?.intOrNull
                ?: return ToolResult("Missing integer 'node_id'.", isError = true)
            val text = args["text"]?.jsonPrimitive?.contentOrNull ?: ""
            val submit = args["submit"]?.jsonPrimitive?.booleanOrNull ?: false
            return runCatching {
                val out = supervisor.type(nodeId, text, submit)
                ToolResult(out.summary, isError = out.errorCount > 0)
            }.getOrElse { if(it is kotlinx.coroutines.CancellationException) throw it
                ToolResult("Type failed: ${it.message}", isError = true) }
        }
    }

    private inner class BrowserScrollTool : AgentTool {
        override val name = "browser_scroll"
        override val description = "Scroll the current webpage down or up to load lazy content."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("direction") {
                    put("type", "string")
                    put("description", "down or up (default down)")
                }
                putJsonObject("amount") {
                    put("type", "integer")
                    put("description", "Pixels to scroll (default 600)")
                }
            }
        }

        override suspend fun execute(args: JsonObject): ToolResult {
            val dir = args["direction"]?.jsonPrimitive?.contentOrNull ?: "down"
            val amount = (args["amount"]?.jsonPrimitive?.intOrNull ?: 600).coerceIn(100, 3000)
            return runCatching {
                val result=supervisor.scroll(dir,amount)
                ToolResult(result.summary,result.errorCount>0)
            }.getOrElse { if(it is kotlinx.coroutines.CancellationException) throw it
                ToolResult("Scroll failed: ${it.message}", isError = true) }
        }
    }

    private inner class BrowserExtractTool : AgentTool {
        override val name = "browser_extract"
        override val description = "Extract structured data from current page: text, links (deduplicated), tables, or json_ld."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("target") {
                    put("type", "string")
                    put("description", "One of: text, links, tables, json_ld")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("target")) })
        }

        override suspend fun execute(args: JsonObject): ToolResult {
            val target = args["target"]?.jsonPrimitive?.contentOrNull ?: "text"
            return runCatching {
                ToolResult(supervisor.extract(target))
            }.getOrElse { if(it is kotlinx.coroutines.CancellationException) throw it
                ToolResult("Extract failed: ${it.message}", isError = true) }
        }
    }

    private inner class MapLookupTool : AgentTool {
        override val name = "map_lookup"
        override val description = "Search places, addresses, coordinates, and details via OpenStreetMap Nominatim (or Google Places if key configured)."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("query") {
                    put("type", "string")
                    put("description", "Place name, address, or landmark")
                }
                putJsonObject("lat") {
                    put("type", "number")
                    put("description", "Optional latitude bias")
                }
                putJsonObject("lon") {
                    put("type", "number")
                    put("description", "Optional longitude bias")
                }
            }
            put("required", buildJsonArray { add(JsonPrimitive("query")) })
        }

        override suspend fun execute(args: JsonObject): ToolResult {
            val query = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val lat = args["lat"]?.jsonPrimitive?.doubleOrNull
            val lon = args["lon"]?.jsonPrimitive?.doubleOrNull
            val googleKey = settingsRepository.getCurrentSettings().googleMapsApiKey
            return mapGeoService.lookupPlace(query, lat, lon, googleKey).fold(
                onSuccess = { places ->
                    if (places.isEmpty()) ToolResult("No places found for '$query'.")
                    else ToolResult(places.joinToString("\n") { p ->
                        "- ${p.name} (${p.lat}, ${p.lon}) — ${p.address}" +
                            if (p.category.isNotBlank()) " [${p.category}]" else ""
                    })
                },
                onFailure = { ToolResult("Map lookup failed: ${it.message}", isError = true) }
            )
        }
    }

    private inner class MapRouteTool : AgentTool {
        override val name = "map_route"
        override val description = "Calculate real distance, ETA, and turn-by-turn route steps between two places via OSRM."
        override val parametersSchema: JsonObject = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("origin") {
                    put("type", "string")
                    put("description", "Starting address or place")
                }
                putJsonObject("destination") {
                    put("type", "string")
                    put("description", "Destination address or place")
                }
                putJsonObject("mode") {
                    put("type", "string")
                    put("description", "driving or walking (default driving)")
                }
            }
            put("required", buildJsonArray {
                add(JsonPrimitive("origin"))
                add(JsonPrimitive("destination"))
            })
        }

        override suspend fun execute(args: JsonObject): ToolResult {
            val origin = args["origin"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val dest = args["destination"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val mode = args["mode"]?.jsonPrimitive?.contentOrNull ?: "driving"
            return mapGeoService.route(origin, dest, mode).fold(
                onSuccess = { r ->
                    val stepsText = r.steps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n")
                    ToolResult("${r.summary}\nDistance: ${r.distanceKm} km | ETA: ${r.durationMinutes} min\nSteps:\n$stepsText")
                },
                onFailure = { ToolResult("Routing failed: ${it.message}", isError = true) }
            )
        }
    }
}

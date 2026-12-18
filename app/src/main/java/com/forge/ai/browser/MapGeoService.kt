package com.forge.ai.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

data class GeoPlaceResult(
    val name: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val category: String = ""
)

data class GeoRouteResult(
    val distanceKm: Double,
    val durationMinutes: Int,
    val summary: String,
    val steps: List<String>
)

class MapGeoService(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun lookupPlace(
        query: String,
        lat: Double? = null,
        lon: Double? = null,
        googleMapsApiKey: String = ""
    ): Result<List<GeoPlaceResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanQuery = query.trim()
            require(cleanQuery.isNotEmpty()) { "Location query cannot be empty." }

            if (googleMapsApiKey.isNotBlank()) {
                val googleRes = queryGooglePlaces(cleanQuery, googleMapsApiKey.trim())
                if (googleRes.isNotEmpty()) return@runCatching googleRes
            }

            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val bias = if (lat != null && lon != null) {
                "&viewbox=${lon - 0.15},${lat + 0.15},${lon + 0.15},${lat - 0.15}&bounded=0"
            } else ""
            val req = Request.Builder()
                .url("https://nominatim.openstreetmap.org/search?q=$encoded&format=jsonv2&addressdetails=1&limit=5$bias")
                .header("User-Agent", "ForgeAI-Android/1.0")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Nominatim HTTP ${resp.code}")
                parseNominatimResults(resp.body?.string().orEmpty())
            }
        }
    }

    suspend fun route(
        origin: String,
        destination: String,
        mode: String = "driving"
    ): Result<GeoRouteResult> = withContext(Dispatchers.IO) {
        runCatching {
            val originPlace = lookupPlace(origin).getOrThrow().firstOrNull()
                ?: error("Could not locate origin '$origin'.")
            val destPlace = lookupPlace(destination).getOrThrow().firstOrNull()
                ?: error("Could not locate destination '$destination'.")

            val profile = if (mode.equals("walking", ignoreCase = true)) "foot" else "driving"
            val coords = "${originPlace.lon},${originPlace.lat};${destPlace.lon},${destPlace.lat}"
            val req = Request.Builder()
                .url("https://router.project-osrm.org/route/v1/$profile/$coords?overview=false&steps=true")
                .header("User-Agent", "ForgeAI-Android/1.0")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("OSRM HTTP ${resp.code}")
                parseOsrmRoute(resp.body?.string().orEmpty(), originPlace.name, destPlace.name)
            }
        }
    }

    private fun queryGooglePlaces(query: String, apiKey: String): List<GeoPlaceResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://maps.googleapis.com/maps/api/place/textsearch/json?query=$encoded&key=$apiKey")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val results = root["results"]?.jsonArray ?: return emptyList()
                results.take(5).mapNotNull { el ->
                    val o = el.jsonObject
                    val loc = o["geometry"]?.jsonObject?.get("location")?.jsonObject ?: return@mapNotNull null
                    GeoPlaceResult(
                        name = o["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        address = o["formatted_address"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        lat = loc["lat"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null,
                        lon = loc["lng"]?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null,
                        category = o["rating"]?.jsonPrimitive?.contentOrNull?.let { "Rating $it" }.orEmpty()
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private val parserJson = Json { ignoreUnknownKeys = true }

        fun parseNominatimResults(rawJson: String): List<GeoPlaceResult> {
            val arr = parserJson.parseToJsonElement(rawJson) as? JsonArray ?: return emptyList()
            return arr.mapNotNull { el ->
                val obj = el.jsonObject
                val lat = obj["lat"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
                val lon = obj["lon"]?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() ?: return@mapNotNull null
                val display = obj["display_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    ?: display.substringBefore(",").trim()
                val category = obj["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                GeoPlaceResult(
                    name = name,
                    address = display,
                    lat = lat,
                    lon = lon,
                    category = category
                )
            }
        }

        fun parseOsrmRoute(rawJson: String, originName: String, destName: String): GeoRouteResult {
            val root = parserJson.parseToJsonElement(rawJson).jsonObject
            val route = root["routes"]?.jsonArray?.firstOrNull()?.jsonObject
                ?: error("No route found between '$originName' and '$destName'.")
            val distMeters = route["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val durSec = route["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val legs = route["legs"]?.jsonArray.orEmpty()
            val steps = legs.flatMap { leg ->
                leg.jsonObject["steps"]?.jsonArray.orEmpty().mapNotNull { st ->
                    val sObj = st.jsonObject
                    val road = sObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val maneuver = sObj["maneuver"]?.jsonObject?.get("type")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val stepDist = sObj["distance"]?.jsonPrimitive?.doubleOrNull?.roundToInt() ?: 0
                    if (maneuver.isBlank()) null
                    else "$maneuver${if (road.isNotBlank()) " onto $road" else ""} (${stepDist}m)"
                }
            }.take(12)

            return GeoRouteResult(
                distanceKm = (distMeters / 100.0).roundToInt() / 10.0,
                durationMinutes = (durSec / 60.0).roundToInt().coerceAtLeast(1),
                summary = "$originName -> $destName",
                steps = steps
            )
        }
    }
}

package com.azayo.aethernav

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng
import java.net.URLEncoder

data class SearchPlace(val name: String, val lat: Double, val lon: Double)
data class RouteStep(val instruction: String, val maneuverType: String, val distanceMeters: Double)
data class NavigationRoute(val polylinePoints: List<LatLng>, val totalDistanceKm: Double, val durationMinutes: Int, val steps: List<RouteStep>)

class FreeRoutingEngine {

    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val request = chain.request().newBuilder().header("User-Agent", "AetherNavHUD-Android/1.0").build()
            chain.proceed(request)
        }
        .build()

    suspend fun searchAddress(query: String, nearLat: Double, nearLon: Double): List<SearchPlace> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = "https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=5&lat=$nearLat&lon=$nearLon"

            try {
                val response = client.newCall(Request.Builder().url(url).build()).execute()
                val body = response.body?.string() ?: return@withContext emptyList()
                val jsonArray = JSONArray(body)
                val results = mutableListOf<SearchPlace>()

                for (i in 0 until jsonArray.length()) {
                    val item = jsonArray.getJSONObject(i)
                    results.add(SearchPlace(item.getString("display_name"), item.getDouble("lat"), item.getDouble("lon")))
                }
                results
            } catch (e: Exception) {
                emptyList()
            }
        }

    suspend fun calculateRoute(startLat: Double, startLon: Double, endLat: Double, endLon: Double, isWalking: Boolean): NavigationRoute? =
        withContext(Dispatchers.IO) {
            val profile = if (isWalking) "foot" else "driving"
            val url = "https://router.project-osrm.org/route/v1/$profile/$startLon,$startLat;$endLon,$endLat?overview=full&geometries=geojson&steps=true"

            try {
                val response = client.newCall(Request.Builder().url(url).build()).execute()
                val body = response.body?.string() ?: return@withContext null
                val root = JSONObject(body)
                if (root.getString("code") != "Ok") return@withContext null

                val routeObj = root.getJSONArray("routes").getJSONObject(0)
                val totalDistKm = routeObj.getDouble("distance") / 1000.0
                val durationMin = (routeObj.getDouble("duration") / 60.0).toInt()

                val coordsArray = routeObj.getJSONObject("geometry").getJSONArray("coordinates")
                val points = mutableListOf<LatLng>()
                for (i in 0 until coordsArray.length()) {
                    val pair = coordsArray.getJSONArray(i)
                    points.add(LatLng(pair.getDouble(1), pair.getDouble(0)))
                }

                val legs = routeObj.getJSONArray("legs").getJSONObject(0)
                val stepsJson = legs.getJSONArray("steps")
                val stepsList = mutableListOf<RouteStep>()

                for (i in 0 until stepsJson.length()) {
                    val step = stepsJson.getJSONObject(i)
                    val maneuver = step.getJSONObject("maneuver")
                    val type = maneuver.optString("type", "straight")
                    val modifier = maneuver.optString("modifier", "")
                    val street = step.optString("name", "vía siguiente")
                    val dist = step.getDouble("distance")

                    val arrowCode = when {
                        modifier.contains("left") -> "LEFT"
                        modifier.contains("right") -> "RIGHT"
                        type == "arrive" -> "ARRIVE"
                        else -> "STRAIGHT"
                    }

                    val spanishInstruction = when (arrowCode) {
                        "LEFT" -> "Gira a la izquierda hacia $street en ${dist.toInt()} m"
                        "RIGHT" -> "Gira a la derecha hacia $street en ${dist.toInt()} m"
                        "ARRIVE" -> "Has llegado a tu destino"
                        else -> "Continúa recto por $street (${dist.toInt()} m)"
                    }
                    stepsList.add(RouteStep(spanishInstruction, arrowCode, dist))
                }
                NavigationRoute(points, totalDistKm, durationMin, stepsList)
            } catch (e: Exception) {
                null
            }
        }
}

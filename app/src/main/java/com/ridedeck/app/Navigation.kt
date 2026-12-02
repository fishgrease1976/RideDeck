package com.ridedeck.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Destination search (OpenStreetMap Nominatim) and turn-by-turn routing (OSRM).
 *
 * Both are free public servers meant for light personal use. If RideDeck grows beyond that,
 * swap in your own routing/geocoding provider by changing the base URLs below.
 */
object Navigation {

    private const val USER_AGENT = "RideDeck/0.2 (personal Android ride app)"
    private const val CAR_URL = "https://router.project-osrm.org/route/v1/driving/"
    private const val BIKE_URL = "https://routing.openstreetmap.de/routed-bike/route/v1/driving/"

    data class Place(val name: String, val lat: Double, val lon: Double)

    /** One maneuver: [text] describes what to do at ([lat], [lon]); [distM] is the length of the leg that follows. */
    data class Step(val text: String, val lat: Double, val lon: Double, val distM: Double)

    class Route(val coords: List<DoubleArray>, val steps: List<Step>, val distM: Double, val durS: Double)

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.setRequestProperty("User-Agent", USER_AGENT)
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Blocking; call from a background thread. Returns null if nothing was found. */
    fun geocode(query: String, nearLat: Double, nearLon: Double): Place? {
        var url = "https://nominatim.openstreetmap.org/search?format=jsonv2&limit=1&q=" +
            URLEncoder.encode(query, "UTF-8")
        if (nearLat != 0.0 || nearLon != 0.0) {
            // Prefer results near the rider without excluding the rest of the world.
            url += String.format(
                Locale.US, "&viewbox=%.4f,%.4f,%.4f,%.4f",
                nearLon - 0.5, nearLat + 0.5, nearLon + 0.5, nearLat - 0.5
            )
        }
        val arr = org.json.JSONArray(get(url))
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return Place(o.optString("display_name", query), o.getString("lat").toDouble(), o.getString("lon").toDouble())
    }

    /**
     * Address suggestions while typing. Uses Photon (komoot) because Nominatim's public server
     * forbids autocomplete. Blocking; call from a background thread.
     */
    fun suggest(query: String, nearLat: Double, nearLon: Double): List<Place> {
        val hasPos = nearLat != 0.0 || nearLon != 0.0
        var url = "https://photon.komoot.io/api/?limit=8&q=" + URLEncoder.encode(query, "UTF-8")
        if (hasPos) {
            // Weight results strongly toward where the rider is.
            url += String.format(Locale.US, "&lat=%.5f&lon=%.5f&location_bias_scale=0.6", nearLat, nearLon)
        }
        val features = JSONObject(get(url)).getJSONArray("features")
        val out = ArrayList<Place>()
        for (i in 0 until features.length()) {
            val f = features.getJSONObject(i)
            val c = f.getJSONObject("geometry").getJSONArray("coordinates")
            val p = f.getJSONObject("properties")
            val street = listOf(p.optString("housenumber"), p.optString("street"))
                .filter { it.isNotBlank() }.joinToString(" ")
            val parts = ArrayList<String>()
            val name = p.optString("name")
            if (name.isNotBlank()) parts.add(name)
            if (street.isNotBlank() && street != name) parts.add(street)
            listOf(p.optString("city"), p.optString("state")).filter { it.isNotBlank() && it !in parts }
                .forEach { parts.add(it) }
            if (parts.isEmpty()) continue
            out.add(Place(parts.joinToString(", "), c.getDouble(1), c.getDouble(0)))
        }
        // A name like "Starbucks" should mean the nearest one. A street address (it has a number)
        // keeps the search service's own ranking.
        if (hasPos && query.none { it.isDigit() }) {
            out.sortBy { distance(nearLat, nearLon, it.lat, it.lon) }
        }
        return out
    }

    /** The best single match for a typed destination, preferring the closest one. */
    fun search(query: String, nearLat: Double, nearLon: Double): Place? {
        val list = try { suggest(query, nearLat, nearLon) } catch (e: Exception) { emptyList() }
        return list.firstOrNull() ?: geocode(query, nearLat, nearLon)
    }

    /** Blocking; call from a background thread. Returns null if no route was found. */
    fun route(bike: Boolean, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Route? {
        val url = (if (bike) BIKE_URL else CAR_URL) + String.format(
            Locale.US, "%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
            fromLon, fromLat, toLon, toLat
        )
        val json = JSONObject(get(url))
        if (json.optString("code") != "Ok") return null
        val r = json.getJSONArray("routes").getJSONObject(0)

        val line = r.getJSONObject("geometry").getJSONArray("coordinates")
        val coords = ArrayList<DoubleArray>(line.length())
        for (i in 0 until line.length()) {
            val p = line.getJSONArray(i)
            coords.add(doubleArrayOf(p.getDouble(1), p.getDouble(0))) // GeoJSON is [lon, lat]
        }

        val steps = ArrayList<Step>()
        val legs = r.getJSONArray("legs")
        for (l in 0 until legs.length()) {
            val ss = legs.getJSONObject(l).getJSONArray("steps")
            for (i in 0 until ss.length()) {
                val s = ss.getJSONObject(i)
                val m = s.getJSONObject("maneuver")
                val loc = m.getJSONArray("location")
                steps.add(
                    Step(
                        instruction(
                            m.optString("type"), m.optString("modifier", ""),
                            s.optString("name", ""), m.optInt("exit", 0)
                        ),
                        loc.getDouble(1), loc.getDouble(0), s.optDouble("distance", 0.0)
                    )
                )
            }
        }
        return Route(coords, steps, r.getDouble("distance"), r.getDouble("duration"))
    }

    private fun instruction(type: String, modifier: String, name: String, exit: Int): String {
        val onto = if (name.isNotBlank()) " onto $name" else ""
        val on = if (name.isNotBlank()) " on $name" else ""
        return when (type) {
            "depart" -> "Head out$on"
            "arrive" -> "Arrive at your destination"
            "turn", "end of road" -> "Turn $modifier$onto".replace("  ", " ")
            "new name", "continue" ->
                if (modifier.isBlank() || modifier == "straight") "Continue$on" else "Continue $modifier$onto"
            "merge" -> "Merge$onto"
            "on ramp" -> "Take the ramp$onto"
            "off ramp" -> "Take the exit$onto"
            "fork" -> "Keep ${modifier.ifBlank { "straight" }}$onto"
            "roundabout", "rotary", "roundabout turn" ->
                if (exit > 0) "At the roundabout, take exit $exit$onto" else "Enter the roundabout$onto"
            "exit roundabout", "exit rotary" -> "Exit the roundabout$onto"
            else -> "Continue$onto"
        }
    }

    /** Great-circle distance in metres. */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Distances shown in feet below ~0.1 mi, miles above, to match the dashboard's mph. */
    fun format(meters: Double): String =
        if (meters < 160) "${((meters * 3.28084) / 10).roundToInt() * 10} ft"
        else String.format(Locale.US, "%.1f mi", meters / 1609.344)
}

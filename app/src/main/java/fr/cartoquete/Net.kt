package fr.cartoquete

import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.geometry.LatLng
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Step(val at: LatLng, val instruction: String)
data class Route(val points: List<LatLng>, val steps: List<Step>, val km: Double, val minutes: Int)
data class Place(val label: String, val at: LatLng)

/** Services publics de démonstration : à remplacer avant toute publication. */
object Net {
    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "Cartoquete/0.1 (prototype)")
        c.setRequestProperty("Accept-Language", "fr")
        c.connectTimeout = 10000
        c.readTimeout = 15000
        return try { c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }

    fun search(query: String): List<Place> {
        val q = URLEncoder.encode(query, "UTF-8")
        val a = JSONArray(get("https://nominatim.openstreetmap.org/search?format=json&limit=5&q=$q"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Place(o.getString("display_name"), LatLng(o.getString("lat").toDouble(), o.getString("lon").toDouble()))
        }
    }

    fun route(from: LatLng, to: LatLng): Route {
        val url = "https://router.project-osrm.org/route/v1/driving/" +
            "${from.longitude},${from.latitude};${to.longitude},${to.latitude}" +
            "?overview=full&geometries=geojson&steps=true"
        val r = JSONObject(get(url)).getJSONArray("routes").getJSONObject(0)
        fun point(a: JSONArray) = LatLng(a.getDouble(1), a.getDouble(0))
        val coords = r.getJSONObject("geometry").getJSONArray("coordinates")
        val steps = r.getJSONArray("legs").getJSONObject(0).getJSONArray("steps")
        return Route(
            (0 until coords.length()).map { point(coords.getJSONArray(it)) },
            (0 until steps.length()).map {
                val s = steps.getJSONObject(it)
                val m = s.getJSONObject("maneuver")
                Step(point(m.getJSONArray("location")), phrase(m, s.optString("name")))
            },
            r.getDouble("distance") / 1000,
            (r.getDouble("duration") / 60).toInt()
        )
    }

    private fun phrase(m: JSONObject, road: String): String {
        val modifier = m.optString("modifier")
        val side = if ("left" in modifier) "à gauche" else "à droite"
        val action = when {
            m.getString("type") == "arrive" -> "Vous arrivez"
            m.getString("type") in listOf("roundabout", "rotary") ->
                "Au rond-point, prenez la sortie ${m.optInt("exit", 1)}"
            modifier == "uturn" -> "Faites demi-tour"
            modifier == "straight" || modifier.isEmpty() -> "Continuez tout droit"
            modifier.startsWith("slight") -> "Serrez $side"
            else -> "Tournez $side"
        }
        return if (road.isEmpty()) action else "$action, $road"
    }
}

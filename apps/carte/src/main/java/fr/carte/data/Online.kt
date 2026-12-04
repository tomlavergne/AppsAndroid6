package fr.carte.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/** Un résultat de recherche d'adresse. */
data class Found(val name: String, val detail: String, val lat: Double, val lon: Double)

enum class Mode(val label: String, val profile: String) {
    FOOT("À pied", "foot"),
    BIKE("À vélo", "bike"),
    CAR("En voiture", "car");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: FOOT
    }
}

/** Une consigne d'itinéraire, déjà rédigée en français ; [at] : sa position le long du trajet (m). */
data class Step(val text: String, val distance: Double, val lat: Double, val lon: Double, val at: Double = 0.0)

/** Un itinéraire : tracé [line] (lon, lat), distance (m), durée (s), consignes, longueur de chaque tronçon entre deux points [legs]. */
data class Route(
    val mode: Mode, val distance: Double, val duration: Double, val line: List<DoubleArray>, val steps: List<Step>,
    val legs: List<Double> = emptyList(),
)

/**
 * Services en ligne, tous à base d'OpenStreetMap : Photon (recherche d'adresses) et un serveur OSRM
 * (itinéraires, celui de FOSSGIS par défaut). Construction des adresses et lecture des réponses :
 * Kotlin pur, testé. Les appels réseau sont dans net/Http.
 */
object Online {
    const val PHOTON = "https://photon.komoot.io"
    const val OSRM = "https://routing.openstreetmap.de"

    /** Identifie l'app auprès des services (demandé par leurs règles d'usage), sans rien sur la personne. */
    const val USER_AGENT = "Carte/1.0 (Android; suite fr)"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Recherche, en privilégiant les résultats proches du centre de la carte. */
    fun searchUrl(base: String, q: String, nearLat: Double?, nearLon: Double?): String {
        val near = if (nearLat != null && nearLon != null) "&lat=${Geo.plain(nearLat)}&lon=${Geo.plain(nearLon)}" else ""
        return "${base.trimEnd('/')}/api/?q=${enc(q)}&lang=fr&limit=8$near"
    }

    fun reverseUrl(base: String, lat: Double, lon: Double) =
        "${base.trimEnd('/')}/reverse?lat=${Geo.plain(lat)}&lon=${Geo.plain(lon)}&lang=fr&limit=1"

    fun parseFound(json: String): List<Found> {
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        val out = ArrayList<Found>()
        val seen = HashSet<String>()
        for (i in 0 until features.length()) {
            val f = features.getJSONObject(i)
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val p = f.optJSONObject("properties") ?: JSONObject()
            val street = listOfNotNull(p.str("housenumber"), p.str("street")).joinToString(" ").ifEmpty { null }
            val city = listOfNotNull(p.str("postcode"), p.str("city") ?: p.str("locality")).joinToString(" ").ifEmpty { null }
            val name = p.str("name") ?: street ?: city ?: continue
            val detail = listOfNotNull(street.takeIf { it != name }, city.takeIf { it != name }, p.str("country").takeIf { p.str("countrycode") != "FR" })
                .joinToString(", ")
            if (!seen.add("$name|$detail")) continue
            out += Found(name, detail, c.getDouble(1), c.getDouble(0))
        }
        return out
    }

    private fun JSONObject.str(k: String) = optString(k, "").trim().takeIf { it.isNotEmpty() }

    /** Itinéraire passant par [points] (lat, lon), dans l'ordre. Les serveurs FOSSGIS ont un chemin par moyen de transport. */
    fun routeUrl(base: String, mode: Mode, points: List<Pair<Double, Double>>): String {
        val b = base.trimEnd('/')
        val root = if (b == OSRM) "$b/routed-${mode.profile}/route/v1/driving" else "$b/route/v1/${mode.profile}"
        return "$root/" + points.joinToString(";") { (lat, lon) -> "${Geo.plain(lon)},${Geo.plain(lat)}" } +
            "?overview=full&geometries=geojson&steps=true"
    }

    /** Lecture de la réponse OSRM. Null si aucun itinéraire. */
    fun parseRoute(json: String, mode: Mode): Route? {
        val o = JSONObject(json)
        if (o.optString("code") != "Ok") return null
        val r = o.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val coords = r.getJSONObject("geometry").getJSONArray("coordinates")
        val line = (0 until coords.length()).map { val p = coords.getJSONArray(it); doubleArrayOf(p.getDouble(0), p.getDouble(1)) }
        val steps = ArrayList<Step>()
        val legs = r.optJSONArray("legs") ?: JSONArray()
        val last = legs.length() - 1
        val legLengths = ArrayList<Double>()
        var run = 0.0 // distance parcourue jusqu'à la consigne, consignes tues comprises
        for (l in 0..last) {
            val leg = legs.getJSONObject(l)
            legLengths += leg.optDouble("distance", 0.0)
            val ss = leg.optJSONArray("steps") ?: continue
            for (i in 0 until ss.length()) {
                val s = ss.getJSONObject(i)
                val at = run
                run += s.optDouble("distance", 0.0)
                val m = s.getJSONObject("maneuver")
                val loc = m.getJSONArray("location")
                val type = m.optString("type")
                // Une étape intermédiaire : on l'atteint, puis on repart sans le redire.
                if (type == "depart" && l > 0) continue
                val text = if (type == "arrive" && l < last) "Étape ${l + 1} atteinte" else instruction(
                    m.optString("type"), m.optString("modifier"), s.optString("name"), s.optString("ref"),
                    m.optInt("exit", 0), s.optString("rotary_name"),
                ) ?: continue
                steps += Step(text, s.optDouble("distance", 0.0), loc.getDouble(1), loc.getDouble(0), at)
            }
        }
        return Route(mode, r.getDouble("distance"), r.getDouble("duration"), line, steps, legLengths)
    }

    private fun turn(modifier: String) = when (modifier) {
        "left" -> "Tourne à gauche"
        "right" -> "Tourne à droite"
        "slight left" -> "Prends légèrement à gauche"
        "slight right" -> "Prends légèrement à droite"
        "sharp left" -> "Tourne franchement à gauche"
        "sharp right" -> "Tourne franchement à droite"
        "uturn" -> "Fais demi-tour"
        else -> "Continue tout droit"
    }

    private fun side(modifier: String) = when {
        modifier.contains("left") -> " à gauche"
        modifier.contains("right") -> " à droite"
        else -> ""
    }

    private fun ordinal(n: Int) = if (n == 1) "1re" else "${n}e"

    /** Phrase d'une étape (« Tourne à droite sur Rue Garibaldi »). Null pour une étape à taire. */
    fun instruction(type: String, modifier: String, name: String, ref: String, exit: Int, rotary: String): String? {
        val road = name.ifBlank { ref }.trim()
        val on = if (road.isEmpty()) "" else " sur $road"
        return when (type) {
            "depart" -> if (road.isEmpty()) "Pars" else "Pars par $road"
            "arrive" -> "Tu es arrivé" + when {
                modifier.contains("left") -> " (à gauche)"
                modifier.contains("right") -> " (à droite)"
                else -> ""
            }
            "roundabout", "rotary" -> {
                val r = if (type == "rotary" && rotary.isNotBlank()) "au rond-point $rotary" else "au rond-point"
                if (exit > 0) "Prends la ${ordinal(exit)} sortie $r$on" else "Passe $r$on"
            }
            "exit roundabout", "exit rotary" -> null
            "merge" -> "Insère-toi${side(modifier)}$on"
            "on ramp" -> "Prends la bretelle${side(modifier)}$on"
            "off ramp" -> "Prends la sortie${side(modifier)}$on"
            "fork" -> "À l'embranchement, garde${side(modifier).ifEmpty { " tout droit" }}$on"
            "end of road" -> turn(modifier).replace("Tourne", "Au bout de la route, tourne") + on
            "new name" -> if (road.isEmpty()) null else "Continue$on"
            "continue" -> if (modifier == "straight" || modifier.isEmpty()) "Continue$on" else turn(modifier) + on
            else -> turn(modifier) + on // turn, notification…
        }
    }

    /** Durée annoncée par le serveur, arrondie à la minute. */
    fun minutes(seconds: Double) = Geo.duration((seconds * 1000).toLong().coerceAtLeast(60_000))

    fun summary(r: Route) = "${minutes(r.duration)} · ${Geo.km(r.distance)}"
}

package fr.carte.data

import java.util.Locale
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Un point GPS d'un trajet. [alt] : NaN si inconnue ; [acc] : précision en mètres, négative pour le premier point après une pause. */
data class Fix(val t: Long, val lat: Double, val lon: Double, val alt: Double = Double.NaN, val acc: Float = 0f) {
    /** Premier point d'un segment (reprise après une pause) : pas de distance depuis le point d'avant. */
    val resumes get() = acc < 0
}

/** Bilan d'un trajet. */
data class Stats(val distance: Double, val movingMs: Long, val gain: Double, val loss: Double)

/** Lien d'adresse reçu (geo:, lien OpenStreetMap) : un point, une recherche, ou les deux. */
data class GeoTarget(val lat: Double?, val lon: Double?, val zoom: Double?, val query: String?, val label: String?)

/** Calculs géographiques et mises en forme. Kotlin pur, testé. */
object Geo {
    private const val R = 6_371_008.8

    /** Distance à vol d'oiseau, en mètres. */
    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1); val p2 = Math.toRadians(lat2)
        val dp = p2 - p1; val dl = Math.toRadians(lon2 - lon1)
        val h = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * R * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Pas de point retenu si sa précision est pire que ça (mètres). */
    const val MAX_ACCURACY = 35f

    /** Dénivelé : on ne compte une montée ou une descente qu'au-delà de ce seuil, contre le bruit du GPS. */
    const val ELEVATION_STEP = 6.0

    /** Une pause : plus de 2 min entre deux points (trajet en pause, tunnel…) ne compte pas dans la durée. */
    const val GAP_MS = 120_000L

    fun stats(points: List<Fix>): Stats {
        var dist = 0.0
        var moving = 0L
        var gain = 0.0
        var loss = 0.0
        var ref = Double.NaN
        var prev: Fix? = null
        for (p in points) {
            if (p.acc > MAX_ACCURACY) continue
            val q = prev
            if (q != null && !p.resumes) {
                val dt = p.t - q.t
                if (dt in 1..GAP_MS) {
                    dist += distance(q.lat, q.lon, p.lat, p.lon)
                    moving += dt
                }
            }
            if (!p.alt.isNaN()) {
                if (ref.isNaN()) ref = p.alt
                else if (p.alt - ref >= ELEVATION_STEP) { gain += p.alt - ref; ref = p.alt }
                else if (ref - p.alt >= ELEVATION_STEP) { loss += ref - p.alt; ref = p.alt }
            }
            prev = p
        }
        return Stats(dist, moving, gain, loss)
    }

    // --- Mise en forme ---

    private val FR = Locale.FRANCE

    /** « 80 m », « 850 m », « 1,2 km », « 12 km ». */
    fun km(m: Double): String = when {
        m < 50 -> "${(m / 5).roundToInt() * 5} m"
        m < 995 -> "${(m / 10).roundToInt() * 10} m"
        m < 9_950 -> String.format(FR, "%.1f km", m / 1000)
        else -> "${(m / 1000).roundToInt()} km"
    }

    /** « 45 s », « 12 min », « 1 h 05 ». */
    fun duration(ms: Long): String {
        val s = (ms / 1000.0).roundToInt()
        if (s < 60) return "$s s"
        val min = (s / 60.0).roundToInt()
        if (min < 60) return "$min min"
        return String.format(FR, "%d h %02d", min / 60, min % 60)
    }

    /** « 45,76012, 4,85923 » pour l'affichage ; [plain] pour un lien. */
    fun coords(lat: Double, lon: Double) = String.format(FR, "%.5f, %.5f", lat, lon)
    fun plain(v: Double) = String.format(Locale.US, "%.6f", v).trimEnd('0').trimEnd('.')

    /** Lien à partager : s'ouvre dans n'importe quel navigateur (OpenStreetMap). */
    fun shareUrl(lat: Double, lon: Double, zoom: Int = 17) =
        "https://www.openstreetmap.org/?mlat=${plain(lat)}&mlon=${plain(lon)}#map=$zoom/${plain(lat)}/${plain(lon)}"

    // --- Liens reçus ---

    private val NUM = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*(?:\((.*)\))?\s*$""")

    /**
     * geo:lat,lon ; geo:lat,lon?z=15 ; geo:0,0?q=adresse ; geo:0,0?q=lat,lon(Nom) ;
     * liens openstreetmap.org (mlat/mlon ou #map=z/lat/lon). Null si rien d'utilisable.
     */
    fun parseLink(uri: String): GeoTarget? {
        val s = uri.trim()
        if (s.startsWith("geo:", ignoreCase = true)) {
            val body = s.substring(4)
            val path = body.substringBefore('?')
            val params = params(body.substringAfter('?', ""))
            var lat: Double? = null; var lon: Double? = null
            NUM.find(path.substringBefore(';'))?.let { m ->
                lat = m.groupValues[1].toDouble(); lon = m.groupValues[2].toDouble()
            }
            if (lat == 0.0 && lon == 0.0) { lat = null; lon = null }
            val zoom = params["z"]?.toDoubleOrNull()?.coerceIn(1.0, 21.0)
            var query = params["q"]?.takeIf { it.isNotBlank() }
            var label: String? = null
            if (query != null) NUM.find(query)?.let { m ->
                lat = m.groupValues[1].toDouble(); lon = m.groupValues[2].toDouble()
                label = m.groupValues[3].takeIf { it.isNotBlank() }
                query = null
            }
            if (!valid(lat, lon)) { lat = null; lon = null }
            if (lat == null && query == null) return null
            return GeoTarget(lat, lon, zoom, query, label)
        }
        if (Regex("""^https?://(www\.)?openstreetmap\.org/""", RegexOption.IGNORE_CASE).containsMatchIn(s)) {
            val q = params(s.substringAfter('?', "").substringBefore('#'))
            val frag = s.substringAfter('#', "")
            val map = params(frag)["map"]?.split('/')
            val mlat = q["mlat"]?.toDoubleOrNull(); val mlon = q["mlon"]?.toDoubleOrNull()
            val zoom = map?.getOrNull(0)?.toDoubleOrNull()
            if (valid(mlat, mlon)) return GeoTarget(mlat, mlon, zoom, null, null)
            val lat = map?.getOrNull(1)?.toDoubleOrNull(); val lon = map?.getOrNull(2)?.toDoubleOrNull()
            if (valid(lat, lon)) return GeoTarget(lat, lon, zoom, null, null)
        }
        return null
    }

    private fun valid(lat: Double?, lon: Double?) = lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0

    private fun params(q: String): Map<String, String> = q.split('&').filter { it.isNotEmpty() }.associate {
        val k = it.substringBefore('=')
        val v = it.substringAfter('=', "")
        k to decode(v)
    }

    /** Décodage %xx et « + », en UTF-8. */
    fun decode(s: String): String {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '+' -> { out.write(' '.code); i++ }
                c == '%' && i + 2 < s.length -> {
                    val h = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (h != null) { out.write(h); i += 3 } else { out.write(c.code); i++ }
                }
                else -> { out.write(c.toString().toByteArray()); i++ }
            }
        }
        return out.toString("UTF-8")
    }

    // --- Zones hors ligne ---

    fun tileX(lon: Double, z: Int) = floor((lon + 180) / 360 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    fun tileY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
        return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl z)).toInt().coerceIn(0, (1 shl z) - 1)
    }

    /** Nombre de tuiles d'une zone, du zoom [minZ] à [maxZ] compris. */
    fun tileCount(north: Double, south: Double, east: Double, west: Double, minZ: Int, maxZ: Int): Long {
        var n = 0L
        for (z in minZ..maxZ) {
            val w = (tileX(east, z) - tileX(west, z) + 1).toLong()
            val h = (tileY(south, z) - tileY(north, z) + 1).toLong()
            n += w * h
        }
        return n
    }

    /** Latitude du haut de la tuile y (utile aux tests). */
    fun tileLat(y: Int, z: Int): Double {
        val n = PI - 2 * PI * y / (1 shl z)
        return Math.toDegrees(atan(0.5 * (exp(n) - exp(-n))))
    }
}

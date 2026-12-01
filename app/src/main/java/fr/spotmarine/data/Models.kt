package fr.spotmarine.data

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.doubles(key: String, n: Int): DoubleArray {
    val a = optJSONArray(key) ?: return DoubleArray(n) { Double.NaN }
    return DoubleArray(n) { i -> if (i >= a.length() || a.isNull(i)) Double.NaN else a.optDouble(i, Double.NaN) }
}

private fun JSONObject.longs(key: String): LongArray {
    val a = optJSONArray(key) ?: return LongArray(0)
    return LongArray(a.length()) { a.getLong(it) }
}

private fun JSONObject.num(key: String): Double =
    if (!has(key) || isNull(key)) Double.NaN else optDouble(key, Double.NaN)

/** Recherche l'index horaire le plus proche d'un instant (epoch s). */
fun LongArray.indexAt(epochSec: Long): Int {
    if (isEmpty()) return -1
    var best = 0
    var bestD = Long.MAX_VALUE
    for (i in indices) {
        val d = kotlin.math.abs(this[i] - epochSec)
        if (d < bestD) { bestD = d; best = i }
    }
    return best
}

class Current(
    val time: Long, val wind: Double, val gust: Double, val dir: Double,
    val temp: Double, val apparent: Double, val pressure: Double, val code: Int, val isDay: Boolean,
)

class Forecast(
    val time: LongArray,
    val wind: DoubleArray, val gust: DoubleArray, val dir: DoubleArray,
    val temp: DoubleArray, val apparent: DoubleArray, val pressure: DoubleArray,
    val code: DoubleArray, val precip: DoubleArray, val uv: DoubleArray, val isDay: DoubleArray,
    val current: Current?,
) {
    companion object {
        fun parse(json: String): Forecast {
            val o = JSONObject(json)
            val h = o.getJSONObject("hourly")
            val t = h.longs("time")
            val n = t.size
            val c = o.optJSONObject("current")?.let {
                Current(
                    it.optLong("time"), it.num("wind_speed_10m"), it.num("wind_gusts_10m"),
                    it.num("wind_direction_10m"), it.num("temperature_2m"), it.num("apparent_temperature"),
                    it.num("pressure_msl"), it.optInt("weather_code", -1), it.optInt("is_day", 1) == 1,
                )
            }
            return Forecast(
                t, h.doubles("wind_speed_10m", n), h.doubles("wind_gusts_10m", n), h.doubles("wind_direction_10m", n),
                h.doubles("temperature_2m", n), h.doubles("apparent_temperature", n), h.doubles("pressure_msl", n),
                h.doubles("weather_code", n), h.doubles("precipitation", n), h.doubles("uv_index", n),
                h.doubles("is_day", n), c,
            )
        }
    }
}

class Marine(
    val time: LongArray,
    val waveH: DoubleArray, val waveP: DoubleArray, val waveDir: DoubleArray,
    val sst: DoubleArray, val seaLevel: DoubleArray,
    val curWaveH: Double, val curWaveP: Double, val curWaveDir: Double, val curSst: Double, val curSeaLevel: Double,
) {
    companion object {
        fun parse(json: String): Marine {
            val o = JSONObject(json)
            val h = o.getJSONObject("hourly")
            val t = h.longs("time")
            val n = t.size
            val c = o.optJSONObject("current") ?: JSONObject()
            return Marine(
                t, h.doubles("wave_height", n), h.doubles("wave_period", n), h.doubles("wave_direction", n),
                h.doubles("sea_surface_temperature", n), h.doubles("sea_level_height_msl", n),
                c.num("wave_height"), c.num("wave_period"), c.num("wave_direction"),
                c.num("sea_surface_temperature"), c.num("sea_level_height_msl"),
            )
        }
    }
}

/** Résumé compact d'un spot pour le menu des favoris. */
class SpotSummary(
    val wind: Double, val gust: Double, val dir: Double,
    val waveH: Double, val waveP: Double, val tideRising: Boolean?,
)

object SummaryParser {
    private fun list(json: String): List<JSONObject> {
        val t = json.trim()
        return if (t.startsWith("[")) JSONArray(t).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
        else listOf(JSONObject(t))
    }

    fun parse(windJson: String, marineJson: String?): List<SpotSummary> {
        val w = list(windJson)
        val m = marineJson?.let { list(it) }
        return w.mapIndexed { i, o ->
            val c = o.getJSONObject("current")
            val mo = m?.getOrNull(i)
            val mc = mo?.optJSONObject("current")
            var rising: Boolean? = null
            if (mo != null && mc != null) {
                val h = mo.getJSONObject("hourly")
                val lv = h.doubles("sea_level_height_msl", h.longs("time").size)
                val now = mc.num("sea_level_height_msl")
                val next = lv.lastOrNull { !it.isNaN() }
                if (!now.isNaN() && next != null) rising = next > now
            }
            SpotSummary(
                c.num("wind_speed_10m"), c.num("wind_gusts_10m"), c.num("wind_direction_10m"),
                mc?.num("wave_height") ?: Double.NaN, mc?.num("wave_period") ?: Double.NaN, rising,
            )
        }
    }
}

/** Grille de champ pour la carte : valeurs[pas de temps][point]. */
class Grid(
    val lats: DoubleArray, val lons: DoubleArray,
    val time: LongArray,
    val wind: Array<DoubleArray>, val windDir: Array<DoubleArray>,
    val temp: Array<DoubleArray>, val precip: Array<DoubleArray>,
    val wave: Array<DoubleArray>, val waveDir: Array<DoubleArray>, val sst: Array<DoubleArray>,
    /** Faux si les données de mer (houle, T° eau) n'ont pas été chargées pour cette grille. */
    val hasMarine: Boolean = false,
) {
    val rows get() = lats.size
    val cols get() = lons.size

    companion object {
        /** Les points sont ordonnés ligne par ligne (lat croissante), puis lon croissante. */
        fun parse(lats: DoubleArray, lons: DoubleArray, windJson: String, marineJson: String?): Grid {
            val w = JSONArray(windJson)
            val npts = w.length()
            val t = w.getJSONObject(0).getJSONObject("hourly").longs("time")
            val nt = t.size
            fun field(arr: JSONArray?, key: String): Array<DoubleArray> {
                val res = Array(nt) { DoubleArray(npts) { Double.NaN } }
                if (arr == null) return res
                for (p in 0 until minOf(npts, arr.length())) {
                    val h = arr.getJSONObject(p).getJSONObject("hourly")
                    val v = h.doubles(key, nt)
                    for (k in 0 until nt) res[k][p] = v[k]
                }
                return res
            }
            val m = marineJson?.let { runCatching { JSONArray(it) }.getOrNull() }
            return Grid(
                lats, lons, t,
                field(w, "wind_speed_10m"), field(w, "wind_direction_10m"),
                field(w, "temperature_2m"), field(w, "precipitation"),
                field(m, "wave_height"), field(m, "wave_direction"), field(m, "sea_surface_temperature"),
                hasMarine = m != null,
            )
        }
    }
}

class GeoResult(val name: String, val detail: String, val lat: Double, val lon: Double) {
    companion object {
        fun parse(json: String): List<GeoResult> {
            val a = JSONObject(json).optJSONArray("results") ?: return emptyList()
            return (0 until a.length()).map {
                val o = a.getJSONObject(it)
                GeoResult(
                    o.getString("name"),
                    listOf(o.optString("admin2"), o.optString("admin1"), o.optString("country"))
                        .filter { s -> s.isNotBlank() }.joinToString(", "),
                    o.getDouble("latitude"), o.getDouble("longitude"),
                )
            }
        }
    }
}

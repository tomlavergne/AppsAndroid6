package fr.spotmarine.data

import android.content.Context
import fr.spotmarine.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class Loaded<T>(val data: T, val fetchedAt: Long, val fromCache: Boolean, val error: String? = null)

/**
 * Stratégie « offline first » : chaque réponse JSON est stockée dans filesDir/cache.
 * [peek] renvoie immédiatement la dernière copie connue ; [load] rafraîchit si la copie est trop vieille
 * et retombe sur le cache en cas d'échec réseau.
 */
class WeatherRepository(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "cache").apply { mkdirs() }
    private val prefs = Prefs(app)

    /** Réglage « Wi-Fi seulement » actif et connexion facturée (données mobiles) : on économise le réseau. */
    private fun saveData(): Boolean {
        if (!prefs.wifiOnly) return false
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return false
        return cm.isActiveNetworkMetered
    }

    private fun file(key: String) = File(dir, "$key.json")

    private suspend fun <T> peekRaw(key: String, parse: (String) -> T): Loaded<T>? = withContext(Dispatchers.IO) {
        val f = file(key)
        if (!f.exists()) return@withContext null
        runCatching { Loaded(parse(f.readText()), f.lastModified(), true) }.getOrNull()
    }

    private suspend fun <T> loadRaw(
        key: String, fetch: () -> String, maxAgeMs: Long, force: Boolean, parse: (String) -> T,
    ): Loaded<T> = withContext(Dispatchers.IO) {
        val f = file(key)
        val now = System.currentTimeMillis()
        // Hors force (tirer pour rafraîchir), le cache suffit s'il est récent, ou à tout âge en mode économie
        if (!force && f.exists() && (now - f.lastModified() < maxAgeMs || saveData())) {
            runCatching { return@withContext Loaded(parse(f.readText()), f.lastModified(), true) }
        }
        try {
            val body = fetch()
            val parsed = parse(body)
            val tmp = File(dir, "$key.tmp")
            tmp.writeText(body)
            tmp.renameTo(f)
            Loaded(parsed, System.currentTimeMillis(), false)
        } catch (e: Exception) {
            android.util.Log.w("Previ", "Échec chargement $key", e)
            if (f.exists()) {
                Loaded(parse(f.readText()), f.lastModified(), true, e.message ?: e.javaClass.simpleName)
            } else throw e
        }
    }

    private fun fcKey(spot: Spot, model: String) = "fc_${spot.id}_$model"
    private fun marKey(spot: Spot) = "mar_${spot.id}"

    suspend fun peekForecast(spot: Spot, model: String) = peekRaw(fcKey(spot, model), Forecast::parse)
    suspend fun forecast(spot: Spot, model: String, force: Boolean = false, maxAgeMs: Long = HOUR) =
        loadRaw(fcKey(spot, model), { Http.get(Api.forecast(spot, model)) }, maxAgeMs, force, Forecast::parse)

    suspend fun peekMarine(spot: Spot) = peekRaw(marKey(spot), Marine::parse)
    suspend fun marine(spot: Spot, force: Boolean = false, maxAgeMs: Long = HOUR) =
        loadRaw(marKey(spot), { Http.get(Api.marine(spot)) }, maxAgeMs, force, Marine::parse)

    suspend fun summaries(spots: List<Spot>, force: Boolean = false): Loaded<List<SpotSummary>> {
        val key = "sum_" + spots.joinToString("_") { it.id }.hashCode().toUInt().toString(16)
        return loadRaw(key, {
            val w = Http.get(Api.summaryWind(spots))
            val m = runCatching { Http.get(Api.summaryMarine(spots)) }.getOrNull()
            org.json.JSONObject().put("w", w).put("m", m ?: org.json.JSONObject.NULL).toString()
        }, 20 * MINUTE, force) { raw ->
            val o = org.json.JSONObject(raw)
            SummaryParser.parse(o.getString("w"), if (o.isNull("m")) null else o.getString("m"))
        }
    }

    /**
     * Grille météo de la carte. Open-Meteo décompte un appel par point (quota gratuit : 10 000 / jour) :
     * la mer (houle, T° eau) n'est donc chargée que si [withMarine], c'est-à-dire pour les calques qui l'affichent.
     */
    suspend fun peekGrid(key: String): Loaded<Grid>? {
        val w = peekRaw(key) { it } ?: return null
        val m = peekRaw(key + "_m") { it }
        return runCatching { Loaded(parseGrid(w.data, m?.data), w.fetchedAt, true) }.getOrNull()
    }

    suspend fun grid(spec: GridSpec, force: Boolean = false, withMarine: Boolean = false): Loaded<Grid> {
        // Ordre des points : par ligne (lat), puis colonne (lon).
        val pl = ArrayList<Double>(); val po = ArrayList<Double>()
        for (la in spec.lats) for (lo in spec.lons) { pl += la; po += lo }
        val w = loadRaw(spec.key, {
            org.json.JSONObject().put("spec", spec.encode()).put("w", Http.get(Api.gridWind(pl, po), 40_000)).toString()
        }, 3 * HOUR, force) { org.json.JSONObject(it); it }
        val m = if (withMarine) {
            runCatching {
                loadRaw(spec.key + "_m", { Http.get(Api.gridMarine(pl, po), 40_000) }, 3 * HOUR, force) { org.json.JSONArray(it); it }
            }.getOrNull()
        } else peekRaw(spec.key + "_m") { it }
        if (!w.fromCache) pruneGrids()
        return Loaded(parseGrid(w.data, m?.data), w.fetchedAt, w.fromCache, w.error)
    }

    private fun parseGrid(wind: String, marine: String?): Grid {
        val o = org.json.JSONObject(wind)
        val spec = GridSpec.decode(o.getString("spec")) ?: error("grille sans spec")
        // Ancien format : vent et mer dans le même fichier
        val m = marine ?: o.optString("m").takeIf { it.isNotEmpty() && it != "null" }
        return Grid.parse(spec.lats, spec.lons, o.getString("w"), m)
    }

    /** Garde les 12 grilles les plus récentes, et aucune de plus de 24 h. */
    private fun pruneGrids() {
        val grids = dir.listFiles { f -> f.name.startsWith("grid") }?.sortedByDescending { it.lastModified() } ?: return
        val old = System.currentTimeMillis() - 24 * HOUR
        grids.forEachIndexed { i, f -> if (i >= 24 || f.lastModified() < old) f.delete() }
    }

    suspend fun geocode(q: String): List<GeoResult> = withContext(Dispatchers.IO) {
        GeoResult.parse(Http.get(Api.geocode(q)))
    }

    /** Télécharge prévisions (modèle courant + meilleur modèle) et marine pour tous les favoris. */
    suspend fun cacheAll(spots: List<Spot>, model: String): Int {
        var ok = 0
        for (s in spots) {
            runCatching { forecast(s, Api.BEST, force = true); ok++ }
            if (model != Api.BEST) runCatching { forecast(s, model, force = true) }
            runCatching { marine(s, force = true) }
        }
        return ok
    }

    fun cacheBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0

    fun clear() { dir.listFiles()?.forEach { it.delete() } }

    companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
    }
}

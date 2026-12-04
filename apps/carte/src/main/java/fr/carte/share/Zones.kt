package fr.carte.share

import android.content.ContentValues
import android.os.Handler
import android.os.Looper
import fr.carte.App
import fr.carte.data.Geo
import fr.carte.data.MapStyle
import fr.suite.core.map.TileUrls
import org.json.JSONObject

/**
 * Zones hors ligne, dans le stockage commun ([TileStore]) : leurs tuiles sont épinglées, donc jamais
 * effacées par le cache, et servent aussi aux autres apps de la suite.
 * - carte classique : fonds et noms Esri, clair et sombre, zooms [CLASSIC_MIN]..[CLASSIC_MAX] ;
 * - carte vectorielle : tuiles OpenFreeMap (communes aux deux styles), zooms [VECTOR_MIN]..[VECTOR_MAX].
 * Téléchargement en tâche de fond tant que l'app vit ; repris au lancement suivant.
 */
object Zones {
    const val CLASSIC_MIN = 5
    const val CLASSIC_MAX = 16
    const val VECTOR_MIN = 3
    const val VECTOR_MAX = 14

    /** Au-delà, la zone est refusée (trop longue à télécharger, trop lourde). */
    const val MAX_CLASSIC = 3_000L // par couche (× 4 : fond et noms, clair et sombre)
    const val MAX_VECTOR = 40_000L

    const val RUNNING = 0
    const val DONE = 1
    const val PAUSED = 2

    data class Zone(val id: Long, val name: String, val created: Long, val vector: Boolean, val total: Long, val done: Long, val state: Int)

    private class Def(
        val id: Long, val n: Double, val s: Double, val e: Double, val w: Double,
        val vector: Boolean, val density: Float, val template: String?,
    )

    private val store get() = App.instance.tiles
    private val main = Handler(Looper.getMainLooper())
    private val listeners = LinkedHashSet<() -> Unit>()
    @Volatile private var worker: Thread? = null
    @Volatile private var cancelled = HashSet<Long>()
    private var notifyPending = false

    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }

    private fun changed() {
        main.post {
            if (notifyPending) return@post
            notifyPending = true
            main.postDelayed({ notifyPending = false; listeners.toList().forEach { it() } }, 400)
        }
    }

    /** Tuiles d'une zone, par couche. */
    fun count(n: Double, s: Double, e: Double, w: Double, vector: Boolean) =
        if (vector) Geo.tileCount(n, s, e, w, VECTOR_MIN, VECTOR_MAX) else Geo.tileCount(n, s, e, w, CLASSIC_MIN, CLASSIC_MAX)

    fun tooBig(tiles: Long, vector: Boolean) = tiles > if (vector) MAX_VECTOR else MAX_CLASSIC

    /** Taille annoncée avant le téléchargement. */
    fun estimateBytes(tiles: Long, vector: Boolean) = if (vector) tiles * 35_000 else tiles * 4 * 20_000

    fun list(): List<Zone> = store.readableDatabase.rawQuery(
        "SELECT id, name, created, vector, total, done, state FROM zones ORDER BY created DESC", null,
    ).use { c ->
        val out = ArrayList<Zone>()
        while (c.moveToNext()) out += Zone(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) == 1, c.getLong(4), c.getLong(5), c.getInt(6))
        out
    }

    fun add(name: String, n: Double, s: Double, e: Double, w: Double, vector: Boolean, density: Float) {
        val tiles = count(n, s, e, w, vector)
        store.insertZone(ContentValues().apply {
            put("name", name); put("created", System.currentTimeMillis())
            put("north", n); put("south", s); put("east", e); put("west", w)
            put("vector", if (vector) 1 else 0); put("density", density)
            put("total", if (vector) tiles + STYLE_URLS.size + 1 else tiles * 4)
            put("state", RUNNING)
        })
        start()
    }

    /** Reprend une zone interrompue (ou toutes, au lancement). */
    fun resume(id: Long? = null) {
        val db = store.db()
        if (id != null) db.execSQL("UPDATE zones SET state = ? WHERE id = ? AND state = ?", arrayOf<Any>(RUNNING, id, PAUSED))
        start()
    }

    fun delete(id: Long, done: () -> Unit) {
        synchronized(this) { cancelled = HashSet(cancelled + id) }
        Thread {
            val d = def(id)
            val row = list().firstOrNull { it.id == id }
            if (d != null && row != null) {
                // On libère ce qui a été épinglé (les tuiles restent en cache, effaçables).
                keys(d).take(row.done.toInt()).map { it.first }.chunked(200).forEach { store.pin(it, -1) }
            }
            store.db().delete("zones", "id = ?", arrayOf(id.toString()))
            main.post { done(); changed() }
        }.start()
    }

    private fun def(id: Long): Def? = store.readableDatabase.rawQuery(
        "SELECT north, south, east, west, vector, density, template FROM zones WHERE id = ?", arrayOf(id.toString()),
    ).use { c ->
        if (!c.moveToFirst()) null
        else Def(id, c.getDouble(0), c.getDouble(1), c.getDouble(2), c.getDouble(3), c.getInt(4) == 1, c.getFloat(5), c.getString(6))
    }

    private val STYLE_URLS = listOf(MapStyle.LIGHT, MapStyle.DARK)
    private const val TILEJSON = "https://tiles.openfreemap.org/planet"

    /** Toutes les ressources d'une zone, dans un ordre fixe (pour reprendre là où on s'était arrêté). */
    private fun keys(d: Def): Sequence<Pair<String, String>> = sequence {
        if (d.vector) {
            for (u in STYLE_URLS + TILEJSON) yield(TileStore.WEB + u to u)
            val t = d.template ?: return@sequence
            for (z in VECTOR_MIN..VECTOR_MAX) for (x in Geo.tileX(d.w, z)..Geo.tileX(d.e, z)) for (y in Geo.tileY(d.n, z)..Geo.tileY(d.s, z)) {
                val u = t.replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")
                yield(TileStore.WEB + u to u)
            }
        } else {
            val sources = listOf(false, true).flatMap { dark ->
                listOf(TileUrls.Esri.EsriLightBase, TileUrls.Esri.EsriLightLabels).map { kind ->
                    val k = if (!dark) kind else if (kind == TileUrls.Esri.EsriLightBase) TileUrls.Esri.EsriDarkBase else TileUrls.Esri.EsriDarkLabels
                    TileUrls.sourceName(k, d.density)
                }
            }
            for (z in CLASSIC_MIN..CLASSIC_MAX) for (x in Geo.tileX(d.w, z)..Geo.tileX(d.e, z)) for (y in Geo.tileY(d.n, z)..Geo.tileY(d.s, z)) {
                for (src in sources) {
                    val url = TileUrls.esriUrl(src, z, x, y) ?: continue
                    yield(TileUrls.key(src, z, x, y) to url)
                }
            }
        }
    }

    /** Adresse des tuiles vectorielles du moment (elle change à chaque nouvelle version d'OpenFreeMap). */
    private fun template(): String? = runCatching {
        val f = store.get(TileStore.WEB + TILEJSON, TILEJSON) ?: return null
        JSONObject(f.readText()).getJSONArray("tiles").getString(0)
    }.getOrNull()

    @Synchronized
    private fun start() {
        if (worker?.isAlive == true) return
        worker = Thread({ run() }, "zones").apply { priority = Thread.MIN_PRIORITY; start() }
    }

    private fun run() {
        while (true) {
            val z = list().lastOrNull { it.state == RUNNING } ?: return
            var d = def(z.id) ?: return
            if (d.vector && d.template == null) {
                val t = template()
                if (t == null) { setState(z.id, PAUSED); continue }
                store.db().execSQL("UPDATE zones SET template = ? WHERE id = ?", arrayOf<Any>(t, z.id))
                d = def(z.id) ?: return
            }
            var done = z.done
            var failures = 0
            val batch = ArrayList<String>()
            for ((key, url) in keys(d).drop(z.done.toInt())) {
                if (z.id in cancelled) return
                if (store.get(key, url) == null) {
                    // Tuile vide côté serveur ou réseau coupé : après 15 échecs de suite, on s'arrête.
                    if (++failures >= 15) { flush(z.id, batch, done - (failures - 1)); setState(z.id, PAUSED); break }
                } else {
                    failures = 0
                }
                batch += key
                done++
                if (batch.size >= 40) { flush(z.id, batch, done); changed() }
            }
            if (failures < 15) {
                flush(z.id, batch, done)
                store.db().execSQL("UPDATE zones SET state = ?, total = ? WHERE id = ?", arrayOf<Any>(DONE, done, z.id))
            }
            changed()
        }
    }

    private fun flush(id: Long, batch: ArrayList<String>, done: Long) {
        if (batch.isNotEmpty()) store.pin(batch.toList(), +1)
        batch.clear()
        store.db().execSQL("UPDATE zones SET done = ? WHERE id = ?", arrayOf<Any>(done, id))
    }

    private fun setState(id: Long, state: Int) {
        store.db().execSQL("UPDATE zones SET state = ? WHERE id = ?", arrayOf<Any>(state, id))
        changed()
    }
}

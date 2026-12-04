package fr.carte.share

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import fr.carte.data.Online
import fr.suite.core.map.TileUrls
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Le stockage de carte de toute la suite : chaque tuile (raster Esri ou ressource OpenFreeMap) n'est
 * gardée qu'une fois, ici, et servie aux autres apps par [TileProvider]. Les tuiles des zones hors ligne
 * sont épinglées ; les autres forment un cache limité à [LIMIT], vidé des plus anciennes d'abord.
 */
class TileStore(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "tiles.db", null, 1) {
    private val dir = File(ctx.applicationContext.filesDir, "tiles").apply { mkdirs() }
    private val locks = Array(64) { Any() }
    @Volatile private var writes = 0

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE tiles (key TEXT PRIMARY KEY, file TEXT NOT NULL, size INTEGER NOT NULL, fetched INTEGER NOT NULL, used INTEGER NOT NULL, pins INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX tiles_used ON tiles(pins, used)")
        db.execSQL(
            "CREATE TABLE zones (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, created INTEGER NOT NULL, " +
                "north REAL, south REAL, east REAL, west REAL, vector INTEGER NOT NULL, density REAL NOT NULL, " +
                "template TEXT, total INTEGER NOT NULL DEFAULT 0, done INTEGER NOT NULL DEFAULT 0, state INTEGER NOT NULL DEFAULT 0)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    override fun onConfigure(db: SQLiteDatabase) {
        db.enableWriteAheadLogging()
    }

    private class Row(val file: String, val fetched: Long)

    private fun find(key: String): Row? = readableDatabase.rawQuery("SELECT file, fetched FROM tiles WHERE key = ?", arrayOf(key)).use { c ->
        if (c.moveToFirst()) Row(c.getString(0), c.getLong(1)) else null
    }

    /**
     * La ressource [key] (téléchargée depuis [url] si absente ou périmée). Sans réseau, une copie
     * périmée est servie quand même. Null si rien n'est disponible.
     */
    fun get(key: String, url: String): File? = synchronized(locks[(key.hashCode() and 0x7fffffff) % locks.size]) {
        val now = System.currentTimeMillis()
        val row = find(key)
        val file = row?.let { File(dir, it.file) }?.takeIf { it.exists() }
        if (file != null && row != null && now - row.fetched < TileUrls.maxAge(key)) {
            touch(key, now)
            return file
        }
        val bytes = download(url, esri = !key.startsWith(WEB))
        if (bytes == null) {
            if (file != null) touch(key, now)
            return file
        }
        val name = file?.name ?: name(key)
        val target = File(dir, name.take(2)).apply { mkdirs() }.let { File(it, name) }
        val tmp = File(target.path + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) { tmp.delete(); return file }
        // Android 6 : SQLite sans « ON CONFLICT DO UPDATE » ; les épingles existantes sont gardées.
        val v = ContentValues().apply {
            put("file", "${name.take(2)}/$name"); put("size", bytes.size.toLong()); put("fetched", now); put("used", now)
        }
        if (writableDatabase.update("tiles", v, "key = ?", arrayOf(key)) == 0) {
            v.put("key", key)
            writableDatabase.insert("tiles", null, v)
        }
        if (++writes % 50 == 0) trim()
        return target
    }

    /** Déjà présente (et fraîche ou non) : pour reprendre un téléchargement de zone sans tout refaire. */
    fun has(key: String) = find(key)?.let { File(dir, it.file).exists() } == true

    private fun touch(key: String, now: Long) {
        writableDatabase.execSQL("UPDATE tiles SET used = ? WHERE key = ?", arrayOf<Any>(now, key))
    }

    private fun name(key: String): String =
        MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun download(url: String, esri: Boolean): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", Online.USER_AGENT)
            val code = c.responseCode
            // Tuile vectorielle absente (mer, désert) : une tuile vide, gardée comme telle.
            if (!esri && (code == 204 || code == 404) && url.endsWith(".pbf")) return@runCatching ByteArray(0)
            if (code !in 200..299) return@runCatching null
            // Esri répond parfois 200 avec une erreur en JSON : on ne garde que des images.
            if (esri && c.contentType?.startsWith("image/") != true) return@runCatching null
            c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** Épingle (+1) ou libère (-1) des tuiles d'une zone hors ligne. */
    fun pin(keys: List<String>, delta: Int) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            keys.forEach { db.execSQL("UPDATE tiles SET pins = MAX(0, pins + ?) WHERE key = ?", arrayOf<Any>(delta, it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (delta < 0) trim()
    }

    /** Cache (hors zones) au-delà de [LIMIT] : on retire les tuiles les moins récemment vues. */
    fun trim() {
        val db = writableDatabase
        var total = db.rawQuery("SELECT COALESCE(SUM(size), 0) FROM tiles WHERE pins = 0", null).use { it.moveToFirst(); it.getLong(0) }
        if (total <= LIMIT) return
        val goal = LIMIT * 8 / 10
        val gone = ArrayList<Pair<String, String>>()
        db.rawQuery("SELECT key, file, size FROM tiles WHERE pins = 0 ORDER BY used", null).use { c ->
            while (total > goal && c.moveToNext()) {
                gone += c.getString(0) to c.getString(1)
                total -= c.getLong(2)
            }
        }
        db.beginTransaction()
        try {
            gone.forEach { (k, f) -> File(dir, f).delete(); db.delete("tiles", "key = ?", arrayOf(k)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Taille du cache (hors zones) et des zones, en octets. */
    fun sizes(): Pair<Long, Long> = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM(CASE WHEN pins = 0 THEN size END), 0), COALESCE(SUM(CASE WHEN pins > 0 THEN size END), 0) FROM tiles", null,
    ).use { it.moveToFirst(); it.getLong(0) to it.getLong(1) }

    /** Vide le cache (les zones hors ligne restent). */
    fun clearCache() {
        val files = ArrayList<String>()
        readableDatabase.rawQuery("SELECT file FROM tiles WHERE pins = 0", null).use { c -> while (c.moveToNext()) files += c.getString(0) }
        files.forEach { File(dir, it).delete() }
        writableDatabase.delete("tiles", "pins = 0", null)
    }

    // --- Zones (lues et écrites par Zones) ---

    fun db(): SQLiteDatabase = writableDatabase

    fun insertZone(v: ContentValues) = writableDatabase.insert("zones", null, v)

    companion object {
        const val WEB = "web:"
        const val LIMIT = 300L * 1024 * 1024
    }
}

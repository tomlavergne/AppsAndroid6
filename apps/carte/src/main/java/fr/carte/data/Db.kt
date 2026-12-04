package fr.carte.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Un lieu enregistré. [kind] : HOME, WORK ou PLACE. */
data class Place(val id: Long = 0, val name: String, val lat: Double, val lon: Double, val kind: String = PLACE, val created: Long = 0) {
    companion object {
        const val HOME = "HOME"
        const val WORK = "WORK"
        const val PLACE = "PLACE"
    }
}

/** Un trajet enregistré ; [ended] = 0 tant qu'il est en cours. */
data class Track(
    val id: Long = 0, val name: String, val started: Long, val ended: Long = 0,
    val distance: Double = 0.0, val movingMs: Long = 0, val gain: Double = 0.0,
)

/** Lieux, trajets et leurs points. Tout reste sur le téléphone. */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "carte.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE places (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, kind TEXT NOT NULL, created INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE tracks (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, started INTEGER NOT NULL, ended INTEGER NOT NULL DEFAULT 0, distance REAL NOT NULL DEFAULT 0, moving INTEGER NOT NULL DEFAULT 0, gain REAL NOT NULL DEFAULT 0)")
        db.execSQL("CREATE TABLE points (track INTEGER NOT NULL, t INTEGER NOT NULL, lat REAL NOT NULL, lon REAL NOT NULL, alt REAL, acc REAL NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX points_track ON points(track, t)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    // --- Lieux ---

    fun places(): List<Place> = readableDatabase.rawQuery(
        "SELECT id, name, lat, lon, kind, created FROM places ORDER BY CASE kind WHEN 'HOME' THEN 0 WHEN 'WORK' THEN 1 ELSE 2 END, name COLLATE NOCASE", null,
    ).use { c ->
        val out = ArrayList<Place>()
        while (c.moveToNext()) out += Place(c.getLong(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getString(4), c.getLong(5))
        out
    }

    fun place(id: Long) = places().firstOrNull { it.id == id }

    /** Enregistre (ou met à jour) un lieu. Maison et Travail sont uniques : l'ancien est remplacé. */
    fun save(p: Place): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            if (p.kind != Place.PLACE) db.delete("places", "kind = ? AND id != ?", arrayOf(p.kind, p.id.toString()))
            val v = ContentValues().apply {
                put("name", p.name); put("lat", p.lat); put("lon", p.lon); put("kind", p.kind)
                put("created", if (p.created == 0L) System.currentTimeMillis() else p.created)
            }
            val id = if (p.id == 0L) db.insert("places", null, v) else { db.update("places", v, "id = ?", arrayOf(p.id.toString())); p.id }
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    fun deletePlace(id: Long) { writableDatabase.delete("places", "id = ?", arrayOf(id.toString())) }

    // --- Trajets ---

    private fun track(c: android.database.Cursor) =
        Track(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getDouble(4), c.getLong(5), c.getDouble(6))

    private val trackCols = "id, name, started, ended, distance, moving, gain"

    fun tracks(): List<Track> = readableDatabase.rawQuery("SELECT $trackCols FROM tracks ORDER BY started DESC", null).use { c ->
        val out = ArrayList<Track>()
        while (c.moveToNext()) out += track(c)
        out
    }

    fun track(id: Long): Track? = readableDatabase.rawQuery("SELECT $trackCols FROM tracks WHERE id = ?", arrayOf(id.toString())).use { c ->
        if (c.moveToFirst()) track(c) else null
    }

    fun startTrack(name: String, now: Long): Long = writableDatabase.insert("tracks", null, ContentValues().apply {
        put("name", name); put("started", now)
    })

    fun addPoint(track: Long, f: Fix) {
        writableDatabase.insert("points", null, ContentValues().apply {
            put("track", track); put("t", f.t); put("lat", f.lat); put("lon", f.lon)
            if (f.alt.isNaN()) putNull("alt") else put("alt", f.alt)
            put("acc", f.acc)
        })
    }

    fun points(track: Long): List<Fix> = readableDatabase.rawQuery(
        "SELECT t, lat, lon, alt, acc FROM points WHERE track = ? ORDER BY t", arrayOf(track.toString()),
    ).use { c ->
        val out = ArrayList<Fix>(c.count)
        while (c.moveToNext()) out += Fix(c.getLong(0), c.getDouble(1), c.getDouble(2), if (c.isNull(3)) Double.NaN else c.getDouble(3), c.getFloat(4))
        out
    }

    /** Recalcule et enregistre le bilan ; [ended] > 0 termine le trajet. */
    fun updateStats(track: Long, s: Stats, ended: Long = 0) {
        writableDatabase.update("tracks", ContentValues().apply {
            put("distance", s.distance); put("moving", s.movingMs); put("gain", s.gain)
            if (ended > 0) put("ended", ended)
        }, "id = ?", arrayOf(track.toString()))
    }

    fun renameTrack(id: Long, name: String) {
        writableDatabase.update("tracks", ContentValues().apply { put("name", name) }, "id = ?", arrayOf(id.toString()))
    }

    fun deleteTrack(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("points", "track = ?", arrayOf(id.toString()))
            db.delete("tracks", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

package fr.habitudes.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Habitudes et valeurs notées par jour, dans une base SQLite (aucune bibliothèque). */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "habitudes.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE habits (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, kind TEXT NOT NULL, " +
                "goal INTEGER NOT NULL, unit TEXT NOT NULL, freq TEXT NOT NULL, days INTEGER NOT NULL, times INTEGER NOT NULL, " +
                "moment TEXT NOT NULL, remind_min INTEGER NOT NULL, position INTEGER NOT NULL, archived INTEGER NOT NULL, " +
                "created INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE TABLE entries (habit_id INTEGER NOT NULL, day INTEGER NOT NULL, value INTEGER NOT NULL, " +
                "PRIMARY KEY (habit_id, day))",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private val cols = "id, name, kind, goal, unit, freq, days, times, moment, remind_min, position, archived, created"

    private fun read(c: Cursor) = Habit(
        id = c.getLong(0), name = c.getString(1),
        kind = runCatching { Kind.valueOf(c.getString(2)) }.getOrDefault(Kind.CHECK),
        goal = c.getInt(3), unit = c.getString(4),
        freq = runCatching { Freq.valueOf(c.getString(5)) }.getOrDefault(Freq.DAILY),
        days = c.getInt(6), times = c.getInt(7),
        moment = runCatching { Moment.valueOf(c.getString(8)) }.getOrDefault(Moment.ANY),
        remindMin = c.getInt(9), position = c.getInt(10), archived = c.getInt(11) != 0, created = c.getInt(12),
    )

    /** Habitudes suivies (ou archivées), dans l'ordre choisi. */
    fun habits(archived: Boolean = false): List<Habit> =
        readableDatabase.rawQuery("SELECT $cols FROM habits WHERE archived = ? ORDER BY position, id", arrayOf(if (archived) "1" else "0")).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }

    fun habit(id: Long): Habit? =
        readableDatabase.rawQuery("SELECT $cols FROM habits WHERE id = ?", arrayOf(id.toString())).use { c -> if (c.moveToFirst()) read(c) else null }

    /** Enregistre ; une nouvelle habitude va en fin de liste. Renvoie son id. */
    fun save(h: Habit): Long {
        val v = ContentValues().apply {
            put("name", h.name); put("kind", h.kind.name); put("goal", h.goal); put("unit", h.unit)
            put("freq", h.freq.name); put("days", h.days); put("times", h.times); put("moment", h.moment.name)
            put("remind_min", h.remindMin); put("archived", if (h.archived) 1 else 0); put("created", h.created)
        }
        return if (h.id == 0L) {
            val pos = readableDatabase.rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM habits", null).use { it.moveToFirst(); it.getInt(0) }
            v.put("position", pos)
            writableDatabase.insert("habits", null, v)
        } else {
            writableDatabase.update("habits", v, "id = ?", arrayOf(h.id.toString()))
            h.id
        }
    }

    fun delete(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("entries", "habit_id = ?", arrayOf(id.toString()))
            db.delete("habits", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Nouvel ordre (ids dans l'ordre affiché). */
    fun reorder(ids: List<Long>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEachIndexed { i, id -> db.update("habits", ContentValues().apply { put("position", i) }, "id = ?", arrayOf(id.toString())) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun history(id: Long): History =
        readableDatabase.rawQuery("SELECT day, value FROM entries WHERE habit_id = ?", arrayOf(id.toString())).use { c ->
            buildMap { while (c.moveToNext()) put(c.getInt(0), c.getInt(1)) }
        }

    /** Historique de toutes les habitudes, à partir du jour [from]. */
    fun histories(from: Int = Int.MIN_VALUE): Map<Long, History> {
        val out = HashMap<Long, HashMap<Int, Int>>()
        readableDatabase.rawQuery("SELECT habit_id, day, value FROM entries WHERE day >= ?", arrayOf(from.toString())).use { c ->
            while (c.moveToNext()) out.getOrPut(c.getLong(0)) { HashMap() }[c.getInt(1)] = c.getInt(2)
        }
        return out
    }

    /** Valeur du jour ; 0 efface la ligne. */
    fun set(id: Long, day: Int, value: Int) {
        if (value <= 0) {
            writableDatabase.delete("entries", "habit_id = ? AND day = ?", arrayOf(id.toString(), day.toString()))
        } else {
            writableDatabase.insertWithOnConflict(
                "entries", null,
                ContentValues().apply { put("habit_id", id); put("day", day); put("value", value) },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }
}

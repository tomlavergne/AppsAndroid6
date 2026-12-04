package fr.notes.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Où se trouve une note. */
enum class Shelf { MAIN, ARCHIVE, TRASH }

/** Les notes, dans une base SQLite (aucune bibliothèque). */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "notes.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT NOT NULL, body TEXT NOT NULL, " +
                "checklist INTEGER NOT NULL, color TEXT NOT NULL, pinned INTEGER NOT NULL, archived INTEGER NOT NULL, " +
                "trashed_at INTEGER NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private fun read(c: Cursor) = Note(
        id = c.getLong(0), title = c.getString(1), body = c.getString(2), checklist = c.getInt(3) != 0,
        color = c.getString(4), pinned = c.getInt(5) != 0, archived = c.getInt(6) != 0,
        trashedAt = c.getLong(7), created = c.getLong(8), updated = c.getLong(9),
    )

    private fun query(where: String, order: String, vararg args: String): List<Note> = readableDatabase.rawQuery(
        "SELECT id, title, body, checklist, color, pinned, archived, trashed_at, created, updated FROM notes WHERE $where ORDER BY $order",
        args,
    ).use { c -> buildList { while (c.moveToNext()) add(read(c)) } }

    fun notes(shelf: Shelf): List<Note> = when (shelf) {
        Shelf.MAIN -> query("trashed_at = 0 AND archived = 0", "pinned DESC, updated DESC")
        Shelf.ARCHIVE -> query("trashed_at = 0 AND archived = 1", "updated DESC")
        Shelf.TRASH -> query("trashed_at > 0", "trashed_at DESC")
    }

    /** Toutes les notes hors corbeille (export). */
    fun all(): List<Note> = query("trashed_at = 0", "created")

    fun note(id: Long): Note? = query("id = ?", "id", id.toString()).firstOrNull()

    private fun values(n: Note) = ContentValues().apply {
        put("title", n.title); put("body", n.body); put("checklist", if (n.checklist) 1 else 0)
        put("color", n.color); put("pinned", if (n.pinned) 1 else 0); put("archived", if (n.archived) 1 else 0)
        put("trashed_at", n.trashedAt); put("created", n.created); put("updated", n.updated)
    }

    /** Enregistre la note ; renvoie son id (nouveau si [Note.id] = 0). */
    fun save(n: Note): Long {
        if (n.id == 0L) return writableDatabase.insert("notes", null, values(n))
        writableDatabase.update("notes", values(n), "id = ?", arrayOf(n.id.toString()))
        return n.id
    }

    fun insertAll(notes: List<Note>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            notes.forEach { db.insert("notes", null, values(it.copy(id = 0))) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun delete(id: Long) { writableDatabase.delete("notes", "id = ?", arrayOf(id.toString())) }

    fun emptyTrash() { writableDatabase.delete("notes", "trashed_at > 0", null) }

    /** Supprime les notes restées plus de 30 jours dans la corbeille. */
    fun purge(now: Long) {
        val limit = now - NoteText.TRASH_DAYS * NoteText.DAY
        writableDatabase.delete("notes", "trashed_at > 0 AND trashed_at <= ?", arrayOf(limit.toString()))
    }
}

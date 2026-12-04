package fr.taches.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Listes et tâches, dans une base SQLite (aucune bibliothèque). */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "taches.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE lists (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, position INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT, list_id INTEGER NOT NULL, title TEXT NOT NULL, " +
                "note TEXT NOT NULL, due_day INTEGER NOT NULL, remind_min INTEGER NOT NULL, snooze_at INTEGER NOT NULL, " +
                "notified INTEGER NOT NULL, repeat TEXT NOT NULL, repeat_every INTEGER NOT NULL, anchor INTEGER NOT NULL, " +
                "done_at INTEGER NOT NULL, created INTEGER NOT NULL, position INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX tasks_list ON tasks(list_id)")
        db.insert("lists", null, ContentValues().apply { put("name", "Perso"); put("position", 0) })
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    // --- Listes ---

    fun lists(): List<TaskList> = readableDatabase.rawQuery("SELECT id, name, position FROM lists ORDER BY position, id", null).use { c ->
        buildList { while (c.moveToNext()) add(TaskList(c.getLong(0), c.getString(1), c.getInt(2))) }
    }

    fun addList(name: String): Long {
        val pos = readableDatabase.rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM lists", null).use { it.moveToFirst(); it.getInt(0) }
        return writableDatabase.insert("lists", null, ContentValues().apply { put("name", name); put("position", pos) })
    }

    fun renameList(id: Long, name: String) {
        writableDatabase.update("lists", ContentValues().apply { put("name", name) }, "id = ?", arrayOf(id.toString()))
    }

    /** Supprime la liste et ses tâches. */
    fun deleteList(id: Long) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("tasks", "list_id = ?", arrayOf(id.toString()))
            db.delete("lists", "id = ?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // --- Tâches ---

    private val cols = "id, list_id, title, note, due_day, remind_min, snooze_at, notified, repeat, repeat_every, anchor, done_at, created, position"

    private fun read(c: Cursor) = Task(
        id = c.getLong(0), listId = c.getLong(1), title = c.getString(2), note = c.getString(3),
        dueDay = c.getInt(4), remindMin = c.getInt(5), snoozeAt = c.getLong(6), notified = c.getLong(7),
        repeat = Repeat.of(c.getString(8)), repeatEvery = c.getInt(9), anchor = c.getInt(10),
        doneAt = c.getLong(11), created = c.getLong(12), position = c.getInt(13),
    )

    private fun query(where: String, vararg args: String): List<Task> =
        readableDatabase.rawQuery("SELECT $cols FROM tasks WHERE $where ORDER BY position, created", args).use { c ->
            buildList { while (c.moveToNext()) add(read(c)) }
        }

    /** Tâches d'une liste (0 = toutes). */
    fun tasks(listId: Long = 0): List<Task> = if (listId == 0L) query("1") else query("list_id = ?", listId.toString())

    /** Tâches à faire (rappels). */
    fun open(): List<Task> = query("done_at = 0")

    fun task(id: Long): Task? = query("id = ?", id.toString()).firstOrNull()

    private fun values(t: Task) = ContentValues().apply {
        put("list_id", t.listId); put("title", t.title); put("note", t.note); put("due_day", t.dueDay)
        put("remind_min", t.remindMin); put("snooze_at", t.snoozeAt); put("notified", t.notified)
        put("repeat", t.repeat.name); put("repeat_every", t.repeatEvery); put("anchor", t.anchor)
        put("done_at", t.doneAt); put("created", t.created); put("position", t.position)
    }

    /** Enregistre la tâche ; une nouvelle ([Task.id] = 0) va en bas de sa liste. Renvoie son id. */
    fun save(t: Task): Long {
        if (t.id == 0L) {
            val pos = readableDatabase.rawQuery("SELECT COALESCE(MAX(position), -1) + 1 FROM tasks WHERE list_id = ?", arrayOf(t.listId.toString()))
                .use { it.moveToFirst(); it.getInt(0) }
            return writableDatabase.insert("tasks", null, values(t.copy(position = pos)))
        }
        writableDatabase.update("tasks", values(t), "id = ?", arrayOf(t.id.toString()))
        return t.id
    }

    /** Remet une tâche supprimée (« Annuler »), avec son id. */
    fun restore(t: Task) {
        writableDatabase.insertWithOnConflict("tasks", null, values(t).apply { put("id", t.id) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun delete(id: Long) { writableDatabase.delete("tasks", "id = ?", arrayOf(id.toString())) }

    /** Supprime les tâches terminées d'une liste (0 = toutes). */
    fun clearDone(listId: Long) {
        if (listId == 0L) writableDatabase.delete("tasks", "done_at > 0", null)
        else writableDatabase.delete("tasks", "done_at > 0 AND list_id = ?", arrayOf(listId.toString()))
    }

    /** Nouvel ordre choisi à la main : les positions suivent l'ordre de [ids]. */
    fun reorder(ids: List<Long>, positions: List<Int>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ids.forEachIndexed { i, id ->
                db.update("tasks", ContentValues().apply { put("position", positions[i]) }, "id = ?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}

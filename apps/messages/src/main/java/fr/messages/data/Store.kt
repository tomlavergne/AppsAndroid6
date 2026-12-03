package fr.messages.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Données propres à l'app dans SQLite `messages.db` : archivage et épingles des conversations,
 * envois programmés, numéros bloqués sous Android 6. Les messages eux-mêmes restent dans le
 * provider Telephony (voir [Threads]). Méthodes bloquantes : à appeler hors du fil principal.
 */
class Store(ctx: Context) {
    private val db = Db(ctx).writableDatabase

    private val _meta = MutableStateFlow<Map<Long, ThreadMeta>>(emptyMap())
    val meta: StateFlow<Map<Long, ThreadMeta>> = _meta
    private val _scheduled = MutableStateFlow<List<Scheduled>>(emptyList())
    /** Envois programmés, le plus proche en premier. */
    val scheduled: StateFlow<List<Scheduled>> = _scheduled

    fun reloadAll() {
        reloadMeta(); reloadScheduled()
    }

    // ---------------------------------------------------------------- conversations

    private fun reloadMeta() {
        _meta.value = db.rawQuery("SELECT thread_id, archived, pinned FROM thread_meta", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getLong(0), ThreadMeta(c.getLong(0), c.getInt(1) == 1, c.getInt(2) == 1)) }
        }
    }

    fun setArchived(ids: Collection<Long>, archived: Boolean) = updateMeta(ids) { it.copy(archived = archived, pinned = it.pinned && !archived) }

    fun setPinned(ids: Collection<Long>, pinned: Boolean) = updateMeta(ids) { it.copy(pinned = pinned) }

    private fun updateMeta(ids: Collection<Long>, f: (ThreadMeta) -> ThreadMeta) {
        tx {
            for (id in ids) {
                val m = f(_meta.value[id] ?: ThreadMeta(id, archived = false, pinned = false))
                db.insertWithOnConflict("thread_meta", null, ContentValues().apply {
                    put("thread_id", id); put("archived", if (m.archived) 1 else 0); put("pinned", if (m.pinned) 1 else 0)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        reloadMeta()
    }

    /** Oublie l'état de conversations supprimées. */
    fun forget(ids: Collection<Long>) {
        tx { ids.forEach { db.delete("thread_meta", "thread_id=?", arrayOf(it.toString())) } }
        reloadMeta()
    }

    // ---------------------------------------------------------------- envois programmés

    private fun reloadScheduled() {
        _scheduled.value = db.rawQuery("SELECT * FROM scheduled ORDER BY at", null).use { c ->
            buildList { while (c.moveToNext()) add(c.scheduled()) }
        }
    }

    private fun Cursor.scheduled() = Scheduled(
        id = getLong(getColumnIndexOrThrow("id")),
        addresses = getString(getColumnIndexOrThrow("addresses")).split(';').filter { it.isNotEmpty() },
        body = getString(getColumnIndexOrThrow("body")),
        files = filesFromJson(getString(getColumnIndexOrThrow("files"))),
        subId = getInt(getColumnIndexOrThrow("sub_id")),
        at = getLong(getColumnIndexOrThrow("at")),
        failed = getInt(getColumnIndexOrThrow("failed")) == 1,
    )

    fun scheduled(id: Long): Scheduled? =
        db.rawQuery("SELECT * FROM scheduled WHERE id=?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.scheduled() else null }

    /** Ajoute ou met à jour (id > 0) un envoi programmé ; renvoie son id. */
    fun saveScheduled(s: Scheduled): Long {
        val v = ContentValues().apply {
            put("addresses", s.addresses.joinToString(";")); put("body", s.body); put("files", filesToJson(s.files))
            put("sub_id", s.subId); put("at", s.at); put("failed", if (s.failed) 1 else 0)
        }
        val id = if (s.id > 0) { db.update("scheduled", v, "id=?", arrayOf(s.id.toString())); s.id } else db.insert("scheduled", null, v)
        reloadScheduled()
        return id
    }

    fun deleteScheduled(id: Long) {
        db.delete("scheduled", "id=?", arrayOf(id.toString()))
        reloadScheduled()
    }

    // ---------------------------------------------------------------- blocage (Android 6)

    fun blockedLocal(): List<String> =
        db.rawQuery("SELECT number FROM blocked ORDER BY number", null).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    fun blockLocal(number: String) {
        db.insertWithOnConflict("blocked", null, ContentValues().apply { put("number", Phone.normalize(number)) }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun unblockLocal(number: String) {
        db.delete("blocked", "number=?", arrayOf(number))
    }

    // ---------------------------------------------------------------- sauvegarde

    /** État des conversations par clé de destinataires (les ids changent d'un téléphone à l'autre). */
    fun exportMeta(keyOf: (Long) -> String?): List<Pair<String, ThreadMeta>> =
        _meta.value.values.mapNotNull { m -> keyOf(m.threadId)?.let { it to m } }

    fun importMeta(list: List<ThreadMeta>) {
        tx {
            list.forEach { m ->
                db.insertWithOnConflict("thread_meta", null, ContentValues().apply {
                    put("thread_id", m.threadId); put("archived", if (m.archived) 1 else 0); put("pinned", if (m.pinned) 1 else 0)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
        reloadMeta()
    }

    private inline fun <T> tx(block: () -> T): T {
        db.beginTransaction()
        try {
            return block().also { db.setTransactionSuccessful() }
        } finally {
            db.endTransaction()
        }
    }

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "messages.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE thread_meta (thread_id INTEGER PRIMARY KEY, archived INTEGER NOT NULL DEFAULT 0, pinned INTEGER NOT NULL DEFAULT 0)")
            db.execSQL(
                "CREATE TABLE scheduled (id INTEGER PRIMARY KEY AUTOINCREMENT, addresses TEXT NOT NULL, body TEXT NOT NULL, " +
                    "files TEXT NOT NULL DEFAULT '[]', sub_id INTEGER NOT NULL DEFAULT -1, at INTEGER NOT NULL, failed INTEGER NOT NULL DEFAULT 0)"
            )
            db.execSQL("CREATE TABLE blocked (number TEXT PRIMARY KEY)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }

    companion object {
        fun filesToJson(files: List<StoredFile>): String = JSONArray().apply {
            files.forEach { put(JSONObject().put("path", it.path).put("mime", it.mime).put("name", it.name)) }
        }.toString()

        fun filesFromJson(s: String?): List<StoredFile> {
            val a = runCatching { JSONArray(s ?: "[]") }.getOrElse { JSONArray() }
            return (0 until a.length()).map { a.getJSONObject(it) }.map { StoredFile(it.getString("path"), it.getString("mime"), it.optString("name")) }
        }
    }
}

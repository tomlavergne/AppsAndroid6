package fr.dictaphone.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/** Les enregistrements (nom, date, durée, corbeille). Les sons eux-mêmes sont des fichiers, voir [Files]. */
class Db(private val ctx: Context) : SQLiteOpenHelper(ctx, "dictaphone.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE rec (id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT NOT NULL UNIQUE, name TEXT NOT NULL, " +
                "created INTEGER NOT NULL, duration INTEGER NOT NULL, size INTEGER NOT NULL, trashed_at INTEGER NOT NULL DEFAULT 0)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private fun Cursor.rec() = Rec(getLong(0), getString(1), getString(2), getLong(3), getLong(4), getLong(5), getLong(6))
    private val cols = arrayOf("id", "key", "name", "created", "duration", "size", "trashed_at")

    @Synchronized fun list(trashed: Boolean): List<Rec> =
        readableDatabase.query("rec", cols, if (trashed) "trashed_at > 0" else "trashed_at = 0", null, null, null,
            if (trashed) "trashed_at DESC" else "created DESC").use { c ->
            val out = ArrayList<Rec>(c.count)
            while (c.moveToNext()) out += c.rec()
            out
        }

    @Synchronized fun get(id: Long): Rec? =
        readableDatabase.query("rec", cols, "id = ?", arrayOf("$id"), null, null, null).use { if (it.moveToFirst()) it.rec() else null }

    @Synchronized fun has(key: String): Boolean =
        readableDatabase.query("rec", arrayOf("id"), "key = ?", arrayOf(key), null, null, null).use { it.moveToFirst() }

    @Synchronized fun insert(r: Rec): Long = writableDatabase.insertOrThrow("rec", null, ContentValues().apply {
        put("key", r.key); put("name", r.name); put("created", r.created)
        put("duration", r.durationMs); put("size", r.size); put("trashed_at", r.trashedAt)
    })

    @Synchronized fun rename(id: Long, name: String) {
        writableDatabase.update("rec", ContentValues().apply { put("name", name) }, "id = ?", arrayOf("$id"))
    }

    @Synchronized fun setTrashed(id: Long, at: Long) {
        writableDatabase.update("rec", ContentValues().apply { put("trashed_at", at) }, "id = ?", arrayOf("$id"))
    }

    /** Après une coupe qui remplace l'original. */
    @Synchronized fun setMedia(id: Long, durationMs: Long, size: Long) {
        writableDatabase.update("rec", ContentValues().apply { put("duration", durationMs); put("size", size) }, "id = ?", arrayOf("$id"))
    }

    /** Supprime pour de bon : la ligne et les fichiers. */
    @Synchronized fun delete(r: Rec) {
        writableDatabase.delete("rec", "id = ?", arrayOf("${r.id}"))
        Files.m4a(ctx, r.key).delete()
        Files.wave(ctx, r.key).delete()
    }

    fun emptyTrash() = list(trashed = true).forEach(::delete)

    /** Corbeille de plus de 30 jours. */
    fun purge(now: Long) = list(trashed = true).filter { Trash.expired(it.trashedAt, now) }.forEach(::delete)
}

/** Les fichiers d'un enregistrement, dans le dossier privé de l'app. */
object Files {
    fun dir(ctx: Context) = File(ctx.filesDir, "rec").apply { mkdirs() }
    fun m4a(ctx: Context, key: String) = File(dir(ctx), "$key.m4a")
    fun wave(ctx: Context, key: String) = File(dir(ctx), "$key.wave")
    /** Son en cours d'enregistrement (AAC brut, lisible même coupé net). */
    fun part(ctx: Context, key: String) = File(dir(ctx), "$key.aac")

    fun readWave(ctx: Context, key: String): ByteArray = runCatching { wave(ctx, key).readBytes() }.getOrDefault(ByteArray(0))

    /** Place libre restante. En dessous de [LOW_SPACE], l'enregistrement s'arrête. */
    fun free(ctx: Context) = ctx.filesDir.usableSpace
    const val LOW_SPACE = 30L * 1000 * 1000
}

package fr.navigateur.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** Une page : favori, entrée d'historique ou suggestion. */
data class Page(val url: String, val title: String, val time: Long = 0)

/** Un fichier téléchargé : [uri] = content:// (Android 10+) ou chemin du fichier. */
data class Download(val id: Long, val name: String, val uri: String, val mime: String, val size: Long, val time: Long, val done: Boolean)

/** Favoris, historique et téléchargements, dans une base SQLite (aucune bibliothèque). */
class Db(ctx: Context) : SQLiteOpenHelper(ctx, "navigateur.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE bookmarks (url TEXT PRIMARY KEY, title TEXT NOT NULL, created INTEGER NOT NULL)")
        // Une ligne par adresse : la dernière visite compte.
        db.execSQL("CREATE TABLE history (url TEXT PRIMARY KEY, title TEXT NOT NULL, visited INTEGER NOT NULL, visits INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX history_visited ON history(visited)")
        db.execSQL(
            "CREATE TABLE downloads (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, uri TEXT NOT NULL, " +
                "mime TEXT NOT NULL, size INTEGER NOT NULL, time INTEGER NOT NULL, done INTEGER NOT NULL)",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private fun pages(sql: String, vararg args: String): List<Page> = readableDatabase.rawQuery(sql, args).use { c ->
        buildList { while (c.moveToNext()) add(Page(c.getString(0), c.getString(1), c.getLong(2))) }
    }

    // --- Favoris ---

    fun bookmarks(query: String = ""): List<Page> =
        pages("SELECT url, title, created FROM bookmarks WHERE url LIKE ?1 OR title LIKE ?1 ORDER BY created DESC", "%$query%")

    fun isBookmarked(url: String) =
        readableDatabase.rawQuery("SELECT 1 FROM bookmarks WHERE url = ?", arrayOf(url)).use { it.moveToFirst() }

    fun addBookmark(url: String, title: String) {
        writableDatabase.insertWithOnConflict("bookmarks", null, ContentValues().apply {
            put("url", url); put("title", title.ifBlank { url }); put("created", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun renameBookmark(url: String, title: String) {
        writableDatabase.update("bookmarks", ContentValues().apply { put("title", title) }, "url = ?", arrayOf(url))
    }

    fun removeBookmark(url: String) { writableDatabase.delete("bookmarks", "url = ?", arrayOf(url)) }

    // --- Historique ---

    fun visit(url: String, title: String) {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val updated = db.compileStatement("UPDATE history SET visited = ?, visits = visits + 1, title = CASE WHEN ? = '' THEN title ELSE ? END WHERE url = ?").use {
            it.bindLong(1, now); it.bindString(2, title); it.bindString(3, title); it.bindString(4, url)
            it.executeUpdateDelete()
        }
        if (updated == 0) db.insert("history", null, ContentValues().apply {
            put("url", url); put("title", title); put("visited", now); put("visits", 1)
        })
    }

    fun setTitle(url: String, title: String) {
        if (title.isBlank()) return
        writableDatabase.update("history", ContentValues().apply { put("title", title) }, "url = ?", arrayOf(url))
    }

    fun history(query: String = "", limit: Int = 500): List<Page> =
        pages("SELECT url, title, visited FROM history WHERE url LIKE ?1 OR title LIKE ?1 ORDER BY visited DESC LIMIT $limit", "%$query%")

    /** Suggestions pendant la frappe : favoris d'abord, puis les sites les plus visités. */
    fun suggest(query: String, limit: Int = 6): List<Page> {
        if (query.isBlank()) return emptyList()
        val q = "%$query%"
        val b = pages("SELECT url, title, created FROM bookmarks WHERE url LIKE ?1 OR title LIKE ?1 LIMIT $limit", q)
        val h = pages("SELECT url, title, visited FROM history WHERE url LIKE ?1 OR title LIKE ?1 ORDER BY visits DESC, visited DESC LIMIT $limit", q)
        return (b + h).distinctBy { it.url }.take(limit)
    }

    fun removeHistory(url: String) { writableDatabase.delete("history", "url = ?", arrayOf(url)) }

    /** Efface l'historique depuis [since] (0 = tout). */
    fun clearHistory(since: Long = 0) { writableDatabase.delete("history", "visited >= ?", arrayOf(since.toString())) }

    // --- Téléchargements ---

    fun downloads(): List<Download> = readableDatabase.rawQuery(
        "SELECT id, name, uri, mime, size, time, done FROM downloads ORDER BY time DESC", null,
    ).use { c ->
        buildList { while (c.moveToNext()) add(Download(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4), c.getLong(5), c.getInt(6) != 0)) }
    }

    fun addDownload(name: String, uri: String, mime: String): Long = writableDatabase.insert("downloads", null, ContentValues().apply {
        put("name", name); put("uri", uri); put("mime", mime); put("size", -1L); put("time", System.currentTimeMillis()); put("done", 0)
    })

    fun finishDownload(id: Long, size: Long, ok: Boolean) {
        if (!ok) { removeDownload(id); return }
        writableDatabase.update("downloads", ContentValues().apply { put("size", size); put("done", 1) }, "id = ?", arrayOf(id.toString()))
    }

    fun removeDownload(id: Long) { writableDatabase.delete("downloads", "id = ?", arrayOf(id.toString())) }
}

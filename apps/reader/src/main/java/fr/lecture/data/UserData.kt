package fr.lecture.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Livre connu de l'app. [percent] de 0 à 1 ; position = chapitre [spine] + décalage [pos] dans son texte. */
data class Book(
    val key: String,
    val uri: String?,
    val title: String,
    val author: String,
    val added: Long,
    val opened: Long,
    val spine: Int,
    val pos: Int,
    val percent: Double,
    val status: Int,
    /** Fichier trouvé au dernier scan (ou ouvert depuis une autre app). */
    val present: Boolean,
    /** Retiré de la liste par l'utilisateur. */
    val hidden: Boolean,
    val isProtected: Boolean,
    /** Titre du chapitre où l'on s'est arrêté (pour l'accueil). */
    val chapter: String = "",
) {
    val visible get() = present && !hidden && uri != null

    companion object {
        const val NEW = 0
        const val READING = 1
        const val DONE = 2
    }
}

class Bookmark(val id: Long, val spine: Int, val pos: Int, val snippet: String, val created: Long)

class Highlight(val id: Long, val spine: Int, val start: Int, val end: Int, val color: Int, val text: String, val note: String, val created: Long)

/**
 * Données de l'app dans SQLite `lecture.db`. Les méthodes sont bloquantes : à appeler hors du
 * fil principal (Dispatchers.IO). [books] est republié après chaque changement de la liste.
 */
class UserData(ctx: Context) {
    private val db = Db(ctx).writableDatabase

    private val _books = MutableStateFlow<List<Book>?>(null)
    /** Tous les livres connus, y compris absents ou masqués ; null avant le premier chargement. */
    val books: StateFlow<List<Book>?> = _books

    fun reload() {
        _books.value = db.rawQuery("SELECT * FROM book", null).use { c -> buildList { while (c.moveToNext()) add(c.book()) } }
    }

    fun book(key: String): Book? =
        db.rawQuery("SELECT * FROM book WHERE key=?", arrayOf(key)).use { if (it.moveToFirst()) it.book() else null }

    private fun Cursor.book() = Book(
        key = str("key")!!, uri = str("uri"), title = str("title").orEmpty(), author = str("author").orEmpty(),
        added = long("added"), opened = long("opened"), spine = int("spine"), pos = int("pos"),
        percent = getDouble(getColumnIndexOrThrow("percent")), status = int("status"),
        present = int("present") == 1, hidden = int("hidden") == 1, isProtected = int("protected") == 1,
        chapter = str("chapter").orEmpty(),
    )

    // ---------------------------------------------------------------- scan

    class KnownFile(val size: Long, val modified: Long, val key: String)

    fun knownFile(uri: String): KnownFile? =
        db.rawQuery("SELECT size, modified, key FROM file WHERE uri=?", arrayOf(uri))
            .use { if (it.moveToFirst()) KnownFile(it.getLong(0), it.getLong(1), it.getString(2)) else null }

    fun rememberFile(uri: String, size: Long, modified: Long, key: String) {
        db.insertWithOnConflict("file", null, ContentValues().apply {
            put("uri", uri); put("size", size); put("modified", modified); put("key", key)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Ajoute le livre ou met à jour son fichier et ses métadonnées ; position et notes sont conservées. */
    fun upsertBook(key: String, uri: String, title: String, author: String, fromFolder: Boolean, isProtected: Boolean) {
        val v = ContentValues().apply {
            put("uri", uri); put("title", title); put("author", author); put("present", 1)
            put("protected", if (isProtected) 1 else 0)
            if (fromFolder) put("source", 0)
        }
        if (db.update("book", v, "key=?", arrayOf(key)) == 0) {
            v.put("key", key); v.put("added", System.currentTimeMillis()); v.put("source", if (fromFolder) 0 else 1)
            db.insert("book", null, v)
        }
    }

    /** Après un scan : les livres des dossiers qui n'y sont plus sont marqués absents. */
    fun markAbsentExcept(found: Set<String>) {
        db.beginTransaction()
        try {
            db.rawQuery("SELECT key FROM book WHERE source=0 AND present=1", null).use { c ->
                while (c.moveToNext()) {
                    val k = c.getString(0)
                    if (k !in found) db.update("book", ContentValues().apply { put("present", 0) }, "key=?", arrayOf(k))
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------------------------------------------------------------- état d'un livre

    fun saveProgress(key: String, spine: Int, pos: Int, percent: Double, chapter: String) {
        db.update("book", ContentValues().apply {
            put("spine", spine); put("pos", pos); put("percent", percent); put("chapter", chapter)
            put("opened", System.currentTimeMillis())
            put("status", if (percent >= 0.999) Book.DONE else Book.READING)
        }, "key=?", arrayOf(key))
    }

    fun setStatus(key: String, status: Int) {
        db.update("book", ContentValues().apply {
            put("status", status)
            when (status) {
                Book.NEW -> { put("spine", 0); put("pos", 0); put("percent", 0.0) }
                Book.DONE -> put("percent", 1.0)
            }
        }, "key=?", arrayOf(key))
    }

    fun setHidden(key: String, hidden: Boolean) {
        db.update("book", ContentValues().apply { put("hidden", if (hidden) 1 else 0) }, "key=?", arrayOf(key))
    }

    fun unhideAll() {
        db.update("book", ContentValues().apply { put("hidden", 0) }, "hidden=1", null)
    }

    // ---------------------------------------------------------------- marque-pages et notes

    fun bookmarks(key: String): List<Bookmark> =
        db.rawQuery("SELECT id, spine, pos, snippet, created FROM bookmark WHERE book=? ORDER BY spine, pos", arrayOf(key)).use { c ->
            buildList { while (c.moveToNext()) add(Bookmark(c.getLong(0), c.getInt(1), c.getInt(2), c.getString(3).orEmpty(), c.getLong(4))) }
        }

    fun addBookmark(key: String, spine: Int, pos: Int, snippet: String): Long =
        db.insert("bookmark", null, ContentValues().apply {
            put("book", key); put("spine", spine); put("pos", pos); put("snippet", snippet); put("created", System.currentTimeMillis())
        })

    /** Marque-pages de tous les livres, avec la clé du livre, du plus récent au plus ancien. */
    fun allBookmarks(): List<Pair<String, Bookmark>> =
        db.rawQuery("SELECT book, id, spine, pos, snippet, created FROM bookmark ORDER BY created DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to Bookmark(c.getLong(1), c.getInt(2), c.getInt(3), c.getString(4).orEmpty(), c.getLong(5))) }
        }

    /** Surlignages et notes de tous les livres, avec la clé du livre, du plus récent au plus ancien. */
    fun allHighlights(): List<Pair<String, Highlight>> =
        db.rawQuery("SELECT book, id, spine, start, stop, color, text, note, created FROM highlight ORDER BY created DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) add(c.getString(0) to Highlight(c.getLong(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5),
                    c.getString(6).orEmpty(), c.getString(7).orEmpty(), c.getLong(8)))
            }
        }

    fun deleteBookmark(id: Long) = db.delete("bookmark", "id=?", arrayOf(id.toString()))

    fun highlights(key: String): List<Highlight> =
        db.rawQuery("SELECT id, spine, start, stop, color, text, note, created FROM highlight WHERE book=? ORDER BY spine, start", arrayOf(key)).use { c ->
            buildList {
                while (c.moveToNext()) add(Highlight(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4),
                    c.getString(5).orEmpty(), c.getString(6).orEmpty(), c.getLong(7)))
            }
        }

    fun addHighlight(key: String, spine: Int, start: Int, end: Int, color: Int, text: String, note: String): Long =
        db.insert("highlight", null, ContentValues().apply {
            put("book", key); put("spine", spine); put("start", start); put("stop", end); put("color", color)
            put("text", text); put("note", note); put("created", System.currentTimeMillis())
        })

    fun updateHighlight(id: Long, color: Int, note: String) =
        db.update("highlight", ContentValues().apply { put("color", color); put("note", note) }, "id=?", arrayOf(id.toString()))

    fun deleteHighlight(id: Long) = db.delete("highlight", "id=?", arrayOf(id.toString()))

    // ---------------------------------------------------------------- sauvegarde

    /** Livres ayant une position, des marque-pages ou des notes. */
    fun exportAll(): List<Backup.BookData> {
        val all = db.rawQuery("SELECT * FROM book", null).use { c -> buildList { while (c.moveToNext()) add(c.book()) } }
        return all.mapNotNull { b ->
            val marks = bookmarks(b.key).map { Backup.Mark(it.spine, it.pos, it.snippet, it.created) }
            val notes = highlights(b.key).map { Backup.Note(it.spine, it.start, it.end, it.color, it.text, it.note, it.created) }
            if (b.opened == 0L && b.status == Book.NEW && marks.isEmpty() && notes.isEmpty()) return@mapNotNull null
            Backup.BookData(b.key, b.title, b.author, b.spine, b.pos, b.percent, b.status, b.opened, marks, notes)
        }
    }

    class ImportResult(val books: Int, val matched: Int, val bookmarks: Int, val highlights: Int)

    /**
     * Fusionne une sauvegarde. La position la plus récente l'emporte ; marque-pages et notes
     * s'ajoutent s'ils n'existent pas déjà. Un livre absent est gardé en attente : ses notes
     * réapparaîtront quand son fichier sera trouvé.
     */
    fun importAll(saved: List<Backup.BookData>): ImportResult {
        var matched = 0
        var marks = 0
        var notes = 0
        db.beginTransaction()
        try {
            val local = db.rawQuery("SELECT key, title, author FROM book", null).use { c ->
                buildList { while (c.moveToNext()) add(Backup.Local(c.getString(0), c.getString(1).orEmpty(), c.getString(2).orEmpty())) }
            }
            for (b in saved) {
                val key = Backup.match(b, local)?.also { matched++ } ?: b.key.also { k ->
                    db.insertWithOnConflict("book", null, ContentValues().apply {
                        put("key", k); put("title", b.title); put("author", b.author); put("present", 0)
                        put("added", System.currentTimeMillis()); put("source", 0)
                    }, SQLiteDatabase.CONFLICT_IGNORE)
                }
                val current = book(key)
                if (current != null && b.opened > current.opened) {
                    db.update("book", ContentValues().apply {
                        put("spine", b.spine); put("pos", b.pos); put("percent", b.percent)
                        put("status", b.status); put("opened", b.opened)
                    }, "key=?", arrayOf(key))
                }
                val haveMarks = bookmarks(key).map { it.spine to it.pos }.toSet()
                b.bookmarks.filter { (it.spine to it.pos) !in haveMarks }.forEach {
                    db.insert("bookmark", null, ContentValues().apply {
                        put("book", key); put("spine", it.spine); put("pos", it.pos); put("snippet", it.snippet); put("created", it.created)
                    })
                    marks++
                }
                val haveNotes = highlights(key).map { Triple(it.spine, it.start, it.end) }.toSet()
                b.highlights.filter { Triple(it.spine, it.start, it.end) !in haveNotes }.forEach {
                    db.insert("highlight", null, ContentValues().apply {
                        put("book", key); put("spine", it.spine); put("start", it.start); put("stop", it.end)
                        put("color", it.color); put("text", it.text); put("note", it.note); put("created", it.created)
                    })
                    notes++
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        reload()
        return ImportResult(saved.size, matched, marks, notes)
    }

    private fun Cursor.str(c: String): String? = getString(getColumnIndexOrThrow(c))
    private fun Cursor.int(c: String) = getInt(getColumnIndexOrThrow(c))
    private fun Cursor.long(c: String) = getLong(getColumnIndexOrThrow(c))

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "lecture.db", null, 2) {
        override fun onCreate(db: SQLiteDatabase) {
            // source : 0 = trouvé dans un dossier surveillé, 1 = ouvert depuis une autre app
            db.execSQL(
                """CREATE TABLE book(key TEXT PRIMARY KEY, uri TEXT, title TEXT, author TEXT,
                   added INTEGER NOT NULL DEFAULT 0, opened INTEGER NOT NULL DEFAULT 0,
                   spine INTEGER NOT NULL DEFAULT 0, pos INTEGER NOT NULL DEFAULT 0, percent REAL NOT NULL DEFAULT 0,
                   status INTEGER NOT NULL DEFAULT 0, present INTEGER NOT NULL DEFAULT 1, hidden INTEGER NOT NULL DEFAULT 0,
                   source INTEGER NOT NULL DEFAULT 0, protected INTEGER NOT NULL DEFAULT 0, chapter TEXT)"""
            )
            db.execSQL("CREATE TABLE file(uri TEXT PRIMARY KEY, size INTEGER, modified INTEGER, key TEXT)")
            db.execSQL(
                """CREATE TABLE bookmark(id INTEGER PRIMARY KEY AUTOINCREMENT, book TEXT NOT NULL,
                   spine INTEGER NOT NULL, pos INTEGER NOT NULL, snippet TEXT, created INTEGER)"""
            )
            db.execSQL("CREATE INDEX bookmark_book ON bookmark(book)")
            db.execSQL(
                """CREATE TABLE highlight(id INTEGER PRIMARY KEY AUTOINCREMENT, book TEXT NOT NULL,
                   spine INTEGER NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, color INTEGER NOT NULL DEFAULT 0,
                   text TEXT, note TEXT, created INTEGER)"""
            )
            db.execSQL("CREATE INDEX highlight_book ON highlight(book)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // v2 : titre du chapitre en cours, affiché sur l'accueil
            if (oldVersion < 2) db.execSQL("ALTER TABLE book ADD COLUMN chapter TEXT")
        }
    }
}

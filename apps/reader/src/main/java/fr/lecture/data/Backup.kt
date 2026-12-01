package fr.lecture.data

import fr.lecture.epub.Markup
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sauvegarde JSON des positions de lecture, marque-pages, surlignages et notes. Un livre est
 * retrouvé par sa clé (identifiant + taille), sinon par son identifiant seul (autre fichier de
 * la même édition), sinon par titre et auteur.
 */
object Backup {
    class Mark(val spine: Int, val pos: Int, val snippet: String, val created: Long)
    class Note(val spine: Int, val start: Int, val end: Int, val color: Int, val text: String, val note: String, val created: Long)

    class BookData(
        val key: String, val title: String, val author: String,
        val spine: Int, val pos: Int, val percent: Double, val status: Int, val opened: Long,
        val bookmarks: List<Mark>, val highlights: List<Note>,
    )

    fun toJson(books: List<BookData>, savedAt: Long): String = JSONObject().apply {
        put("format", "lecture-backup")
        put("version", 1)
        put("savedAt", savedAt)
        put("books", JSONArray().apply {
            books.forEach { b ->
                put(JSONObject().apply {
                    put("key", b.key); put("title", b.title); put("author", b.author)
                    put("spine", b.spine); put("pos", b.pos); put("percent", b.percent)
                    put("status", b.status); put("opened", b.opened)
                    put("bookmarks", JSONArray().apply {
                        b.bookmarks.forEach { m ->
                            put(JSONObject().put("spine", m.spine).put("pos", m.pos).put("snippet", m.snippet).put("created", m.created))
                        }
                    })
                    put("highlights", JSONArray().apply {
                        b.highlights.forEach { h ->
                            put(JSONObject().put("spine", h.spine).put("start", h.start).put("end", h.end).put("color", h.color)
                                .put("text", h.text).put("note", h.note).put("created", h.created))
                        }
                    })
                })
            }
        })
    }.toString(2)

    fun fromJson(json: String): List<BookData> {
        val o = JSONObject(json)
        require(o.optString("format") == "lecture-backup") { "Ce fichier n'est pas une sauvegarde de Lecture." }
        val arr = o.optJSONArray("books") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val b = arr.getJSONObject(i)
            val marks = b.optJSONArray("bookmarks") ?: JSONArray()
            val notes = b.optJSONArray("highlights") ?: JSONArray()
            BookData(
                key = b.getString("key"), title = b.optString("title"), author = b.optString("author"),
                spine = b.optInt("spine"), pos = b.optInt("pos"), percent = b.optDouble("percent", 0.0),
                status = b.optInt("status"), opened = b.optLong("opened"),
                bookmarks = (0 until marks.length()).map { k ->
                    val m = marks.getJSONObject(k)
                    Mark(m.getInt("spine"), m.getInt("pos"), m.optString("snippet"), m.optLong("created"))
                },
                highlights = (0 until notes.length()).map { k ->
                    val h = notes.getJSONObject(k)
                    Note(h.getInt("spine"), h.getInt("start"), h.getInt("end"), h.optInt("color"),
                        h.optString("text"), h.optString("note"), h.optLong("created"))
                },
            )
        }
    }

    /** Livre connu sur ce téléphone, pour [match]. */
    class Local(val key: String, val title: String, val author: String)

    /** Clé locale correspondant au livre sauvegardé [b], ou null s'il n'est pas (encore) dans la bibliothèque. */
    fun match(b: BookData, local: List<Local>): String? {
        local.firstOrNull { it.key == b.key }?.let { return it.key }
        val id = identifierOf(b.key)
        if (!id.startsWith("sans-id:")) local.singleOrNull { identifierOf(it.key) == id }?.let { return it.key }
        val ta = norm(b.title) + "|" + norm(b.author)
        return local.singleOrNull { norm(it.title) + "|" + norm(it.author) == ta }?.key
    }

    private fun identifierOf(key: String) = key.substringBeforeLast('|')
    private fun norm(s: String) = Markup.collapse(Markup.fold(s))
}

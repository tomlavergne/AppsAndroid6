package fr.musique.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class Playlist(val id: Long, val name: String, val paths: List<String>, val updated: Long)

/**
 * Données propres à l'app : titres likés, playlists, historique d'écoute.
 * Les titres sont identifiés par leur chemin, stable quand on réécrit les tags.
 */
class UserData(ctx: Context) {
    private val db = Db(ctx).writableDatabase
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _liked = MutableStateFlow<List<String>>(emptyList())
    /** Du plus récent au plus ancien. */
    val liked: StateFlow<List<String>> = _liked
    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists
    private val _recent = MutableStateFlow<List<String>>(emptyList())
    /** Derniers titres écoutés, sans doublon, du plus récent au plus ancien. */
    val recent: StateFlow<List<String>> = _recent

    init {
        scope.launch { loadLiked(); loadPlaylists(); loadRecent() }
    }

    fun isLiked(path: String) = path in _liked.value

    fun toggleLike(path: String) = io {
        if (db.delete("liked", "path=?", arrayOf(path)) == 0) {
            db.insert("liked", null, ContentValues().apply { put("path", path); put("added", now()) })
        }
        loadLiked()
    }

    /** Like ou retire le like de plusieurs titres d'un coup (sélection multiple). */
    fun setLiked(paths: Collection<String>, liked: Boolean) = io {
        db.beginTransaction()
        try {
            paths.forEach { p ->
                if (liked) {
                    db.insertWithOnConflict("liked", null, ContentValues().apply { put("path", p); put("added", now()) },
                        SQLiteDatabase.CONFLICT_IGNORE)
                } else {
                    db.delete("liked", "path=?", arrayOf(p))
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        loadLiked()
    }

    /**
     * Fusionne une sauvegarde : les likés s'ajoutent aux existants ; une playlist de même nom est
     * remplacée, les autres sont créées. Appelle [done] (fil principal) une fois terminé.
     */
    fun importBackup(liked: List<String>, playlists: List<Pair<String, List<String>>>, done: () -> Unit) = io {
        db.beginTransaction()
        try {
            liked.forEach { p ->
                db.insertWithOnConflict("liked", null, ContentValues().apply { put("path", p); put("added", now()) },
                    SQLiteDatabase.CONFLICT_IGNORE)
            }
            playlists.forEach { (name, paths) ->
                val existing = db.rawQuery("SELECT id FROM playlist WHERE name=? LIMIT 1", arrayOf(name))
                    .use { if (it.moveToFirst()) it.getLong(0) else null }
                val id = existing ?: db.insert("playlist", null, ContentValues().apply {
                    put("name", name); put("created", now()); put("updated", now())
                })
                db.delete("playlist_track", "playlist_id=?", arrayOf("$id"))
                insertTracks(id, 0, paths)
                touch(id)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        loadLiked()
        loadPlaylists()
        kotlinx.coroutines.withContext(Dispatchers.Main) { done() }
    }

    fun recordPlay(path: String) = io {
        db.insert("play_event", null, ContentValues().apply { put("path", path); put("at", now()) })
        db.execSQL("DELETE FROM play_event WHERE rowid NOT IN (SELECT rowid FROM play_event ORDER BY at DESC LIMIT 1000)")
        loadRecent()
    }

    fun clearHistory() = io { db.delete("play_event", null, null); loadRecent() }

    fun createPlaylist(name: String, paths: List<String> = emptyList(), done: ((Long) -> Unit)? = null) = io {
        val id = db.insert("playlist", null, ContentValues().apply {
            put("name", name); put("created", now()); put("updated", now())
        })
        insertTracks(id, 0, paths)
        loadPlaylists()
        done?.let { cb -> kotlinx.coroutines.withContext(Dispatchers.Main) { cb(id) } }
    }

    fun renamePlaylist(id: Long, name: String) = io {
        db.update("playlist", ContentValues().apply { put("name", name); put("updated", now()) }, "id=?", arrayOf("$id"))
        loadPlaylists()
    }

    fun deletePlaylist(id: Long) = io {
        db.delete("playlist_track", "playlist_id=?", arrayOf("$id"))
        db.delete("playlist", "id=?", arrayOf("$id"))
        loadPlaylists()
    }

    fun addToPlaylist(id: Long, paths: List<String>) = io {
        val count = db.rawQuery("SELECT COUNT(*) FROM playlist_track WHERE playlist_id=?", arrayOf("$id"))
            .use { it.moveToFirst(); it.getInt(0) }
        insertTracks(id, count, paths)
        touch(id)
        loadPlaylists()
    }

    /** Remplace le contenu (après réordonnancement ou suppression d'un titre). */
    fun setPlaylistTracks(id: Long, paths: List<String>) = io {
        db.beginTransaction()
        try {
            db.delete("playlist_track", "playlist_id=?", arrayOf("$id"))
            insertTracks(id, 0, paths)
            touch(id)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        loadPlaylists()
    }

    private fun insertTracks(id: Long, from: Int, paths: List<String>) {
        paths.forEachIndexed { i, p ->
            db.insert("playlist_track", null, ContentValues().apply {
                put("playlist_id", id); put("pos", from + i); put("path", p)
            })
        }
    }

    private fun touch(id: Long) =
        db.update("playlist", ContentValues().apply { put("updated", now()) }, "id=?", arrayOf("$id"))

    private fun loadLiked() {
        _liked.value = db.rawQuery("SELECT path FROM liked ORDER BY added DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
    }

    private fun loadRecent() {
        _recent.value = db.rawQuery(
            "SELECT path, MAX(at) AS last FROM play_event GROUP BY path ORDER BY last DESC LIMIT 100", null
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    }

    private fun loadPlaylists() {
        val tracks = HashMap<Long, MutableList<String>>()
        db.rawQuery("SELECT playlist_id, path FROM playlist_track ORDER BY playlist_id, pos", null).use { c ->
            while (c.moveToNext()) tracks.getOrPut(c.getLong(0)) { mutableListOf() }.add(c.getString(1))
        }
        _playlists.value = db.rawQuery("SELECT id, name, updated FROM playlist ORDER BY updated DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) add(Playlist(c.getLong(0), c.getString(1), tracks[c.getLong(0)].orEmpty(), c.getLong(2)))
            }
        }
    }

    private fun io(block: suspend () -> Unit) { scope.launch { block() } }
    private fun now() = System.currentTimeMillis()

    private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "musique.db", null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE liked (path TEXT PRIMARY KEY, added INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE playlist (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, created INTEGER NOT NULL, updated INTEGER NOT NULL)")
            db.execSQL("CREATE TABLE playlist_track (playlist_id INTEGER NOT NULL, pos INTEGER NOT NULL, path TEXT NOT NULL)")
            db.execSQL("CREATE INDEX playlist_track_idx ON playlist_track(playlist_id, pos)")
            db.execSQL("CREATE TABLE play_event (path TEXT NOT NULL, at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX play_event_at ON play_event(at)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }
}

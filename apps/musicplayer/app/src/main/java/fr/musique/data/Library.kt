package fr.musique.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.Collator
import java.util.Locale

data class Track(
    val id: Long,
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val trackNo: Int,
    val year: Int,
    val duration: Long,
    val dateAdded: Long,
    val dateModified: Long,
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val folder: String get() = path.substringBeforeLast('/')
    val albumKey: String get() = Library.albumKey(album, albumArtist, folder)
    /** Clé de cache des pochettes : change quand le fichier est modifié. */
    val artKey: String get() = "$path@$dateModified"
}

class Album(val key: String, val title: String, val artist: String, val year: Int, val tracks: List<Track>) {
    val art: Track get() = tracks.first()
}

class Artist(val key: String, val name: String, val tracks: List<Track>, val albumCount: Int)

class Folder(val path: String, val tracks: List<Track>) {
    val name: String get() = path.substringAfterLast('/')
}

class Library(val tracks: List<Track>) {
    val byPath: Map<String, Track> = tracks.associateBy { it.path }

    val albums: List<Album> by lazy {
        tracks.groupBy { it.albumKey }.map { (key, ts) ->
            val sorted = ts.sortedWith(compareBy<Track> { it.trackNo }.thenBy(collator) { it.title })
            val aa = ts.firstOrNull { it.albumArtist.isNotBlank() }?.albumArtist
            val artists = ts.map { it.artist }.distinct()
            Album(
                key = key,
                title = ts.first().album,
                artist = aa ?: if (artists.size == 1) artists[0] else "Artistes divers",
                year = ts.maxOf { it.year },
                tracks = sorted,
            )
        }.sortedWith(compareBy(collator) { it.title })
    }

    val artists: List<Artist> by lazy {
        tracks.groupBy { it.artist.lowercase(Locale.ROOT) }.map { (key, ts) ->
            val sorted = ts.sortedWith(
                compareBy<Track, String>(collator) { it.album }.thenBy { it.trackNo }.thenBy(collator) { it.title }
            )
            Artist(key, ts.first().artist, sorted, ts.map { it.albumKey }.distinct().size)
        }.sortedWith(compareBy(collator) { it.name })
    }

    val folders: List<Folder> by lazy {
        tracks.groupBy { it.folder }.map { (path, ts) ->
            Folder(path, ts.sortedWith(compareBy<Track> { it.trackNo }.thenBy(collator) { it.title }))
        }.sortedWith(compareBy(collator) { it.name })
    }

    fun album(key: String) = albums.firstOrNull { it.key == key }
    fun artist(key: String) = artists.firstOrNull { it.key == key }
    fun folder(path: String) = folders.firstOrNull { it.path == path }

    fun sorted(sort: Sort): List<Track> = when (sort) {
        Sort.TITLE -> tracks.sortedWith(compareBy(collator) { it.title })
        Sort.ARTIST -> tracks.sortedWith(compareBy<Track, String>(collator) { it.artist }.thenBy(collator) { it.title })
        Sort.ALBUM -> tracks.sortedWith(compareBy<Track, String>(collator) { it.album }.thenBy { it.trackNo })
        Sort.ADDED -> tracks.sortedByDescending { it.dateAdded }
        Sort.DURATION -> tracks.sortedByDescending { it.duration }
    }

    enum class Sort(val label: String) {
        TITLE("Titre"), ARTIST("Artiste"), ALBUM("Album"), ADDED("Ajout récent"), DURATION("Durée")
    }

    companion object {
        /** Tri alphabétique français, insensible aux accents et à la casse. */
        val collator: Collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }

        fun albumKey(album: String, albumArtist: String, folder: String): String =
            album.lowercase(Locale.ROOT) + "|" + albumArtist.lowercase(Locale.ROOT).ifBlank { folder }

        /** Recherche insensible aux accents. */
        fun norm(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
    }
}

/** Bibliothèque lue depuis MediaStore (qui indexe aussi la carte SD). */
class LibraryRepository(private val ctx: Context) {
    private val _library = MutableStateFlow<Library?>(null)
    val library: StateFlow<Library?> = _library
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    fun reload() {
        scope.launch { mutex.withLock { _library.value = Library(query()) } }
    }

    /** Relance l'indexation système d'un ou plusieurs fichiers, puis recharge. */
    fun rescan(paths: List<String>, done: (() -> Unit)? = null) {
        if (paths.isEmpty()) { reload(); done?.invoke(); return }
        var left = paths.size
        android.media.MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null) { _, _ ->
            synchronized(this) {
                left--
                if (left == 0) {
                    reload()
                    done?.invoke()
                }
            }
        }
    }

    private fun query(): List<Track> {
        val base = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DATE_MODIFIED,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND (${MediaStore.Audio.Media.MIME_TYPE} = 'audio/mpeg' " +
            "OR ${MediaStore.Audio.Media.DATA} LIKE '%.mp3')"
        val resolver = ctx.contentResolver
        // « album_artist » existe dans la base depuis longtemps mais n'est public qu'à partir d'Android 11.
        val cursor = try {
            resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, base + "album_artist", selection, null, null)
        } catch (e: Exception) {
            resolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, base, selection, null, null)
        } ?: return emptyList()
        val out = ArrayList<Track>(cursor.count)
        cursor.use { c ->
            val hasAA = c.columnCount > base.size
            while (c.moveToNext()) {
                val path = c.getString(1) ?: continue
                val file = path.substringAfterLast('/')
                out += Track(
                    id = c.getLong(0),
                    path = path,
                    title = c.getString(2)?.takeIf { it.isNotBlank() } ?: file.substringBeforeLast('.'),
                    artist = clean(c.getString(3)) ?: "Artiste inconnu",
                    album = clean(c.getString(4)) ?: "Album inconnu",
                    albumArtist = if (hasAA) clean(c.getString(10)) ?: "" else "",
                    trackNo = c.getInt(5) % 1000, // ancien format : disque × 1000 + piste
                    year = c.getInt(6),
                    duration = c.getLong(7),
                    dateAdded = c.getLong(8),
                    dateModified = c.getLong(9),
                )
            }
        }
        return out
    }

    private fun clean(s: String?): String? = s?.trim()?.takeIf { it.isNotEmpty() && it != "<unknown>" }
}

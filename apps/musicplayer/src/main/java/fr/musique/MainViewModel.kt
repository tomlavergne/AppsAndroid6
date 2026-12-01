package fr.musique

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.musique.data.Library
import fr.musique.data.Playlist
import fr.musique.data.Track
import fr.musique.player.PlayerClient
import fr.musique.tags.TagEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val app = application as App
    val prefs = app.prefs
    val player = PlayerClient(application).also { it.connect() }
    val library: StateFlow<Library?> = app.library.library
    val userData = app.userData

    val likedSet: StateFlow<Set<String>> = userData.liked.map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Titres likés existants, du plus récent au plus ancien. */
    val likedTracks: StateFlow<List<Track>> = combine(library, userData.liked) { lib, paths ->
        lib ?: return@combine emptyList()
        paths.mapNotNull { lib.byPath[it] }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val recentTracks: StateFlow<List<Track>> = combine(library, userData.recent) { lib, paths ->
        lib ?: return@combine emptyList()
        paths.mapNotNull { lib.byPath[it] }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun tracksOf(p: Playlist): List<Track> {
        val lib = library.value ?: return emptyList()
        return p.paths.mapNotNull { lib.byPath[it] }
    }

    fun track(path: String?): Track? = path?.let { library.value?.byPath?.get(it) }

    override fun onCleared() {
        player.release()
    }

    /**
     * Écrit les tags puis met à jour la file et la bibliothèque. Fonction suspendue : s'exécute
     * hors du fil principal pour l'écriture. Lève NeedsAccessException si un dossier doit être autorisé.
     */
    suspend fun writeTags(paths: List<String>, editFor: (String) -> TagEdit, progress: (Int, Int) -> Unit) {
        val resume = player.beforeEdit(paths)
        try {
            withContext(Dispatchers.IO) { app.tagEditor.write(paths, editFor, progress) }
        } catch (e: Exception) {
            player.afterEdit(emptyMap(), resume)
            app.library.rescan(paths)
            throw e
        }
        val lib = library.value
        val updated = paths.mapNotNull { p -> lib?.byPath?.get(p)?.let { p to it.edited(editFor(p)) } }.toMap()
        player.afterEdit(updated, resume)
        app.art.forgetMissing()
        app.library.rescan(paths)
    }

    private fun Track.edited(e: TagEdit) = copy(
        title = e.title?.ifBlank { null } ?: title,
        artist = e.artist?.ifBlank { null } ?: artist,
        album = e.album?.ifBlank { null } ?: album,
        albumArtist = e.albumArtist ?: albumArtist,
        dateModified = System.currentTimeMillis() / 1000,
    )
}

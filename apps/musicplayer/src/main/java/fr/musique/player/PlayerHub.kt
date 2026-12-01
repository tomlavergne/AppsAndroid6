package fr.musique.player

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import fr.musique.data.Track
import kotlinx.coroutines.flow.MutableStateFlow

/** Minuteur de sommeil. */
sealed class Sleep {
    data object Off : Sleep()
    /** Arrêt à [endElapsed] (horloge SystemClock.elapsedRealtime). */
    data class At(val endElapsed: Long) : Sleep()
    data object EndOfTrack : Sleep()
}

/** Pont entre l'interface et le service (même processus) pour ce qui sort des commandes Media3. */
object PlayerHub {
    val sleep = MutableStateFlow<Sleep>(Sleep.Off)
    @Volatile var service: PlaybackService? = null
    val fx: AudioFx? get() = service?.fx
}

object Items {
    fun of(t: Track): MediaItem = build(t.path, t.uri, t.title, t.artist, t.album, t.albumArtist, t.duration)

    fun build(path: String, uri: Uri, title: String, artist: String, album: String, albumArtist: String, duration: Long): MediaItem =
        MediaItem.Builder()
            .setMediaId(path)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setAlbumArtist(albumArtist.ifBlank { null })
                    .setDurationMs(duration.takeIf { it > 0 })
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .build()
            )
            .build()
}

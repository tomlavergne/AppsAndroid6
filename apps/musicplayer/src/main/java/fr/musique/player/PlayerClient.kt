package fr.musique.player

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import fr.musique.data.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class NowState(
    val path: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isPlaying: Boolean = false,
    val duration: Long = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val index: Int = -1,
    val count: Int = 0,
)

/** Élément de la file : [index] dans la liste du lecteur (≠ ordre de lecture en aléatoire). */
class QueueEntry(val index: Int, val item: MediaItem)

/** Côté interface : pilote le service via un MediaController et expose son état. */
class PlayerClient(private val ctx: Context) {
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()

    private val _state = MutableStateFlow(NowState())
    val state: StateFlow<NowState> = _state
    private val _queue = MutableStateFlow<List<QueueEntry>>(emptyList())
    /** Titre en cours puis titres à venir, dans l'ordre de lecture. */
    val queue: StateFlow<List<QueueEntry>> = _queue

    val position: Long get() = controller?.currentPosition ?: 0
    val bufferedOrDuration: Long get() = controller?.duration?.takeIf { it != C.TIME_UNSET } ?: _state.value.duration

    fun connect() {
        if (future != null) return
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val f = MediaController.Builder(ctx, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            publish()
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun release() {
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }

    private fun run(block: (MediaController) -> Unit) {
        controller?.let(block) ?: run { pending += block; connect() }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish()
    }

    private fun publish() {
        val c = controller ?: return
        val item = c.currentMediaItem
        val m = c.mediaMetadata
        _state.value = NowState(
            path = item?.mediaId,
            title = (m.title ?: item?.mediaMetadata?.title)?.toString().orEmpty(),
            artist = (m.artist ?: item?.mediaMetadata?.artist)?.toString().orEmpty(),
            album = (m.albumTitle ?: item?.mediaMetadata?.albumTitle)?.toString().orEmpty(),
            isPlaying = c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING),
            duration = c.duration.takeIf { it != C.TIME_UNSET } ?: item?.mediaMetadata?.durationMs ?: 0,
            shuffle = c.shuffleModeEnabled,
            repeat = c.repeatMode,
            index = c.currentMediaItemIndex,
            count = c.mediaItemCount,
        )
        _queue.value = buildQueue(c)
    }

    private fun buildQueue(c: Player): List<QueueEntry> {
        val tl = c.currentTimeline
        if (tl.isEmpty) return emptyList()
        val out = ArrayList<QueueEntry>()
        var i = c.currentMediaItemIndex
        val seen = HashSet<Int>()
        while (i != C.INDEX_UNSET && seen.add(i) && out.size < 500) {
            out += QueueEntry(i, c.getMediaItemAt(i))
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        return out
    }

    // ---------------------------------------------------------------- commandes

    /**
     * Lit [tracks] à partir de [start]. [shuffle] : true = lecture aléatoire (départ au hasard si start = 0),
     * false = dans l'ordre, null = garde le mode actuel (comme Spotify quand on touche un titre).
     */
    fun play(tracks: List<Track>, start: Int = 0, shuffle: Boolean? = null) {
        if (tracks.isEmpty()) return
        run { c ->
            val sh = shuffle ?: c.shuffleModeEnabled
            val first = if (shuffle == true && start == 0) tracks.indices.random() else start
            c.shuffleModeEnabled = false
            c.setMediaItems(tracks.map(Items::of), first, 0)
            c.shuffleModeEnabled = sh // le service remet alors le titre de départ en tête du mélange
            c.prepare()
            c.play()
        }
    }

    fun togglePlay() = run { c ->
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            c.play()
        }
    }

    fun next() = run { it.seekToNext() }
    fun previous() = run { it.seekToPrevious() }
    /** Titre précédent, même au milieu du titre en cours (glissement du mini-lecteur). */
    fun previousTrack() = run { if (it.hasPreviousMediaItem()) it.seekToPreviousMediaItem() else it.seekTo(0) }
    fun seekTo(ms: Long) = run { it.seekTo(ms) }

    /** Saute à un élément de la file. */
    fun playIndex(index: Int) = run { c ->
        c.seekTo(index, 0)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun toggleShuffle() = run { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    fun cycleRepeat() = run {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    /** « Lire ensuite » : juste après le titre en cours, aussi en aléatoire (voir QueueShuffleOrder). */
    fun playNext(tracks: List<Track>) = run { c ->
        if (c.mediaItemCount == 0) play(tracks) else c.addMediaItems(c.currentMediaItemIndex + 1, tracks.map(Items::of))
    }

    fun addToQueue(tracks: List<Track>) = run { c ->
        if (c.mediaItemCount == 0) play(tracks) else c.addMediaItems(tracks.map(Items::of))
    }

    fun removeAt(index: Int) = run { it.removeMediaItem(index) }
    fun move(from: Int, to: Int) = run { it.moveMediaItem(from, to) }

    /** Vide la file après le titre en cours. */
    fun clearUpcoming() = run { c ->
        val keep = c.currentMediaItemIndex
        if (keep < 0) return@run
        if (keep + 1 < c.mediaItemCount) c.removeMediaItems(keep + 1, c.mediaItemCount)
        if (keep > 0) c.removeMediaItems(0, keep)
    }

    /**
     * Avant de réécrire des fichiers : met en pause si le titre en cours est concerné.
     * Retourne de quoi reprendre avec [afterEdit].
     */
    fun beforeEdit(paths: Collection<String>): Resume? {
        val c = controller ?: return null
        val cur = c.currentMediaItem?.mediaId ?: return null
        if (cur !in paths) return null
        val r = Resume(c.currentMediaItemIndex, c.currentPosition, c.isPlaying)
        c.pause()
        return r
    }

    class Resume(val index: Int, val position: Long, val wasPlaying: Boolean)

    /** Met à jour la file avec les titres modifiés ; recharge le titre en cours (son en-tête a pu bouger). */
    fun afterEdit(updated: Map<String, Track>, resume: Resume?) = run { c ->
        for (i in 0 until c.mediaItemCount) {
            val t = updated[c.getMediaItemAt(i).mediaId] ?: continue
            if (resume != null && i == resume.index) continue
            c.replaceMediaItem(i, Items.of(t))
        }
        if (resume != null && resume.index < c.mediaItemCount) {
            val t = updated[c.getMediaItemAt(resume.index).mediaId]
            if (t != null) {
                c.removeMediaItem(resume.index)
                c.addMediaItem(resume.index, Items.of(t))
            }
            c.seekTo(resume.index, resume.position)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (resume.wasPlaying) c.play()
        }
    }

    val timeline: Timeline? get() = controller?.currentTimeline
}

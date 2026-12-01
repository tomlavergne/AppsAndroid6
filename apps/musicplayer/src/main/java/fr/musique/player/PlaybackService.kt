package fr.musique.player

import android.app.PendingIntent
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import fr.musique.App
import fr.musique.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.pow

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    lateinit var fx: AudioFx
        private set
    private lateinit var crossfader: Crossfader
    private lateinit var store: QueueStore
    private val app get() = application as App
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Facteurs de volume : normalisation × fondu enchaîné × minuteur. */
    private var gainFactor = 1f
    private var sleepFactor = 1f
    private var lastRecorded: String? = null
    private var lastPositionSave = 0L
    private var consecutiveErrors = 0
    private var restoring = false

    private val attrs = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    override fun onCreate() {
        super.onCreate()
        store = QueueStore(this)
        val sessionId = (getSystemService(AUDIO_SERVICE) as AudioManager).generateAudioSessionId()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(attrs, true)
            .setHandleAudioBecomingNoisy(true) // pause quand le casque est débranché
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.audioSessionId = sessionId
        player.setShuffleOrder(QueueShuffleOrder(0))
        fx = AudioFx(app.prefs, sessionId)
        crossfader = Crossfader(this, player, attrs, sessionId) { applyVolume() }
        player.addListener(listener)

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            .setCallback(callback)
            .build()
        PlayerHub.service = this
        restore()
        scope.launch { PlayerHub.sleep.collect { onSleepChanged(it) } }
        handler.post(tick)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        saveAll()
        crossfader.finish()
        fx.release()
        session?.release()
        session = null
        player.release()
        PlayerHub.service = null
        PlayerHub.sleep.value = Sleep.Off
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- session

    private val callback = object : MediaSession.Callback {
        /** Les éléments reçus d'un contrôleur perdent leur URI : on la reconstruit. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { resolve(it) }.toMutableList())
    }

    private fun resolve(item: MediaItem): MediaItem {
        if (item.localConfiguration != null) return item
        val uri = item.requestMetadata.mediaUri
            ?: app.library.library.value?.byPath?.get(item.mediaId)?.uri
            ?: Uri.fromFile(File(item.mediaId))
        return item.buildUpon().setUri(uri).build()
    }

    private fun restore() {
        restoring = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) { store.load() }
            if (saved != null && player.mediaItemCount == 0) {
                player.setMediaItems(saved.items, saved.index, saved.position)
                player.shuffleModeEnabled = saved.shuffle
                player.repeatMode = saved.repeat
            }
            restoring = false
        }
    }

    private fun saveAll() {
        store.savePosition(player)
        val json = store.snapshot(player)
        runCatching { store.writeItems(json) }
    }

    private val saveItems = Runnable {
        val json = store.snapshot(player)
        scope.launch(Dispatchers.IO) { runCatching { store.writeItems(json) } }
    }

    // ---------------------------------------------------------------- événements

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            crossfader.onTransition()
            consecutiveErrors = 0
            loadGain(mediaItem)
            if (player.isPlaying) record()
            store.savePosition(player)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                if (!fx.available) fx.ensure()
                record()
            } else {
                crossfader.onPaused()
                store.savePosition(player)
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM &&
                PlayerHub.sleep.value == Sleep.EndOfTrack
            ) PlayerHub.sleep.value = Sleep.Off
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED && PlayerHub.sleep.value == Sleep.EndOfTrack) PlayerHub.sleep.value = Sleep.Off
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED && !restoring) {
                handler.removeCallbacks(saveItems)
                handler.postDelayed(saveItems, 2_000)
            }
        }

        /** Aléatoire activé : le titre en cours passe en tête, le reste est mélangé après lui. */
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (shuffleModeEnabled && player.mediaItemCount > 0) {
                player.setShuffleOrder(QueueShuffleOrder.startingWith(player.currentMediaItemIndex, player.mediaItemCount))
            }
            store.savePosition(player)
        }
        override fun onRepeatModeChanged(repeatMode: Int) = store.savePosition(player)

        /** Fichier illisible ou supprimé : on passe au suivant (cinq fois de suite au plus). */
        override fun onPlayerError(error: PlaybackException) {
            if (++consecutiveErrors <= 5 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    private fun record() {
        val path = player.currentMediaItem?.mediaId ?: return
        if (path == lastRecorded) return
        lastRecorded = path
        app.userData.recordPlay(path)
    }

    // ---------------------------------------------------------------- volume

    private fun loadGain(item: MediaItem?) {
        if (!app.prefs.normalize || item == null) {
            gainFactor = 1f
            applyVolume()
            return
        }
        val path = item.mediaId
        scope.launch {
            val info = withContext(Dispatchers.IO) { app.tagEditor.readInfo(path) }
            if (player.currentMediaItem?.mediaId != path) return@launch
            val db = info.trackGainDb ?: info.albumGainDb
            // Le volume ne peut que baisser : un gain positif est plafonné à 1.
            gainFactor = db?.let { 10f.pow(it / 20f).coerceIn(0.05f, 1f) } ?: 1f
            applyVolume()
        }
    }

    fun refreshNormalization() = loadGain(player.currentMediaItem)

    private fun applyVolume() {
        player.volume = gainFactor * crossfader.mainFade * sleepFactor
    }

    // ---------------------------------------------------------------- minuteur

    private fun onSleepChanged(s: Sleep) {
        player.pauseAtEndOfMediaItems = s == Sleep.EndOfTrack
        sleepFactor = 1f
        applyVolume()
    }

    private fun sleepTick() {
        val s = PlayerHub.sleep.value as? Sleep.At ?: return
        val left = s.endElapsed - SystemClock.elapsedRealtime()
        when {
            left <= 0 -> {
                player.pause()
                PlayerHub.sleep.value = Sleep.Off
                sleepFactor = 1f
                applyVolume()
            }
            left < FADE_OUT_MS && player.isPlaying -> {
                sleepFactor = left.toFloat() / FADE_OUT_MS
                applyVolume()
            }
        }
    }

    // ---------------------------------------------------------------- horloge

    private val tick = object : Runnable {
        override fun run() {
            crossfader.tick(app.prefs.crossfadeSec * 1000L)
            sleepTick()
            val now = SystemClock.elapsedRealtime()
            if (player.isPlaying && now - lastPositionSave > 10_000) {
                lastPositionSave = now
                store.savePosition(player)
            }
            handler.postDelayed(this, if (crossfader.active) 50 else if (player.isPlaying) 250 else 1_000)
        }
    }

    companion object {
        private const val FADE_OUT_MS = 15_000L
    }
}

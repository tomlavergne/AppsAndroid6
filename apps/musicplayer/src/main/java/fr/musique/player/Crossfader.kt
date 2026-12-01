package fr.musique.player

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

/**
 * Fondu enchaîné : peu avant la fin, un second lecteur « traîne » reprend le morceau en cours à la même
 * position, puis le lecteur principal (celui de la session) passe au suivant volume à zéro et remonte
 * pendant que la traîne s'éteint. La session, la notification et la file ne voient qu'un seul lecteur.
 */
@OptIn(UnstableApi::class)
class Crossfader(
    private val ctx: Context,
    private val main: ExoPlayer,
    private val attrs: AudioAttributes,
    private val sessionId: Int,
    private val onVolume: () -> Unit,
) {
    /** Facteur de volume du lecteur principal (0 → 1 pendant la montée). */
    var mainFade = 1f
        private set
    private var tail: ExoPlayer? = null
    private var tailBase = 1f
    private var handedOver = false
    private var fadeStart = 0L
    private var fadeLen = 0L
    private var internalSkip = false

    val active get() = tail != null

    fun tick(durationMs: Long) {
        if (tail == null) maybeStart(durationMs) else step()
    }

    private fun maybeStart(ms: Long) {
        if (ms <= 0 || !main.isPlaying || main.repeatMode == Player.REPEAT_MODE_ONE) return
        if (!main.hasNextMediaItem() || main.pauseAtEndOfMediaItems) return
        val dur = main.duration
        if (dur == C.TIME_UNSET || dur < ms * 2 + 10_000) return
        val remaining = dur - main.currentPosition
        if (remaining > ms || remaining < 1_000) return
        val item = main.currentMediaItem ?: return
        fadeLen = remaining
        tailBase = main.volume
        handedOver = false
        tail = ExoPlayer.Builder(ctx).setAudioAttributes(attrs, false).build().also { t ->
            t.audioSessionId = sessionId // l'égaliseur s'applique aussi à la traîne
            t.volume = tailBase
            t.setMediaItem(item, main.currentPosition + 200)
            t.addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying && !handedOver) handover()
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) finish()
                }

                override fun onPlayerError(error: PlaybackException) = finish()
            })
            t.prepare()
            t.play()
        }
    }

    private fun handover() {
        handedOver = true
        mainFade = 0f
        onVolume()
        internalSkip = true
        main.seekToNextMediaItem()
        internalSkip = false
        fadeStart = SystemClock.elapsedRealtime()
    }

    private fun step() {
        val t = tail ?: return
        if (!handedOver) return
        val p = ((SystemClock.elapsedRealtime() - fadeStart).toFloat() / fadeLen).coerceIn(0f, 1f)
        mainFade = p
        t.volume = tailBase * (1f - p)
        onVolume()
        if (p >= 1f) finish()
    }

    /** Le morceau a changé : si ce n'est pas nous (saut manuel, fin naturelle avant la traîne), on arrête. */
    fun onTransition() {
        if (!internalSkip && tail != null) finish()
    }

    fun onPaused() {
        if (tail != null) finish()
    }

    fun finish() {
        tail?.let { runCatching { it.release() } }
        tail = null
        handedOver = false
        mainFade = 1f
        onVolume()
    }
}

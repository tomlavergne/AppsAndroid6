package fr.horloge.alarm

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import fr.horloge.App
import fr.horloge.R

/** Ce qui sonne : des réveils ([ids]) ou le minuteur. */
data class Ring(
    val ids: List<Int>,
    val timer: Boolean,
    val title: String,
    val text: String,
    val snooze: Int,
    val ringtone: String?,
    val vibrate: Boolean,
    val progressive: Boolean,
)

/**
 * Sonnerie au premier plan : joue le son sur le canal « réveil », fait vibrer, affiche l'écran de sonnerie
 * (même verrouillé) et s'arrête d'elle-même au bout de 10 minutes.
 */
class RingService : Service() {
    private val app get() = App.instance
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wake: PowerManager.WakeLock? = null
    private var volume = 1f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_ALARMS -> start(alarmRing(intent.getIntArrayExtra(EXTRA_IDS)?.toList().orEmpty()) ?: return stop())
            ACTION_TIMER -> start(timerRing())
            ACTION_SNOOZE -> snooze()
            ACTION_ADD_MINUTE -> addMinute()
            else -> return stop()
        }
        return START_NOT_STICKY
    }

    private fun stop(): Int {
        dismiss()
        return START_NOT_STICKY
    }

    private fun alarmRing(ids: List<Int>): Ring? {
        val alarms = app.store.alarms.filter { it.id in ids }
        val a = alarms.firstOrNull() ?: return null
        val labels = alarms.map { it.label }.filter { it.isNotBlank() }
        return Ring(
            ids = alarms.map { it.id }, timer = false,
            title = labels.joinToString(" · ").ifEmpty { "Réveil" }, text = "",
            snooze = a.snooze, ringtone = a.ringtone, vibrate = alarms.any { it.vibrate }, progressive = a.progressive,
        )
    }

    private fun timerRing() = Ring(emptyList(), true, "Minuteur", "Le temps est écoulé", 1, null, true, false)

    // --- Sonnerie ---

    private fun start(r: Ring) {
        silence()
        app.ringing.value = r
        val n = notification(r)
        ServiceCompat.startForeground(
            this, Notifs.ID_RING, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
        wake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "horloge:ring").apply { acquire(TIMEOUT + 60_000) }
        play(r)
        if (r.vibrate) vibrate()
        // L'écran de sonnerie s'ouvre directement quand c'est permis (avant Android 10) ; sinon par la notification plein écran.
        if (Build.VERSION.SDK_INT < 29) runCatching { startActivity(RingActivity.intent(this)) }
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, TIMEOUT)
    }

    private fun notification(r: Ring) = NotificationCompat.Builder(this, Notifs.CH_RING)
        .setSmallIcon(if (r.timer) R.drawable.ic_timer else R.drawable.ic_alarm)
        .setContentTitle(r.title)
        .setContentText(r.text)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .setPriority(NotificationCompat.PRIORITY_MAX)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setOngoing(true)
        .setFullScreenIntent(activity(), true)
        .setContentIntent(activity())
        .addAction(0, if (r.timer) "+1 min" else "Rappel (${r.snooze} min)", service(if (r.timer) ACTION_ADD_MINUTE else ACTION_SNOOZE, 11))
        .addAction(0, "Arrêter", service(ACTION_STOP, 12))
        .build()

    private fun activity(): PendingIntent = PendingIntent.getActivity(
        this, 10, RingActivity.intent(this), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun service(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code, Intent(this, RingService::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Sonnerie choisie, sinon celle de réveil du téléphone, sinon n'importe quelle sonnerie disponible. */
    private fun play(r: Ring) {
        val candidates = listOfNotNull(
            r.ringtone?.let { runCatching { Uri.parse(it) }.getOrNull() },
            RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
        )
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        volume = if (r.progressive) 0.1f else 1f
        for (uri in candidates) {
            val mp = MediaPlayer()
            val ok = runCatching {
                mp.setAudioAttributes(attrs)
                mp.setDataSource(this, uri)
                mp.isLooping = true
                mp.prepare()
                mp.setVolume(volume, volume)
                mp.start()
            }.isSuccess
            if (ok) { player = mp; break } else mp.release()
        }
        if (r.progressive) handler.postDelayed(louder, 1000)
    }

    /** Volume progressif : de 10 % à 100 % en 30 secondes. */
    private val louder = object : Runnable {
        override fun run() {
            val p = player ?: return
            volume = (volume + 0.03f).coerceAtMost(1f)
            runCatching { p.setVolume(volume, volume) }
            if (volume < 1f) handler.postDelayed(this, 1000)
        }
    }

    @Suppress("DEPRECATION") // vibrate(long[], int, AudioAttributes) : seule forme avant Android 8
    private fun vibrate() {
        val v = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(android.os.VibratorManager::class.java).defaultVibrator
        } else {
            getSystemService(Vibrator::class.java)
        } ?: return
        vibrator = v
        val pattern = longArrayOf(0, 700, 700)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, 0), attrs) else v.vibrate(pattern, 0, attrs)
        }
    }

    private fun silence() {
        handler.removeCallbacks(louder)
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        vibrator?.cancel()
        vibrator = null
        wake?.let { if (it.isHeld) it.release() }
        wake = null
    }

    /** Arrêt : plus de son, plus de notification, l'écran de sonnerie se ferme. */
    private fun dismiss() {
        handler.removeCallbacks(timeout)
        silence()
        app.ringing.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun snooze() {
        val r = app.ringing.value
        if (r != null && !r.timer) {
            val at = System.currentTimeMillis() + r.snooze * 60_000L
            val store = app.store
            r.ids.forEach { id -> store.alarm(id)?.let { a -> store.save(a.copy(snoozedUntil = at)); Notifs.snoozed(this, a, at) } }
            Scheduler.reschedule(this)
        }
        dismiss()
    }

    private fun addMinute() {
        Timer.start(this, 60_000L)
        dismiss()
    }

    /** Personne n'a arrêté la sonnerie : réveil manqué (les rappels restent possibles depuis l'app). */
    private val timeout = Runnable {
        val r = app.ringing.value
        if (r != null && !r.timer) Notifs.missed(this, app.store.alarms.filter { it.id in r.ids })
        dismiss()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        silence()
        if (app.ringing.value != null) app.ringing.value = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_ALARMS = "fr.horloge.ring.ALARMS"
        const val ACTION_TIMER = "fr.horloge.ring.TIMER"
        const val ACTION_SNOOZE = "fr.horloge.ring.SNOOZE"
        const val ACTION_ADD_MINUTE = "fr.horloge.ring.ADD_MINUTE"
        const val ACTION_STOP = "fr.horloge.ring.STOP"
        private const val EXTRA_IDS = "ids"
        private const val TIMEOUT = 10 * 60_000L

        private fun send(ctx: Context, i: Intent) = ContextCompat.startForegroundService(ctx, i)

        fun ringAlarms(ctx: Context, ids: List<Int>) =
            send(ctx, Intent(ctx, RingService::class.java).setAction(ACTION_ALARMS).putExtra(EXTRA_IDS, ids.toIntArray()))

        fun ringTimer(ctx: Context) = send(ctx, Intent(ctx, RingService::class.java).setAction(ACTION_TIMER))

        /** Depuis l'écran de sonnerie (l'app est au premier plan : un simple startService suffit). */
        fun command(ctx: Context, action: String) = ctx.startService(Intent(ctx, RingService::class.java).setAction(action))
    }
}

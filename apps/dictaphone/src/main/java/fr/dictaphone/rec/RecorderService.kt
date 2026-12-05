package fr.dictaphone.rec

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import fr.dictaphone.R
import fr.dictaphone.data.Files
import fr.dictaphone.data.Fmt
import fr.dictaphone.data.Rec
import fr.dictaphone.ui.MainActivity
import kotlin.concurrent.thread

/** Enregistrement en cours, partagé avec l'écran (même processus). Écouteurs appelés sur le fil principal. */
object Recorder {
    enum class State { IDLE, RECORDING, PAUSED, SAVING }

    var state = State.IDLE
        internal set
    /** Clé (date de début en ms) de l'enregistrement en cours. */
    var key: String? = null
        internal set
    /** Mis en pause par un appel. */
    var byCall = false
        internal set
    internal var encoder: Encoder? = null
    val elapsedMs get() = encoder?.elapsedMs ?: 0L

    /** Forme d'onde en direct. */
    var levels = ByteArray(4096)
        private set
    var levelCount = 0
        private set

    /** Dernier enregistrement rangé, et dernier message à montrer (erreur, stockage plein…). */
    var saved: Rec? = null
    var message: String? = null

    val active get() = state != State.IDLE

    internal fun clearLevels() { levelCount = 0 }
    internal fun addLevel(l: Int) {
        if (levelCount == levels.size) levels = levels.copyOf(levels.size * 2)
        levels[levelCount++] = l.toByte()
    }

    private val listeners = LinkedHashSet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    internal fun changed() = listeners.toList().forEach { it() }
}

/**
 * Enregistre le micro, écran éteint ou dans une autre app : service au premier plan, notification
 * avec Pause/Reprendre et Arrêter. Un appel met l'enregistrement en pause (l'appel n'est jamais enregistré).
 */
class RecorderService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var phoneListener: Any? = null
    private val tick = object : Runnable {
        override fun run() {
            if (Recorder.state == Recorder.State.RECORDING && Files.free(this@RecorderService) < Files.LOW_SPACE) {
                Recorder.message = "Stockage presque plein : enregistrement arrêté"
                finish()
                return
            }
            if (Recorder.active) main.postDelayed(this, 2000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> setPaused(true, byCall = false)
            ACTION_RESUME -> setPaused(false, byCall = false)
            ACTION_STOP -> finish()
            ACTION_START -> if (!begin()) return START_NOT_STICKY
            else -> if (!Recorder.active) stopSelf()
        }
        // Relancé par Android après un arrêt brutal : rien à reprendre, le .aac sera récupéré par l'écran.
        return START_NOT_STICKY
    }

    private fun begin(): Boolean {
        if (Recorder.active) return true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf(); return false
        }
        // Au premier plan tout de suite (demandé par startForegroundService), même si on renonce ensuite.
        if (runCatching { startForegroundCompat() }.isFailure) { stopSelf(); return false }
        if (inCall()) return fail("Impossible d'enregistrer pendant un appel")
        if (Files.free(this) < Files.LOW_SPACE) return fail("Stockage plein : libère de la place pour enregistrer")
        val key = System.currentTimeMillis().toString()
        val enc = Encoder(
            Files.part(this, key), Files.wave(this, key),
            onLevel = { l -> main.post { if (Recorder.encoder === encoderRef) { Recorder.addLevel(l); Recorder.changed() } } },
            onError = { e -> main.post { Recorder.message = e.message ?: "Erreur d'enregistrement"; finish() } },
        )
        encoderRef = enc
        Recorder.key = key
        Recorder.state = Recorder.State.RECORDING
        Recorder.byCall = false
        Recorder.saved = null
        Recorder.clearLevels()
        notifyState()
        try {
            enc.start()
        } catch (e: Exception) {
            Files.part(this, key).delete(); Files.wave(this, key).delete()
            Recorder.state = Recorder.State.IDLE
            Recorder.key = null
            encoderRef = null
            return fail(e.message ?: "Micro indisponible")
        }
        Recorder.encoder = enc
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dictaphone:rec").apply {
            setReferenceCounted(false); acquire(12 * 3600 * 1000L)
        }
        watchCalls()
        main.postDelayed(tick, 2000)
        Recorder.changed()
        return true
    }

    private var encoderRef: Encoder? = null

    private fun fail(msg: String): Boolean {
        Recorder.message = msg
        Recorder.changed()
        stopForegroundCompat()
        stopSelf()
        return false
    }

    private fun setPaused(p: Boolean, byCall: Boolean) {
        val enc = Recorder.encoder ?: return
        if (Recorder.state == Recorder.State.SAVING) return
        if (!p && inCall()) { Recorder.message = "Reprise impossible pendant un appel"; Recorder.changed(); return }
        enc.paused = p
        Recorder.state = if (p) Recorder.State.PAUSED else Recorder.State.RECORDING
        Recorder.byCall = p && byCall
        notifyState()
        Recorder.changed()
    }

    /** Arrête et range l'enregistrement (en arrière-plan : la mise en boîte prend un instant). */
    private fun finish() {
        val enc = Recorder.encoder
        val key = Recorder.key
        if (enc == null || key == null || Recorder.state == Recorder.State.SAVING) {
            if (!Recorder.active) { stopForegroundCompat(); stopSelf() }
            return
        }
        Recorder.state = Recorder.State.SAVING
        Recorder.changed()
        unwatchCalls()
        main.removeCallbacks(tick)
        val ctx = applicationContext
        thread(name = "Save") {
            runCatching { enc.stop() }
            val r = runCatching { Media.finish(ctx, key, recovered = false) }.getOrNull()
            main.post {
                if (r == null && Recorder.message == null) Recorder.message = "Enregistrement trop court : rien n'a été gardé"
                Recorder.saved = r
                Recorder.encoder = null
                encoderRef = null
                Recorder.key = null
                Recorder.byCall = false
                Recorder.state = Recorder.State.IDLE
                runCatching { wake?.release() }
                wake = null
                Recorder.changed()
                stopForegroundCompat()
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        // Arrêté par Android en plein enregistrement : on range ce qui est déjà écrit.
        if (Recorder.encoder != null && Recorder.state != Recorder.State.SAVING) {
            val enc = Recorder.encoder!!
            val key = Recorder.key
            Recorder.state = Recorder.State.SAVING
            thread {
                runCatching { enc.stop() }
                if (key != null) runCatching { Media.finish(applicationContext, key, recovered = false) }
                main.post { Recorder.encoder = null; Recorder.key = null; Recorder.state = Recorder.State.IDLE; Recorder.changed() }
            }
        }
        unwatchCalls()
        main.removeCallbacks(tick)
        runCatching { wake?.release() }
        super.onDestroy()
    }

    // ------------------------------------------------------------------ appels

    private fun inCall(): Boolean {
        val mode = (getSystemService(AUDIO_SERVICE) as AudioManager).mode
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }

    private fun onCall() {
        if (Recorder.state == Recorder.State.RECORDING) setPaused(true, byCall = true)
    }

    @Suppress("DEPRECATION")
    private fun watchCalls() {
        if (Build.VERSION.SDK_INT >= 31) {
            val am = getSystemService(AudioManager::class.java)
            val l = AudioManager.OnModeChangedListener { mode ->
                if (mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) main.post { onCall() }
            }
            am.addOnModeChangedListener(mainExecutor, l)
            phoneListener = l
        } else {
            // Avant Android 12, l'état d'appel (sans le numéro) se lit sans autorisation.
            val tm = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
            val l = object : PhoneStateListener() {
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    if (state != TelephonyManager.CALL_STATE_IDLE) onCall()
                }
            }
            runCatching { tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE) }
            phoneListener = l
        }
    }

    @Suppress("DEPRECATION")
    private fun unwatchCalls() {
        val l = phoneListener ?: return
        phoneListener = null
        if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(AudioManager::class.java).removeOnModeChangedListener(l as AudioManager.OnModeChangedListener)
        } else {
            runCatching { (getSystemService(TELEPHONY_SERVICE) as TelephonyManager).listen(l as PhoneStateListener, PhoneStateListener.LISTEN_NONE) }
        }
    }

    // ------------------------------------------------------------------ notification

    private fun startForegroundCompat() {
        channel(this)
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification(),
            if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0,
        )
    }

    private fun stopForegroundCompat() = ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)

    private fun notifyState() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(this).notify(NOTIF_ID, notification()) }
    }

    private fun action(action: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, RecorderService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notification(): android.app.Notification {
        val paused = Recorder.state == Recorder.State.PAUSED
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(if (paused) "Enregistrement en pause" else "Enregistrement en cours")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (paused) {
            b.setContentText(if (Recorder.byCall) "Appel en cours · ${Fmt.duration(Recorder.elapsedMs)}" else Fmt.duration(Recorder.elapsedMs))
            b.setShowWhen(false)
            b.addAction(R.drawable.ic_mic, "Reprendre", action(ACTION_RESUME, 2))
        } else {
            b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - Recorder.elapsedMs)
            b.addAction(R.drawable.ic_pause, "Pause", action(ACTION_PAUSE, 1))
        }
        b.addAction(R.drawable.ic_stop, "Arrêter", action(ACTION_STOP, 3))
        return b.build()
    }

    companion object {
        private const val ACTION_START = "start"
        private const val ACTION_PAUSE = "pause"
        private const val ACTION_RESUME = "resume"
        private const val ACTION_STOP = "stop"
        private const val CHANNEL = "recording"
        private const val NOTIF_ID = 1

        fun channel(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Enregistrement en cours", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            }
        }

        private fun send(ctx: Context, action: String) {
            val i = Intent(ctx, RecorderService::class.java).setAction(action)
            if (action == ACTION_START) ContextCompat.startForegroundService(ctx, i) else ctx.startService(i)
        }

        fun start(ctx: Context) = send(ctx, ACTION_START)
        fun pause(ctx: Context) = send(ctx, ACTION_PAUSE)
        fun resume(ctx: Context) = send(ctx, ACTION_RESUME)
        fun stop(ctx: Context) = send(ctx, ACTION_STOP)
    }
}

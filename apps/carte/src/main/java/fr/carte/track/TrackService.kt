package fr.carte.track

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import fr.carte.App
import fr.carte.R
import fr.carte.data.Fix
import fr.carte.data.Geo
import fr.carte.data.Stats
import fr.carte.ui.MainActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Trajet en cours, partagé avec l'écran de la carte (même processus). Les écouteurs sont appelés
 * sur le fil principal à chaque nouveau point, pause ou fin.
 */
object Recording {
    var trackId = 0L
        internal set
    var paused = false
        internal set
    val points = ArrayList<Fix>()
    var stats = Stats(0.0, 0, 0.0, 0.0)
        internal set
    /** Durée totale depuis le départ, pauses comprises ([Stats.movingMs] ne compte que les déplacements). */
    var started = 0L
        internal set

    val active get() = trackId != 0L

    private val listeners = LinkedHashSet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    internal fun changed() = listeners.toList().forEach { it() }
}

/**
 * Enregistre un trajet au GPS, écran éteint compris (service au premier plan, notification
 * « Trajet en cours » avec Pause et Terminer).
 */
class TrackService : Service(), LocationListener {
    private val db get() = App.instance.db
    private val prefs get() = App.instance.prefs
    private var lm: LocationManager? = null
    private var lastNotified = 0L
    private var resumeNext = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> setPaused(true)
            ACTION_RESUME -> setPaused(false)
            ACTION_STOP -> { finish(); return START_NOT_STICKY }
            else -> if (!begin()) return START_NOT_STICKY
        }
        return START_STICKY
    }

    /** Démarre un nouveau trajet, ou reprend celui en cours (service relancé par Android). */
    private fun begin(): Boolean {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            stopSelf(); return false
        }
        if (Recording.trackId == 0L) {
            val now = System.currentTimeMillis()
            var id = prefs.recording
            val existing = if (id != 0L) db.track(id) else null
            if (existing == null || existing.ended != 0L) {
                id = db.startTrack(defaultName(now), now)
                prefs.recording = id
                prefs.paused = false
                Recording.points.clear()
                Recording.started = now
            } else {
                Recording.points.clear()
                Recording.points += db.points(id)
                Recording.started = existing.started
                resumeNext = true
            }
            Recording.trackId = id
            Recording.paused = prefs.paused
            Recording.stats = Geo.stats(Recording.points)
        }
        val n = notification()
        ServiceCompat.startForeground(
            this, NOTIF_ID, n,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
        )
        listen()
        Recording.changed()
        return true
    }

    @Suppress("MissingPermission") // vérifiée dans begin()
    private fun listen() {
        if (lm != null) return
        val m = getSystemService(LocationManager::class.java) ?: return
        lm = m
        runCatching { m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2000L, 3f, this, Looper.getMainLooper()) }
    }

    private fun setPaused(p: Boolean) {
        if (!Recording.active) return
        Recording.paused = p
        prefs.paused = p
        if (!p) resumeNext = true
        update(force = true)
        Recording.changed()
    }

    private fun finish() {
        val id = Recording.trackId.takeIf { it != 0L } ?: prefs.recording
        lm?.removeUpdates(this)
        lm = null
        if (id != 0L) {
            val pts = if (Recording.trackId == id) Recording.points.toList() else db.points(id)
            if (pts.size < 2) db.deleteTrack(id)
            else db.updateStats(id, Geo.stats(pts), ended = System.currentTimeMillis())
        }
        prefs.recording = 0
        prefs.paused = false
        Recording.trackId = 0
        Recording.paused = false
        Recording.points.clear()
        Recording.changed()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onLocationChanged(loc: Location) {
        if (!Recording.active || Recording.paused) return
        if (loc.hasAccuracy() && loc.accuracy > Geo.MAX_ACCURACY) return
        val acc = if (loc.hasAccuracy()) loc.accuracy else 10f
        val f = Fix(loc.time.takeIf { it > 0 } ?: System.currentTimeMillis(), loc.latitude, loc.longitude,
            if (loc.hasAltitude()) loc.altitude else Double.NaN, if (resumeNext) -acc.coerceAtLeast(1f) else acc)
        resumeNext = false
        db.addPoint(Recording.trackId, f)
        Recording.points += f
        Recording.stats = Geo.stats(Recording.points)
        if (Recording.points.size % 15 == 0) db.updateStats(Recording.trackId, Recording.stats)
        update()
        Recording.changed()
    }

    @Deprecated("Android < 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    override fun onDestroy() {
        lm?.removeUpdates(this)
        lm = null
        super.onDestroy()
    }

    // --- Notification ---

    private fun update(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotified < 5000) return
        lastNotified = now
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        NotificationManagerCompat.from(this).notify(NOTIF_ID, notification())
    }

    private fun notification(): android.app.Notification {
        channel(this)
        val s = Recording.stats
        val text = "${Geo.km(s.distance)} · ${Geo.duration(s.movingMs)}" + if (s.gain >= 1) " · +${s.gain.toInt()} m" else ""
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif_track)
            .setContentTitle(if (Recording.paused) "Trajet en pause" else "Trajet en cours")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
        if (Recording.paused) b.addAction(0, "Reprendre", action(ACTION_RESUME, 1))
        else b.addAction(0, "Pause", action(ACTION_PAUSE, 1))
        b.addAction(0, "Terminer", action(ACTION_STOP, 2))
        return b.build()
    }

    private fun action(a: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, TrackService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val ACTION_PAUSE = "fr.carte.PAUSE"
        const val ACTION_RESUME = "fr.carte.RESUME"
        const val ACTION_STOP = "fr.carte.STOP"
        private const val CHANNEL = "track"
        private const val NOTIF_ID = 1

        fun defaultName(now: Long): String =
            "Trajet du " + SimpleDateFormat("d MMM yyyy 'à' HH'h'mm", Locale.FRANCE).format(Date(now))

        fun channel(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Trajet en cours", NotificationManager.IMPORTANCE_LOW))
            }
        }

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, TrackService::class.java))
        fun send(ctx: Context, action: String) = ctx.startService(Intent(ctx, TrackService::class.java).setAction(action))
    }
}

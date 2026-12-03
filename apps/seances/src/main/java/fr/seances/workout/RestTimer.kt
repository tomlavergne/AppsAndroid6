package fr.seances.workout

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.seances.App
import fr.seances.R
import java.text.DateFormat
import java.util.Date

/**
 * Minuteur de repos. L'heure de fin est enregistrée (Prefs.restEnd) et une alarme la déclenche,
 * même téléphone en veille ; une notification persistante l'affiche avec « +15 s » et « Passer ».
 * L'écran de séance lit simplement Prefs.restEnd chaque seconde.
 */
object RestTimer {
    private const val CHANNEL = "rest"
    private const val CHANNEL_DONE = "rest_done"
    private const val NOTIF = 1
    const val ACTION_DONE = "fr.seances.REST_DONE"
    const val ACTION_ADD = "fr.seances.REST_ADD"
    const val ACTION_SKIP = "fr.seances.REST_SKIP"

    private val prefs get() = App.instance.prefs

    fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Minuteur de repos", NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
        })
        // Le son et la vibration de fin sont joués par l'app (réglables) : canal silencieux mais visible.
        nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Fin du repos", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null); enableVibration(false); setShowBadge(false)
        })
    }

    /** Secondes restantes, 0 s'il n'y a pas de repos en cours. */
    fun remaining(): Int {
        val end = prefs.restEnd
        if (end == 0L) return 0
        return ((end - System.currentTimeMillis() + 999) / 1000).toInt().coerceAtLeast(0)
    }

    val active get() = prefs.restEnd != 0L

    fun start(ctx: Context, seconds: Int) {
        if (seconds <= 0) return
        prefs.restTotal = seconds
        prefs.restEnd = System.currentTimeMillis() + seconds * 1000L
        schedule(ctx)
    }

    fun add(ctx: Context, delta: Int) {
        if (!active) return
        val end = (prefs.restEnd + delta * 1000L).coerceAtLeast(System.currentTimeMillis() + 1000)
        prefs.restTotal = (prefs.restTotal + delta).coerceAtLeast(1)
        prefs.restEnd = end
        schedule(ctx)
    }

    fun stop(ctx: Context) {
        prefs.restEnd = 0
        alarm(ctx)?.cancel(pending(ctx, ACTION_DONE))
        NotificationManagerCompat.from(ctx).cancel(NOTIF)
    }

    private fun alarm(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun pending(ctx: Context, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, action.hashCode(), Intent(ctx, RestReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun openWorkout(ctx: Context): PendingIntent =
        PendingIntent.getActivity(
            ctx, 0, Intent(ctx, WorkoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun schedule(ctx: Context) {
        val end = prefs.restEnd
        val am = alarm(ctx) ?: return
        val pi = pending(ctx, ACTION_DONE)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, pi)
        }
        notifyRunning(ctx, end)
    }

    private fun notifyRunning(ctx: Context, end: Long) {
        val at = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(end))
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle("Repos")
            .setContentText("Fin à $at")
            .setWhen(end)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .apply { if (Build.VERSION.SDK_INT >= 24) setChronometerCountDown(true) }
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setContentIntent(openWorkout(ctx))
            .addAction(0, "+15 s", pending(ctx, ACTION_ADD))
            .addAction(0, "Passer", pending(ctx, ACTION_SKIP))
            .build()
        post(ctx, n)
    }

    /** Affiche la notification si Android l'autorise (permission demandée à la première série, Android 13+). */
    private fun post(ctx: Context, n: android.app.Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        try {
            NotificationManagerCompat.from(ctx).notify(NOTIF, n)
        } catch (e: SecurityException) {
            // Notifications refusées : le minuteur reste visible dans l'écran de séance.
        }
    }

    /** Fin du repos : vibration, bip, notification « À toi ». */
    fun ring(ctx: Context, done: () -> Unit) {
        prefs.restEnd = 0
        if (prefs.restVibrate) vibrate(ctx, longArrayOf(0, 350, 150, 350))
        val n = NotificationCompat.Builder(ctx, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle("Repos terminé")
            .setContentText("Série suivante !")
            .setAutoCancel(true)
            .setSilent(true)
            .setContentIntent(openWorkout(ctx))
            .build()
        post(ctx, n)
        if (prefs.restSound) beep(done) else done()
    }

    fun vibrate(ctx: Context, pattern: LongArray) {
        val v = ctx.getSystemService(Vibrator::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        else @Suppress("DEPRECATION") v.vibrate(pattern, -1)
    }

    /** Double bip court sur le flux des notifications. */
    fun beep(done: () -> Unit = {}) {
        val tg = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90) }.getOrNull() ?: return done()
        tg.startTone(ToneGenerator.TONE_PROP_BEEP2, 500)
        Handler(Looper.getMainLooper()).postDelayed({ tg.release(); done() }, 700)
    }
}

/** Alarme de fin de repos et boutons de la notification. */
class RestReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            RestTimer.ACTION_ADD -> RestTimer.add(ctx, 15)
            RestTimer.ACTION_SKIP -> RestTimer.stop(ctx)
            RestTimer.ACTION_DONE -> {
                // Alarme d'un repos annulé ou prolongé entre-temps : on l'ignore.
                val end = App.instance.prefs.restEnd
                if (end == 0L || System.currentTimeMillis() < end - 1500) return
                val result = goAsync()
                RestTimer.ring(ctx) { result.finish() }
            }
        }
    }
}

package fr.horloge.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import fr.horloge.MainActivity
import fr.horloge.R
import fr.horloge.data.Alarm
import fr.horloge.data.Alarms
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Canaux et notifications : sonnerie, minuteur en cours, rappels et réveils manqués. */
object Notifs {
    const val CH_RING = "ring"
    const val CH_TIMER = "timer"
    const val CH_INFO = "info"

    const val ID_RING = 1
    const val ID_TIMER = 2
    private const val ID_MISSED = 3
    private const val ID_SNOOZE_BASE = 1000

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_RING, "Sonneries", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Réveils et minuteur qui sonnent"
            setSound(null, null) // l'app joue elle-même la sonnerie choisie
            enableVibration(false)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(CH_TIMER, "Minuteur en cours", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Temps restant du minuteur"
        })
        nm.createNotificationChannel(NotificationChannel(CH_INFO, "Rappels et réveils manqués", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun openApp(ctx: Context, tab: String): PendingIntent = PendingIntent.getActivity(
        ctx, 100 + tab.hashCode() % 100,
        Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, tab).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun receiver(ctx: Context, action: String, code: Int, id: Int = 0): PendingIntent = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, AlarmReceiver::class.java).setAction(action).putExtra(AlarmReceiver.EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun time(at: Long) = SimpleDateFormat("H:mm", Locale.FRANCE).format(Date(at))

    private fun post(ctx: Context, id: Int, n: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return // notifications refusées : rien à afficher
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }

    /** Minuteur en marche : compte à rebours dans la notification (Android 7+), heure de fin avant. */
    fun timerRunning(ctx: Context, end: Long) {
        val b = NotificationCompat.Builder(ctx, CH_TIMER)
            .setSmallIcon(R.drawable.ic_timer)
            .setContentTitle("Minuteur")
            .setContentText("Se termine à ${time(end)}")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setWhen(end)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setContentIntent(openApp(ctx, MainActivity.TAB_TIMER))
            .addAction(0, "Arrêter", receiver(ctx, AlarmReceiver.ACTION_STOP_TIMER, 20))
        if (Build.VERSION.SDK_INT >= 24) b.setUsesChronometer(true).setChronometerCountDown(true)
        post(ctx, ID_TIMER, b.build())
    }

    fun cancelTimer(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID_TIMER)

    /** Rappel programmé : on peut l'annuler sans attendre. */
    fun snoozed(ctx: Context, a: Alarm, at: Long) {
        post(ctx, ID_SNOOZE_BASE + a.id, NotificationCompat.Builder(ctx, CH_INFO)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("Rappel à ${time(at)}")
            .setContentText(a.label.ifBlank { "Réveil de ${Alarms.time(a.hour, a.minute)}" })
            .setOngoing(true)
            .setContentIntent(openApp(ctx, MainActivity.TAB_ALARMS))
            .addAction(0, "Annuler le rappel", receiver(ctx, AlarmReceiver.ACTION_CANCEL_SNOOZE, 30 + a.id, a.id))
            .build())
    }

    fun cancelSnooze(ctx: Context, id: Int) = NotificationManagerCompat.from(ctx).cancel(ID_SNOOZE_BASE + id)

    fun missed(ctx: Context, alarms: List<Alarm>) {
        val a = alarms.firstOrNull() ?: return
        post(ctx, ID_MISSED, NotificationCompat.Builder(ctx, CH_INFO)
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle("Réveil manqué")
            .setContentText(Alarms.time(a.hour, a.minute) + if (a.label.isNotBlank()) " · ${a.label}" else "")
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx, MainActivity.TAB_ALARMS))
            .build())
    }
}

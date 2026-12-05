package fr.agenda.alarm

import android.Manifest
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
import fr.agenda.R
import fr.agenda.data.Cal
import fr.agenda.data.Days
import fr.agenda.ui.DetailActivity
import java.util.TimeZone

/** Notifications des rappels d'événements. */
object Notifier {
    private const val CHANNEL = "reminders"

    fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Rappels", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rappels des événements de l'agenda"
            },
        )
    }

    fun canPost(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun nid(a: Cal.Alert) = ((a.eventId * 31 + a.begin / 60_000) % Int.MAX_VALUE).toInt().coerceAtLeast(1)

    fun alert(ctx: Context, a: Cal.Alert) {
        if (!canPost(ctx)) return
        val open = PendingIntent.getActivity(
            ctx, nid(a),
            DetailActivity.intent(ctx, a.eventId, a.begin, a.end).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val today = Days.today()
        val text = if (a.allDay) {
            val d = Days.dayOf(a.begin, TimeZone.getTimeZone("UTC"))
            Days.relative(d, today)
        } else {
            val d = Days.dayOf(a.begin)
            (if (d == today) "" else Days.relative(d, today) + ", ") + Days.time(Days.minuteOf(a.begin)) + " – " + Days.time(Days.minuteOf(a.end))
        } + if (a.location.isNotBlank()) " · ${a.location}" else ""
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(a.title.ifBlank { "(Sans titre)" })
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_EVENT)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setWhen(a.begin)
            .setShowWhen(true)
        // Android 13+ : sans l'autorisation, rien n'est montré.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(ctx).notify(nid(a), b.build()) }
    }
}

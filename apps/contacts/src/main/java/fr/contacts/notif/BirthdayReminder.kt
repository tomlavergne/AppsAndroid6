package fr.contacts.notif

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.contacts.App
import fr.contacts.R
import fr.contacts.data.BirthdayList
import fr.contacts.ui.DetailActivity
import kotlinx.coroutines.launch
import java.util.Calendar

/** Rappel d'anniversaire : chaque jour à l'heure réglée, une notification par contact fêté. */
object BirthdayReminder {
    private const val CHANNEL = "birthdays"
    private const val ACTION = "fr.contacts.BIRTHDAYS"

    fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Anniversaires", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 0, Intent(ctx, Receiver::class.java).setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Programme le prochain passage (alarme inexacte : quelques minutes de décalage possibles). */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val prefs = App.instance.prefs
        if (!prefs.birthdays) { am.cancel(pending(ctx)); return }
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, prefs.birthdayHour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                // Heure passée : on rattrape aujourd'hui si ce n'est pas fait, sinon demain.
                if (prefs.birthdayNotified == today()) add(Calendar.DAY_OF_YEAR, 1) else timeInMillis = System.currentTimeMillis() + 60_000L
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending(ctx))
    }

    private fun today(): Int = Calendar.getInstance().let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }

    @SuppressLint("MissingPermission")
    fun notifyToday(ctx: Context) {
        val prefs = App.instance.prefs
        if (!prefs.birthdays || prefs.birthdayNotified == today()) return
        prefs.birthdayNotified = today()
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        for (b in BirthdayList.upcoming(ctx).filter { it.days == 0 }) {
            val id = b.contactId.toInt()
            val open = PendingIntent.getActivity(ctx, id, DetailActivity.intent(ctx, b.contactId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notif_cake)
                .setContentTitle("Anniversaire de ${b.name}")
                .setContentText(b.age?.let { "$it ans aujourd'hui" } ?: "C'est aujourd'hui")
                .setContentIntent(open)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_EVENT)
            b.photo?.let { uri -> runCatching { ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) } }.getOrNull()?.let { n.setLargeIcon(it) } }
            BirthdayList.bestNumber(ctx, b.contactId)?.let { number ->
                val call = Intent(if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) Intent.ACTION_CALL else Intent.ACTION_DIAL,
                    Uri.fromParts("tel", number, null))
                n.addAction(R.drawable.ic_call, "Appeler", PendingIntent.getActivity(ctx, id * 2 + 1, call, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
                n.addAction(R.drawable.ic_chat, "Message", PendingIntent.getActivity(ctx, id * 2 + 2,
                    Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            }
            runCatching { nm.notify("birthday", id, n.build()) }
        }
    }

    /** Alarme du jour, démarrage du téléphone, mise à jour de l'app, changement d'heure. */
    class Receiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val app = ctx.applicationContext
            val pending = goAsync()
            App.instance.scope.launch {
                try {
                    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                    if (intent.action == ACTION || hour >= App.instance.prefs.birthdayHour) notifyToday(app)
                    schedule(app)
                } finally {
                    pending.finish()
                }
            }
        }
    }
}

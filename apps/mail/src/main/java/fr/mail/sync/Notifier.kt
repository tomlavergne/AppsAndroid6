package fr.mail.sync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.mail.App
import fr.mail.R
import fr.mail.data.Account
import fr.mail.data.Msg
import fr.mail.ui.AccountActivity
import fr.mail.ui.MainActivity
import fr.mail.ui.ThreadActivity
import kotlinx.coroutines.launch

/** Notifications : nouveaux messages (avec « Lu » et « Supprimer »), envois et connexions en échec. */
object Notifier {
    private const val NEW = "new"
    private const val PROBLEMS = "problems"
    private const val GROUP = "fr.mail.new"

    fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(NEW, "Nouveaux messages", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(PROBLEMS, "Problèmes d'envoi et de connexion", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun nm(ctx: Context) = NotificationManagerCompat.from(ctx)

    private fun allowed(ctx: Context) = nm(ctx).areNotificationsEnabled()

    private fun pending(ctx: Context, code: Int, i: Intent) =
        PendingIntent.getActivity(ctx, code, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(ctx: Context, code: Int, act: String, msgId: Long) = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, Receiver::class.java).setAction(act).putExtra("msg", msgId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notifId(msgId: Long) = 10_000 + (msgId % 1_000_000).toInt()

    @Suppress("MissingPermission") // vérifié par allowed()
    fun newMessages(ctx: Context, a: Account, msgs: List<Msg>) {
        if (!allowed(ctx)) return
        for (m in msgs.sortedBy { it.date }.takeLast(5)) {
            val sender = m.from?.display ?: "Expéditeur inconnu"
            val n = NotificationCompat.Builder(ctx, NEW)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(sender)
                .setContentText(m.subject.ifBlank { "(sans objet)" })
                .setStyle(NotificationCompat.BigTextStyle().bigText(m.subject.ifBlank { "(sans objet)" } + (if (m.preview.isNotBlank()) "\n" + m.preview else "")))
                .setSubText(a.email)
                .setWhen(m.date)
                .setGroup(GROUP)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_EMAIL)
                .setContentIntent(pending(ctx, notifId(m.id), ThreadActivity.intent(ctx, m.thread, m.folderId)))
                .addAction(0, "Lu", action(ctx, notifId(m.id) * 2, ACT_READ, m.id))
                .addAction(0, "Supprimer", action(ctx, notifId(m.id) * 2 + 1, ACT_DELETE, m.id))
                .build()
            nm(ctx).notify(notifId(m.id), n)
        }
        val total = App.instance.db.unreadInboxes()
        val summary = NotificationCompat.Builder(ctx, NEW)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("$total message${if (total > 1) "s" else ""} non lu${if (total > 1) "s" else ""}")
            .setGroup(GROUP).setGroupSummary(true).setAutoCancel(true)
            .setContentIntent(pending(ctx, 1, Intent(ctx, MainActivity::class.java)))
            .build()
        nm(ctx).notify(1, summary)
    }

    fun cancel(ctx: Context, msgId: Long) = nm(ctx).cancel(notifId(msgId))

    fun cancelAll(ctx: Context) {
        val n = ctx.getSystemService(NotificationManager::class.java)
        // Garder les problèmes ; retirer les nouveaux messages
        if (Build.VERSION.SDK_INT >= 23) n.activeNotifications.filter { it.id == 1 || it.id >= 10_000 }.forEach { n.cancel(it.id) }
    }

    @Suppress("MissingPermission")
    fun sendFailed(ctx: Context, subject: String, error: String) {
        if (!allowed(ctx)) return
        val n = NotificationCompat.Builder(ctx, PROBLEMS)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Message non envoyé : " + subject.ifBlank { "(sans objet)" })
            .setContentText(error)
            .setStyle(NotificationCompat.BigTextStyle().bigText(error))
            .setAutoCancel(true)
            .setContentIntent(pending(ctx, 2, MainActivity.outboxIntent(ctx)))
            .build()
        nm(ctx).notify(2, n)
    }

    @Suppress("MissingPermission")
    fun authFailed(ctx: Context, a: Account) {
        if (!allowed(ctx)) return
        val n = NotificationCompat.Builder(ctx, PROBLEMS)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Connexion refusée : ${a.email}")
            .setContentText("Touche pour saisir à nouveau le mot de passe ou te reconnecter.")
            .setAutoCancel(true)
            .setContentIntent(pending(ctx, 3 + a.id.toInt(), AccountActivity.edit(ctx, a.id)))
            .build()
        nm(ctx).notify(1000 + a.id.toInt(), n)
    }

    fun clearAuth(ctx: Context, accountId: Long) = nm(ctx).cancel(1000 + accountId.toInt())

    const val ACT_READ = "fr.mail.READ"
    const val ACT_DELETE = "fr.mail.DELETE"

    /** Boutons « Lu » et « Supprimer » des notifications. */
    class Receiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val id = intent.getLongExtra("msg", 0)
            val done = goAsync()
            App.instance.scope.launch {
                try {
                    val m = App.instance.db.message(id)
                    if (m != null) when (intent.action) {
                        ACT_READ -> Ops.setSeen(listOf(m), true)
                        ACT_DELETE -> Ops.trash(listOf(m))
                    }
                    cancel(ctx, id)
                } finally { done.finish() }
            }
        }
    }
}

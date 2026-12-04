package fr.taches.alarm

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
import fr.taches.R
import fr.taches.data.Task
import fr.taches.data.Tasks
import fr.taches.ui.EditActivity
import fr.taches.ui.MainActivity

/** Notifications des rappels : une par tâche (« Fait », « Plus tard »), ou un résumé des rappels manqués. */
object Notifier {
    private const val CHANNEL = "reminders"
    private const val MISSED_ID = 0

    fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Rappels", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rappels des tâches à l'heure choisie"
            },
        )
    }

    /** Android 13+ : sans l'autorisation, rien n'est montré (le bandeau de l'écran principal le signale). */
    private fun post(ctx: Context, id: Int, b: NotificationCompat.Builder) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(ctx).notify(id, b.build()) }
    }

    private fun nid(taskId: Long) = (taskId % Int.MAX_VALUE).toInt().coerceAtLeast(1)

    private fun action(ctx: Context, action: String, taskId: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx, nid(taskId) * 4 + if (action == ReminderReceiver.ACTION_DONE) 1 else 2,
        Intent(ctx, ReminderReceiver::class.java).setAction(action).putExtra(ReminderReceiver.EXTRA_ID, taskId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun task(ctx: Context, t: Task) {
        val open = PendingIntent.getActivity(
            ctx, nid(t.id) * 4 + 3,
            Intent(ctx, EditActivity::class.java).putExtra(EditActivity.EXTRA_ID, t.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val today = Tasks.today(System.currentTimeMillis())
        val text = t.note.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
            ?: if (t.dueDay != 0 && t.dueDay != today) Tasks.dueLabel(t.dueDay, today) else null
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(t.title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(R.drawable.ic_check, "Fait", action(ctx, ReminderReceiver.ACTION_DONE, t.id))
            .addAction(R.drawable.ic_snooze, "Plus tard", action(ctx, ReminderReceiver.ACTION_SNOOZE, t.id))
        post(ctx, nid(t.id), b)
    }

    fun missed(ctx: Context, tasks: List<Task>) {
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_TODAY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (tasks.size == 1) "1 rappel manqué" else "${tasks.size} rappels manqués"
        val style = NotificationCompat.InboxStyle().also { s -> tasks.take(6).forEach { s.addLine(it.title) } }
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(tasks.joinToString(", ") { it.title })
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
        post(ctx, MISSED_ID, b)
    }

    fun cancel(ctx: Context, taskId: Long) = NotificationManagerCompat.from(ctx).cancel(nid(taskId))
}

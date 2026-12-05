package fr.habitudes.alarm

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
import fr.habitudes.R
import fr.habitudes.data.Habit
import fr.habitudes.data.Habits
import fr.habitudes.data.History
import fr.habitudes.data.Kind
import fr.habitudes.ui.HabitActivity
import fr.habitudes.ui.MainActivity

/** Notifications : un rappel par habitude (« Fait », « +1 »), et le bilan du soir. */
object Notifier {
    private const val CHANNEL = "reminders"
    private const val CHANNEL_REVIEW = "review"
    private const val REVIEW_ID = 0

    fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Rappels", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Rappel d'une habitude à l'heure choisie"
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REVIEW, "Bilan du soir", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Les habitudes du jour pas encore faites"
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

    private fun nid(habitId: Long) = (habitId % (Int.MAX_VALUE / 4)).toInt().coerceAtLeast(1)

    private fun action(ctx: Context, action: String, habitId: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx, nid(habitId) * 4 + if (action == ReminderReceiver.ACTION_DONE) 1 else 2,
        Intent(ctx, ReminderReceiver::class.java).setAction(action).putExtra(ReminderReceiver.EXTRA_ID, habitId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun habit(ctx: Context, h: Habit, hist: History, today: Int, silent: Boolean = false) {
        val open = PendingIntent.getActivity(
            ctx, nid(h.id) * 4 + 3,
            Intent(ctx, HabitActivity::class.java).putExtra(HabitActivity.EXTRA_ID, h.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when (h.kind) {
            Kind.AVOID -> "Tiens bon : ${Habits.streakLabel(h, Habits.streak(h, hist, today))}"
            else -> Habits.progress(h, hist, today) ?: Habits.frequencyLabel(h)
        }
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(h.name)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOnlyAlertOnce(true)
            .setSilent(silent)
            .setAutoCancel(true)
            .setContentIntent(open)
        if (!silent) b.setDefaults(NotificationCompat.DEFAULT_ALL)
        when (h.kind) {
            Kind.CHECK -> b.addAction(R.drawable.ic_check, "Fait", action(ctx, ReminderReceiver.ACTION_DONE, h.id))
            Kind.AMOUNT -> {
                b.addAction(R.drawable.ic_add, "+1", action(ctx, ReminderReceiver.ACTION_ADD, h.id))
                b.addAction(R.drawable.ic_check, "Objectif atteint", action(ctx, ReminderReceiver.ACTION_DONE, h.id))
            }
            Kind.AVOID -> {}
        }
        post(ctx, nid(h.id), b)
    }

    fun review(ctx: Context, due: List<Habit>) {
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val title = if (due.size == 1) "1 habitude à faire aujourd'hui" else "${due.size} habitudes à faire aujourd'hui"
        val style = NotificationCompat.InboxStyle().also { s -> due.take(7).forEach { s.addLine(it.name) } }
        val b = NotificationCompat.Builder(ctx, CHANNEL_REVIEW)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(due.joinToString(", ") { it.name })
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
        post(ctx, REVIEW_ID, b)
    }

    fun cancel(ctx: Context, habitId: Long) = NotificationManagerCompat.from(ctx).cancel(nid(habitId))
    fun cancelReview(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(REVIEW_ID)
}

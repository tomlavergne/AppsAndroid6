package fr.habitudes.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import fr.habitudes.App
import fr.habitudes.data.Days
import fr.habitudes.data.Habit
import fr.habitudes.data.Habits

/**
 * Une seule alarme Android : la prochaine parmi les rappels des habitudes et le bilan du soir.
 * À chaque réveil, on montre ce qui est arrivé depuis le dernier passage, puis on programme la suivante.
 */
object Scheduler {
    const val ACTION_FIRE = "fr.habitudes.action.FIRE"

    /** Au-delà, un rappel manqué (téléphone éteint) n'est plus montré : il n'a plus de sens. */
    private const val LATE_MS = 2 * 3_600_000L

    private fun am(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun op(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_FIRE),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Android 12+ : l'heure exacte demande une autorisation. */
    fun canExact(ctx: Context) = Build.VERSION.SDK_INT < 31 || am(ctx).canScheduleExactAlarms()

    fun hasReminders(): Boolean = App.instance.prefs.reviewMin >= 0 || App.instance.db.habits().any { it.remindMin >= 0 }

    /** Programme le prochain réveil, ou l'annule s'il n'y a plus rien. */
    fun update(ctx: Context) {
        val now = System.currentTimeMillis()
        val next = (App.instance.db.habits().map { Habits.nextReminder(it, now) } + Habits.nextDaily(App.instance.prefs.reviewMin, now))
            .filter { it > 0 }.minOrNull() ?: 0L
        val am = am(ctx)
        val op = op(ctx)
        if (next == 0L) { am.cancel(op); return }
        runCatching {
            if (!canExact(ctx)) error("exact")
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, op)
        }.onFailure {
            // Sans autorisation d'heure exacte : au plus près, quitte à quelques minutes de retard.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, op)
        }
    }

    /** Montre les rappels et le bilan arrivés depuis le dernier passage (s'il reste à faire), puis reprogramme. */
    fun fire(ctx: Context) {
        val app = App.instance
        val now = System.currentTimeMillis()
        val last = app.prefs.lastCheck.takeIf { it in 1..now } ?: (now - 60_000)
        val from = maxOf(last, now - LATE_MS)
        val today = Days.today(now)
        val habits = app.db.habits()
        val hists = app.db.histories(today - 31)
        fun arrived(minute: Int) = minute >= 0 && Days.at(today, minute).let { it in (from + 1)..now }
        for (h in habits) {
            if (arrived(h.remindMin) && Habits.scheduled(h, today) && (h.kind == fr.habitudes.data.Kind.AVOID || Habits.dueToday(h, hists[h.id].orEmpty(), today))) {
                Notifier.habit(ctx, h, hists[h.id].orEmpty(), today)
            }
        }
        if (arrived(app.prefs.reviewMin)) {
            val due = habits.filter { Habits.dueToday(it, hists[it.id].orEmpty(), today) }
            if (due.isNotEmpty()) Notifier.review(ctx, due)
        }
        app.prefs.lastCheck = now
        update(ctx)
    }

    /** Une habitude cochée ou modifiée : sa notification et le bilan se mettent à jour. */
    fun changed(ctx: Context, h: Habit? = null) {
        val today = Days.today()
        val habits = App.instance.db.habits()
        val hists = App.instance.db.histories(today - 31)
        if (h != null && !Habits.dueToday(h, hists[h.id].orEmpty(), today)) Notifier.cancel(ctx, h.id)
        if (habits.none { Habits.dueToday(it, hists[it.id].orEmpty(), today) }) Notifier.cancelReview(ctx)
        update(ctx)
    }
}

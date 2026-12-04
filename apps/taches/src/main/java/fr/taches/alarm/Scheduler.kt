package fr.taches.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import fr.taches.App
import fr.taches.data.Tasks

/**
 * Une seule alarme Android : celle du prochain rappel. À chaque rappel, on montre ceux qui sont arrivés
 * puis on programme le suivant.
 */
object Scheduler {
    const val ACTION_REMIND = "fr.taches.action.REMIND"

    private fun am(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun op(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 1, Intent(ctx, ReminderReceiver::class.java).setAction(ACTION_REMIND),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Android 12+ : l'heure exacte demande une autorisation. */
    fun canExact(ctx: Context) = Build.VERSION.SDK_INT < 31 || am(ctx).canScheduleExactAlarms()

    /** Programme le prochain rappel, ou annule s'il n'y en a plus. */
    fun update(ctx: Context) {
        val next = Tasks.soonest(App.instance.db.open(), System.currentTimeMillis())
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

    /** Montre les rappels arrivés (y compris ceux manqués téléphone éteint), puis programme le suivant. */
    fun fire(ctx: Context) {
        val db = App.instance.db
        val now = System.currentTimeMillis()
        val (show, missed) = Tasks.due(db.open(), now)
        show.forEach { Notifier.task(ctx, it) }
        if (missed.isNotEmpty()) Notifier.missed(ctx, missed)
        (show + missed).forEach { db.save(it.copy(notified = Tasks.pending(it))) }
        update(ctx)
    }

    /** Après une modification : rappels à jour, notifications des tâches réglées retirées. */
    fun changed(ctx: Context, taskId: Long = 0) {
        if (taskId != 0L) Notifier.cancel(ctx, taskId)
        fire(ctx)
    }
}

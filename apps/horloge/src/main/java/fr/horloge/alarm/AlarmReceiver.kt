package fr.horloge.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.horloge.App
import fr.horloge.data.Alarms

/** Réveils et minuteur qui sonnent, et reprogrammation après un redémarrage ou un changement d'heure. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = App.instance
        val store = app.store
        val now = System.currentTimeMillis()
        when (intent.action) {
            Scheduler.ACTION_ALARM -> {
                val at = intent.getLongExtra(Scheduler.EXTRA_AT, now)
                val all = store.alarms
                val due = Alarms.dueAt(all, at)
                if (due.isNotEmpty()) {
                    val ids = due.map { it.id }.toSet()
                    store.alarms = all.map { if (it.id in ids) Alarms.afterRing(it) else it }
                    // Une sonnerie très en retard (téléphone éteint) n'est plus utile : elle est signalée comme manquée.
                    if (now - at > 30 * 60_000L) Notifs.missed(ctx, due) else RingService.ringAlarms(ctx, due.map { it.id })
                }
                Scheduler.reschedule(ctx)
            }
            Scheduler.ACTION_TIMER -> {
                if (store.timerEnd == 0L) return // minuteur arrêté entre-temps
                store.timerEnd = 0
                store.timerLeft = 0
                Notifs.cancelTimer(ctx)
                RingService.ringTimer(ctx)
            }
            ACTION_CANCEL_SNOOZE -> {
                val id = intent.getIntExtra(EXTRA_ID, -1)
                store.alarm(id)?.let { store.save(it.copy(snoozedUntil = 0)) }
                Notifs.cancelSnooze(ctx, id)
                Scheduler.reschedule(ctx)
            }
            ACTION_STOP_TIMER -> Timer.reset(ctx)
        }
    }

    companion object {
        const val ACTION_CANCEL_SNOOZE = "fr.horloge.action.CANCEL_SNOOZE"
        const val ACTION_STOP_TIMER = "fr.horloge.action.STOP_TIMER"
        const val EXTRA_ID = "id"

        /** Démarrage, mise à jour de l'app, changement d'heure ou de fuseau : tout est reprogrammé. */
        fun restore(ctx: Context) {
            val store = App.instance.store
            Scheduler.reschedule(ctx)
            val end = store.timerEnd
            when {
                end == 0L -> {}
                end > System.currentTimeMillis() -> { Scheduler.scheduleTimer(ctx, end); Notifs.timerRunning(ctx, end) }
                else -> { store.timerEnd = 0; RingService.ringTimer(ctx) }
            }
        }
    }
}

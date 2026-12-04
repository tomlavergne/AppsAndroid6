package fr.taches.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.taches.App
import fr.taches.data.Tasks

/** L'heure d'un rappel est arrivée, ou « Fait » / « Plus tard » touché dans une notification. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val db = App.instance.db
        val id = intent.getLongExtra(EXTRA_ID, 0)
        val now = System.currentTimeMillis()
        when (intent.action) {
            Scheduler.ACTION_REMIND -> Scheduler.fire(ctx)
            ACTION_DONE -> {
                db.task(id)?.let { db.save(Tasks.complete(it, now, Tasks.today(now))) }
                Scheduler.changed(ctx, id)
            }
            ACTION_SNOOZE -> {
                db.task(id)?.let { db.save(it.copy(snoozeAt = Tasks.snooze(now), notified = 0)) }
                Scheduler.changed(ctx, id)
            }
        }
    }

    companion object {
        const val ACTION_DONE = "fr.taches.action.DONE"
        const val ACTION_SNOOZE = "fr.taches.action.SNOOZE"
        const val EXTRA_ID = "id"
    }
}

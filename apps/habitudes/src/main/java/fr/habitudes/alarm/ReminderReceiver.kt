package fr.habitudes.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.habitudes.App
import fr.habitudes.data.Days
import fr.habitudes.data.Habits
import fr.habitudes.data.Kind

/** Réveil des rappels, et boutons des notifications : « Fait » et « +1 » sans ouvrir l'app. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Scheduler.ACTION_FIRE -> Scheduler.fire(ctx)
            ACTION_DONE, ACTION_ADD -> {
                val db = App.instance.db
                val h = db.habit(intent.getLongExtra(EXTRA_ID, 0)) ?: return
                val today = Days.today()
                val now = db.history(h.id)[today] ?: 0
                val value = when {
                    h.kind == Kind.AMOUNT && intent.action == ACTION_ADD -> now + 1
                    h.kind == Kind.AMOUNT -> maxOf(now, h.goal)
                    else -> 1
                }
                db.set(h.id, today, value)
                val hist = db.history(h.id)
                // Quantité pas encore atteinte : la notification reste, avec le nouveau compte.
                if (Habits.doneOn(h, hist, today)) Notifier.cancel(ctx, h.id) else Notifier.habit(ctx, h, hist, today, silent = true)
                Scheduler.changed(ctx, h)
            }
        }
    }

    companion object {
        const val ACTION_DONE = "fr.habitudes.action.DONE"
        const val ACTION_ADD = "fr.habitudes.action.ADD"
        const val EXTRA_ID = "id"
    }
}

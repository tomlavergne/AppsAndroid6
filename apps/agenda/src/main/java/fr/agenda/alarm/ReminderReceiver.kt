package fr.agenda.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract.CalendarAlerts
import fr.agenda.App
import fr.agenda.data.Cal

/**
 * Le calendrier d'Android programme lui-même les rappels (même après un redémarrage) et diffuse
 * EVENT_REMINDER à l'heure dite ; on montre alors les rappels arrivés, puis on les marque montrés.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (!Cal.granted(ctx)) return
        val pending = goAsync()
        Thread {
            try {
                val now = System.currentTimeMillis()
                val show = App.instance.prefs.notify
                Cal.dueAlerts(ctx, now).forEach { a ->
                    // Un rappel d'un événement déjà fini (téléphone resté éteint) n'est plus montré.
                    if (show && a.end > now - 15 * 60_000) Notifier.alert(ctx, a)
                    Cal.alertState(ctx, a.id, CalendarAlerts.STATE_FIRED)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }.start()
    }
}

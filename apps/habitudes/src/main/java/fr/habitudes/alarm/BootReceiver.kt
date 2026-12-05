package fr.habitudes.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Les alarmes d'Android s'effacent au redémarrage et à la mise à jour de l'app : on reprogramme. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED, "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            -> Scheduler.fire(ctx)
        }
    }
}

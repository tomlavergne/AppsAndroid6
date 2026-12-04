package fr.horloge.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import fr.horloge.App
import fr.horloge.MainActivity
import fr.horloge.data.Alarms

/**
 * Programmation auprès d'Android : une seule alarme pour le prochain réveil (setAlarmClock : exacte,
 * même en veille, avec l'icône de réveil dans la barre d'état), une autre pour la fin du minuteur.
 */
object Scheduler {
    const val ACTION_ALARM = "fr.horloge.action.ALARM"
    const val ACTION_TIMER = "fr.horloge.action.TIMER"
    const val EXTRA_AT = "at"

    private fun am(ctx: Context) = ctx.getSystemService(AlarmManager::class.java)

    private fun broadcast(ctx: Context, action: String, code: Int, at: Long = 0): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, code, Intent(ctx, AlarmReceiver::class.java).setAction(action).putExtra(EXTRA_AT, at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Écran ouvert en touchant le prochain réveil dans la barre d'état. */
    private fun show(ctx: Context, tab: String): PendingIntent = PendingIntent.getActivity(
        ctx, tab.hashCode(), Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, tab)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Android 12+ : l'heure exacte demande une autorisation (accordée d'office à une app de réveil à partir d'Android 13). */
    fun canExact(ctx: Context) = Build.VERSION.SDK_INT < 31 || am(ctx).canScheduleExactAlarms()

    /** Programme la prochaine sonnerie de réveil, ou annule s'il n'y en a plus. */
    fun reschedule(ctx: Context) {
        val store = App.instance.store
        val next = Alarms.soonest(store.alarms, System.currentTimeMillis())
        val am = am(ctx)
        if (next == null) {
            am.cancel(broadcast(ctx, ACTION_ALARM, 1))
            return
        }
        val at = next.second
        val op = broadcast(ctx, ACTION_ALARM, 1, at)
        runCatching {
            if (!canExact(ctx)) error("exact")
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show(ctx, MainActivity.TAB_ALARMS)), op)
        }.onFailure {
            // Sans autorisation d'heure exacte : au plus près possible, quitte à quelques minutes de retard.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, op)
        }
    }

    fun scheduleTimer(ctx: Context, end: Long) {
        val op = broadcast(ctx, ACTION_TIMER, 2, end)
        val am = am(ctx)
        runCatching {
            if (!canExact(ctx)) error("exact")
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, op)
        }.onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, end, op) }
    }

    fun cancelTimer(ctx: Context) = am(ctx).cancel(broadcast(ctx, ACTION_TIMER, 2))
}

package fr.horloge.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Annonces du système (seules actions acceptées) : redémarrage, mise à jour de l'app, changement d'heure ou de fuseau. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action in ACTIONS) AlarmReceiver.restore(ctx)
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED,
        )
    }
}

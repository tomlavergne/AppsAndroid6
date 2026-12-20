package fr.reglages.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Au démarrage (et après chaque relance de l'interface) : republie la tuile « Thème » du volet. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) SystemTheme.publishTile(ctx)
    }
}

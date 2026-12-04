package fr.reglages.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.reglages.App

/**
 * Bascule clair ⇄ sombre demandée par une autre app de la suite (menu d'Épure, utile sur
 * Android 6 qui n'a pas de tuiles). Protégé par fr.suite.permission.SUITE.
 */
class ThemeToggleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == ACTION) App.instance.theme.toggle()
    }

    companion object {
        const val ACTION = "fr.reglages.action.TOGGLE_THEME"
    }
}

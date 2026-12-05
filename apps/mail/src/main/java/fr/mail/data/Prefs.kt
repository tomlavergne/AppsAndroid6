package fr.mail.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Couleur d'accent de la suite, réglée dans l'app Réglages (clé d'Accent). */
    val accent: String get() = SuiteTheme.accent(app)

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(SuiteTheme.mode(app)) { ThemeMode.DARK })

    /** Relève automatique, en minutes ; 0 = seulement à l'ouverture et en tirant la liste. */
    var interval: Int
        get() = sp.getInt("interval", 30)
        set(v) = sp.edit().putInt("interval", v).apply()

    /** Notification des nouveaux messages (boîtes de réception). */
    var notify: Boolean
        get() = sp.getBoolean("notify", true)
        set(v) = sp.edit().putBoolean("notify", v).apply()

    /** Délai pour annuler un envoi, en secondes (0 = envoi immédiat). */
    var undoDelay: Int
        get() = sp.getInt("undo_delay", 10)
        set(v) = sp.edit().putInt("undo_delay", v).apply()

    /** Images distantes : toujours demander (false) ou toujours afficher (true). */
    var imagesAlways: Boolean
        get() = sp.getBoolean("images_always", false)
        set(v) = sp.edit().putBoolean("images_always", v).apply()

    /** Garder les messages lisibles sans réseau : corps téléchargés sur cette période (jours). */
    var offlineDays: Int
        get() = sp.getInt("offline_days", 30)
        set(v) = sp.edit().putInt("offline_days", v).apply()

    /** Dernier dossier ouvert : -1 = toutes les boîtes de réception. */
    var lastFolder: Long
        get() = sp.getLong("last_folder", -1)
        set(v) = sp.edit().putLong("last_folder", v).apply()

    var askedContacts: Boolean
        get() = sp.getBoolean("asked_contacts", false)
        set(v) = sp.edit().putBoolean("asked_contacts", v).apply()

    var askedNotif: Boolean
        get() = sp.getBoolean("asked_notif", false)
        set(v) = sp.edit().putBoolean("asked_notif", v).apply()
}

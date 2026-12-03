package fr.contacts.data

import android.content.Context
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Indice dans ThemeMode : 0 = sombre, 1 = clair, 2 = système. */
    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) = sp.edit().putInt("theme", v).apply()

    /** Couleur d'accent (clé de core.ui.Accent), blanc par défaut. */
    var accent: String
        get() = sp.getString("accent", "white")!!
        set(v) = sp.edit().putString("accent", v).apply()

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(theme) { ThemeMode.DARK })

    /** Tri par nom de famille (sinon par prénom). */
    var sortByFamily: Boolean
        get() = sp.getBoolean("sort_family", false)
        set(v) = sp.edit().putBoolean("sort_family", v).apply()

    /** Affichage « Nom Prénom » (sinon « Prénom Nom »). */
    var familyFirst: Boolean
        get() = sp.getBoolean("family_first", false)
        set(v) = sp.edit().putBoolean("family_first", v).apply()

    /** Compte des nouveaux contacts (AccountRef.key) ; vide = le téléphone. */
    var defaultAccount: String
        get() = sp.getString("default_account", "")!!
        set(v) = sp.edit().putString("default_account", v).apply()

    var birthdays: Boolean
        get() = sp.getBoolean("birthdays", true)
        set(v) = sp.edit().putBoolean("birthdays", v).apply()

    /** Heure du rappel d'anniversaire (0-23). */
    var birthdayHour: Int
        get() = sp.getInt("birthday_hour", 9)
        set(v) = sp.edit().putInt("birthday_hour", v).apply()

    /** Dernier jour (AAAAJJJ) où les anniversaires ont été notifiés : une seule fois par jour. */
    var birthdayNotified: Int
        get() = sp.getInt("birthday_notified", 0)
        set(v) = sp.edit().putInt("birthday_notified", v).apply()
}

package fr.agenda.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Thème de la suite, réglé dans l'app Réglages (indice dans ThemeMode). */
    val theme: Int get() = SuiteTheme.mode(app)

    /** Couleur d'accent de la suite, réglée dans l'app Réglages (clé d'Accent). */
    val accent: String get() = SuiteTheme.accent(app)

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(theme) { ThemeMode.DARK })

    private fun bool(key: String, def: Boolean) = sp.getBoolean(key, def)
    private fun set(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()

    var holidays: Boolean get() = bool("holidays", true); set(v) = set("holidays", v)
    var birthdays: Boolean get() = bool("birthdays", false); set(v) = set("birthdays", v)
    var tasks: Boolean get() = bool("tasks", true); set(v) = set("tasks", v)

    /** Notifications des rappels par l'Agenda (à couper si une autre app d'agenda les montre déjà). */
    var notify: Boolean get() = bool("notify", true); set(v) = set("notify", v)

    /** Onglet affiché : 0 Mois, 1 Semaine, 2 Planning. */
    var tab: Int
        get() = sp.getInt("tab", 0)
        set(v) = sp.edit().putInt("tab", v).apply()

    /** Dernier agenda choisi pour un nouvel événement. */
    var lastCalendar: Long
        get() = sp.getLong("last_calendar", 0)
        set(v) = sp.edit().putLong("last_calendar", v).apply()

    /** Rappel proposé pour un nouvel événement (minutes avant ; -1 = aucun). */
    var defaultReminder: Int
        get() = sp.getInt("default_reminder", 10)
        set(v) = sp.edit().putInt("default_reminder", v).apply()

    /** Permission Calendrier déjà demandée une fois (sinon on la demande au lancement). */
    var askedCalendar: Boolean get() = bool("asked_calendar", false); set(v) = set("asked_calendar", v)
}

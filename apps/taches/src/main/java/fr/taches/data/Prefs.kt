package fr.taches.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Thème de la suite, réglé dans l'app Réglages (indice dans ThemeMode). */
    val theme: Int
        get() = SuiteTheme.mode(app)

    /** Couleur d'accent de la suite, réglée dans l'app Réglages (clé d'Accent). */
    val accent: String
        get() = SuiteTheme.accent(app)

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(theme) { ThemeMode.DARK })

    /** Liste choisie dans l'onglet Listes (0 = toutes). */
    var list: Long
        get() = sp.getLong("list", 0)
        set(v) = sp.edit().putLong("list", v).apply()

    /** Section « Terminées » dépliée. */
    var showDone: Boolean
        get() = sp.getBoolean("show_done", false)
        set(v) = sp.edit().putBoolean("show_done", v).apply()
}

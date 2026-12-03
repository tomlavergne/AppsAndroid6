package fr.seances.data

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

    /** Repos par défaut entre deux séries, en secondes. */
    var defaultRest: Int
        get() = sp.getInt("rest", 90)
        set(v) = sp.edit().putInt("rest", v).apply()

    /** Pas des boutons − / + des charges, en kg. */
    var weightStep: Double
        get() = sp.getFloat("weight_step", 2.5f).toDouble()
        set(v) = sp.edit().putFloat("weight_step", v.toFloat()).apply()

    var restSound: Boolean
        get() = sp.getBoolean("rest_sound", true)
        set(v) = sp.edit().putBoolean("rest_sound", v).apply()

    var restVibrate: Boolean
        get() = sp.getBoolean("rest_vibrate", true)
        set(v) = sp.edit().putBoolean("rest_vibrate", v).apply()

    var keepScreenOn: Boolean
        get() = sp.getBoolean("screen_on", true)
        set(v) = sp.edit().putBoolean("screen_on", v).apply()

    /** Fin du repos en cours (heure en ms), 0 s'il n'y en a pas. */
    var restEnd: Long
        get() = sp.getLong("rest_end", 0)
        set(v) = sp.edit().putLong("rest_end", v).apply()

    /** Durée totale du repos en cours, pour la barre de progression. */
    var restTotal: Int
        get() = sp.getInt("rest_total", 0)
        set(v) = sp.edit().putInt("rest_total", v).apply()
}

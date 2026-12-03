package fr.seances.data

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

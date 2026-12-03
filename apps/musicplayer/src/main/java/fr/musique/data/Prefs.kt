package fr.musique.data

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

    var sort: Library.Sort
        get() = runCatching { Library.Sort.valueOf(sp.getString("sort", null)!!) }.getOrDefault(Library.Sort.TITLE)
        set(v) = sp.edit().putString("sort", v.name).apply()

    /** Durée du fondu enchaîné en secondes (0 = enchaînement sans blanc). */
    var crossfadeSec: Int
        get() = sp.getInt("crossfade", 0)
        set(v) = sp.edit().putInt("crossfade", v).apply()

    /** Normalisation du volume via les tags ReplayGain. */
    var normalize: Boolean
        get() = sp.getBoolean("normalize", true)
        set(v) = sp.edit().putBoolean("normalize", v).apply()

    var eqEnabled: Boolean
        get() = sp.getBoolean("eq_on", false)
        set(v) = sp.edit().putBoolean("eq_on", v).apply()

    /** Préréglage système (≥ 0) ou réglage manuel (-1). */
    var eqPreset: Int
        get() = sp.getInt("eq_preset", -1)
        set(v) = sp.edit().putInt("eq_preset", v).apply()

    /** Niveaux manuels des bandes, en millibels. */
    var eqLevels: List<Int>
        get() = sp.getString("eq_levels", "")!!.split(',').mapNotNull { it.toIntOrNull() }
        set(v) = sp.edit().putString("eq_levels", v.joinToString(",")).apply()

    /** Renforcement des basses, 0 à 1000. */
    var bassBoost: Int
        get() = sp.getInt("bass", 0)
        set(v) = sp.edit().putInt("bass", v).apply()

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(theme) { ThemeMode.DARK })
}

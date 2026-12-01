package fr.musique.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** 0 = sombre, 1 = clair, 2 = système. */
    var theme: Int
        get() = sp.getInt("theme", 0)
        set(v) = sp.edit().putInt("theme", v).apply()

    /** Couleur d'accent (clé de ui.common.Accent), blanc par défaut. */
    var accent: String
        get() = sp.getString("accent", "white")!!
        set(v) = sp.edit().putString("accent", v).apply()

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

    fun applyTheme() {
        AppCompatDelegate.setDefaultNightMode(
            when (theme) {
                1 -> AppCompatDelegate.MODE_NIGHT_NO
                2 -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                else -> AppCompatDelegate.MODE_NIGHT_YES
            }
        )
    }
}

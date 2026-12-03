package fr.telephone.data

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

    /** Rejeter les appels en numéro masqué. */
    var blockHidden: Boolean
        get() = sp.getBoolean("block_hidden", false)
        set(v) = sp.edit().putBoolean("block_hidden", v).apply()

    /** Rejeter les numéros absents des contacts (masqués compris). */
    var blockUnknown: Boolean
        get() = sp.getBoolean("block_unknown", false)
        set(v) = sp.edit().putBoolean("block_unknown", v).apply()

    /** Rejeter les préfixes réservés au démarchage (0162, 0163, 0270…). */
    var blockTelemarketing: Boolean
        get() = sp.getBoolean("block_telemarketing", false)
        set(v) = sp.edit().putBoolean("block_telemarketing", v).apply()

    /** Son des touches du clavier. */
    var dialTones: Boolean
        get() = sp.getBoolean("dial_tones", true)
        set(v) = sp.edit().putBoolean("dial_tones", v).apply()

    fun rules() = Screening.Rules(blockHidden, blockUnknown, blockTelemarketing)
}

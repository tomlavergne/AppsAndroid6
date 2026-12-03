package fr.telephone.data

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

package fr.calcul.data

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

    /** Angles en degrés (sinon radians). */
    var degrees: Boolean
        get() = sp.getBoolean("degrees", true)
        set(v) = sp.edit().putBoolean("degrees", v).apply()

    /** Panneau scientifique ouvert (en portrait). */
    var scientific: Boolean
        get() = sp.getBoolean("scientific", false)
        set(v) = sp.edit().putBoolean("scientific", v).apply()

    /** Expression en cours, retrouvée au lancement suivant. */
    var expression: String
        get() = sp.getString("expression", "")!!
        set(v) = sp.edit().putString("expression", v).apply()

    /** Mémoire (M+, M−, MR) ; null = vide. */
    var memory: Double?
        get() = if (sp.contains("memory")) Double.fromBits(sp.getLong("memory", 0)) else null
        set(v) = sp.edit().apply { if (v == null) remove("memory") else putLong("memory", v.toRawBits()) }.apply()

    var history: List<Entry>
        get() = History.read(sp.getString("history", null))
        set(v) = sp.edit().putString("history", History.write(v)).apply()

    // Convertisseur : catégorie, unité et valeur de départ.
    var convCategory: Int
        get() = sp.getInt("conv_category", 0)
        set(v) = sp.edit().putInt("conv_category", v).apply()

    fun convUnit(category: Int, default: Int) = sp.getInt("conv_unit_$category", default)
    fun setConvUnit(category: Int, unit: Int) = sp.edit().putInt("conv_unit_$category", unit).apply()

    var convValue: String
        get() = sp.getString("conv_value", "1")!!
        set(v) = sp.edit().putString("conv_value", v).apply()
}

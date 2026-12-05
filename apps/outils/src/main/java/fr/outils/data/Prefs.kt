package fr.outils.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    val accent: String get() = SuiteTheme.accent(app)
    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(SuiteTheme.mode(app)) { ThemeMode.DARK })

    private fun float(key: String, def: Float) = sp.getFloat(key, def)
    private fun put(key: String, v: Float) = sp.edit().putFloat(key, v).apply()

    /** Boussole : corriger la déclinaison (nord vrai) avec la dernière position connue. */
    var trueNorth: Boolean
        get() = sp.getBoolean("true_north", true)
        set(v) = sp.edit().putBoolean("true_north", v).apply()

    /** Niveau : zéro choisi par l'utilisateur (à plat : x, y ; debout : bord). */
    var flatX: Float get() = float("flat_x", 0f); set(v) = put("flat_x", v)
    var flatY: Float get() = float("flat_y", 0f); set(v) = put("flat_y", v)
    var edge: Float get() = float("edge", 0f); set(v) = put("edge", v)

    /** Sonomètre : décalage dBFS → dB. */
    var soundOffset: Float get() = float("sound_offset", Sound.DEFAULT_OFFSET); set(v) = put("sound_offset", v)

    /** Règle : correction de la densité de l'écran (1 = celle annoncée par Android). */
    var rulerScale: Float get() = float("ruler_scale", 1f); set(v) = put("ruler_scale", v)

    var askedLocation: Boolean
        get() = sp.getBoolean("asked_location", false)
        set(v) = sp.edit().putBoolean("asked_location", v).apply()
}

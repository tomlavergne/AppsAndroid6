package fr.navigateur.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

/** Réglages du navigateur et onglets gardés. Thème et couleur : ceux de la suite (lecture seule). */
class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = ctx.getSharedPreferences("navigateur", Context.MODE_PRIVATE)

    val accent: String get() = SuiteTheme.accent(app)
    val themeMode: ThemeMode get() = ThemeMode.entries.getOrElse(SuiteTheme.mode(app)) { ThemeMode.DARK }
    fun applyTheme() = Theme.apply(themeMode)

    var engine: Engine
        get() = Engines.byId(sp.getString("engine", null))
        set(v) { sp.edit().putString("engine", v.id).apply() }

    /** Bloqueur de pubs (uBlock Origin) et protection renforcée contre le pistage en mode strict. */
    var blocker: Boolean
        get() = sp.getBoolean("blocker", true)
        set(v) { sp.edit().putBoolean("blocker", v).apply() }

    /** Cookies des autres sites bloqués (sinon isolés site par site). */
    var blockThirdPartyCookies: Boolean
        get() = sp.getBoolean("third_party", false)
        set(v) { sp.edit().putBoolean("third_party", v).apply() }

    var tabs: String?
        get() = sp.getString("tabs", null)
        set(v) { sp.edit().putString("tabs", v).apply() }
}

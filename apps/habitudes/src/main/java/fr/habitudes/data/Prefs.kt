package fr.habitudes.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    /** Couleur d'accent de la suite, réglée dans l'app Réglages (clé d'Accent). */
    val accent: String
        get() = SuiteTheme.accent(app)

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(SuiteTheme.mode(app)) { ThemeMode.DARK })

    /** Bilan du soir : minutes depuis minuit, -1 = désactivé. */
    var reviewMin: Int
        get() = sp.getInt("review_min", -1)
        set(v) = sp.edit().putInt("review_min", v).apply()

    /** Dernier passage des rappels : on montre ceux arrivés depuis. */
    var lastCheck: Long
        get() = sp.getLong("last_check", 0)
        set(v) = sp.edit().putLong("last_check", v).apply()

    var askedNotif: Boolean
        get() = sp.getBoolean("asked_notif", false)
        set(v) = sp.edit().putBoolean("asked_notif", v).apply()
}

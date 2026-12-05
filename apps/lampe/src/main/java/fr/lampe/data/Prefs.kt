package fr.lampe.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    val accent: String get() = SuiteTheme.accent(app)
    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(SuiteTheme.mode(app)) { ThemeMode.DARK })

    /** Vitesse du stroboscope, en éclairs par seconde. */
    var hz: Int
        get() = sp.getInt("hz", 5)
        set(v) = sp.edit().putInt("hz", v).apply()

    /** Intensité choisie (Android 13+, 0 = la plus forte). */
    var level: Int
        get() = sp.getInt("level", 0)
        set(v) = sp.edit().putInt("level", v).apply()

    var askedCamera: Boolean
        get() = sp.getBoolean("asked_camera", false)
        set(v) = sp.edit().putBoolean("asked_camera", v).apply()

    var askedNotif: Boolean
        get() = sp.getBoolean("asked_notif", false)
        set(v) = sp.edit().putBoolean("asked_notif", v).apply()
}

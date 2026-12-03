package fr.reglages.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme

/**
 * Thème et couleur de toute la suite : le seul endroit où ils sont enregistrés. Publiés aux autres
 * apps par [ThemeProvider] ; chaque changement les prévient (observateur de SuiteTheme).
 */
class ThemeStore(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("theme", Context.MODE_PRIVATE)

    val values get() = SuiteTheme.sanitize(
        if (sp.contains("mode")) sp.getInt("mode", SuiteTheme.DEFAULT_MODE) else null,
        sp.getString("accent", null),
    )

    fun setMode(mode: Int) {
        sp.edit().putInt("mode", mode).commit()
        changed()
    }

    fun setAccent(key: String) {
        sp.edit().putString("accent", key).commit()
        changed()
    }

    private fun changed() {
        SuiteTheme.invalidate()
        app.contentResolver.notifyChange(SuiteTheme.URI, null)
    }
}

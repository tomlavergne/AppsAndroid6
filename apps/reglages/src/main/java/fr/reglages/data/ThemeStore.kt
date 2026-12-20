package fr.reglages.data

import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.service.quicksettings.TileService
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.ThemeMode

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

    /** Les apps de la suite sont-elles en sombre en ce moment ? */
    fun isDark() = effectiveDark(values.mode, systemDark())

    /** Bascule clair ⇄ sombre (tuile du volet, menu d'Épure). « Selon le système » passe à l'inverse. */
    fun toggle() = setMode(toggled(values.mode, systemDark()))

    /** Android 10+ : mode sombre d'Android ; avant, « Selon le système » donne du clair. */
    private fun systemDark() = Build.VERSION.SDK_INT >= 29 &&
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun changed() {
        SuiteTheme.invalidate()
        app.contentResolver.notifyChange(SuiteTheme.URI, null)
        SystemTheme.publishTile(app)
        if (Build.VERSION.SDK_INT >= 24) {
            runCatching { TileService.requestListeningState(app, ComponentName(app, ThemeTile::class.java)) }
        }
    }

    companion object {
        /** Kotlin pur, testé. */
        fun effectiveDark(mode: Int, systemDark: Boolean) = when (ThemeMode.entries[mode]) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> systemDark
        }

        fun toggled(mode: Int, systemDark: Boolean) =
            (if (effectiveDark(mode, systemDark)) ThemeMode.LIGHT else ThemeMode.DARK).ordinal
    }
}

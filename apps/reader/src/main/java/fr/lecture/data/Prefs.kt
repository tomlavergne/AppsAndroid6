package fr.lecture.data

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

    // ---------------------------------------------------------------- bibliothèque

    /** Dossiers surveillés : URI d'arborescence SAF, autorisation conservée. */
    var folders: List<String>
        get() = sp.getString("folders", "")!!.split('\n').filter { it.isNotEmpty() }
        set(v) = sp.edit().putString("folders", v.distinct().joinToString("\n")).apply()

    enum class Sort(val label: String) { RECENT("Lus récemment"), TITLE("Titre"), AUTHOR("Auteur"), ADDED("Ajoutés récemment"), PROGRESS("Avancement") }

    var sort: Sort
        get() = runCatching { Sort.valueOf(sp.getString("sort", null)!!) }.getOrDefault(Sort.RECENT)
        set(v) = sp.edit().putString("sort", v.name).apply()

    // ---------------------------------------------------------------- lecture

    /** Taille du texte en % (zoom du WebView, qui agrandit aussi les tailles fixées en px par le livre). */
    var textZoom: Int
        get() = sp.getInt("zoom", 100)
        set(v) = sp.edit().putInt("zoom", v).apply()

    /** Interligne × 10 (15 = 1,5). */
    var lineHeight: Int
        get() = sp.getInt("line_height", 15)
        set(v) = sp.edit().putInt("line_height", v).apply()

    /** Marges latérales en dp. */
    var margin: Int
        get() = sp.getInt("margin", 16)
        set(v) = sp.edit().putInt("margin", v).apply()

    /** Police : book (celle du livre), literata, serif, sans, mono. */
    var font: String
        get() = sp.getString("font", "book")!!
        set(v) = sp.edit().putString("font", v).apply()

    var justify: Boolean
        get() = sp.getBoolean("justify", true)
        set(v) = sp.edit().putBoolean("justify", v).apply()

    /** Pages (true) ou défilement continu dans le chapitre (false). */
    var paged: Boolean
        get() = sp.getBoolean("paged", true)
        set(v) = sp.edit().putBoolean("paged", v).apply()

    var keepScreenOn: Boolean
        get() = sp.getBoolean("screen_on", true)
        set(v) = sp.edit().putBoolean("screen_on", v).apply()

    // ---------------------------------------------------------------- touches

    /** Volume bas = page suivante, volume haut = page précédente. */
    var volumeKeys: Boolean
        get() = sp.getBoolean("volume_keys", true)
        set(v) = sp.edit().putBoolean("volume_keys", v).apply()

    /** Touches apprises (codes KeyEvent) pour la page suivante / précédente. */
    var keysNext: Set<Int>
        get() = codes("keys_next")
        set(v) = sp.edit().putString("keys_next", v.joinToString(",")).apply()

    var keysPrev: Set<Int>
        get() = codes("keys_prev")
        set(v) = sp.edit().putString("keys_prev", v.joinToString(",")).apply()

    private fun codes(k: String) = sp.getString(k, "")!!.split(',').mapNotNull { it.toIntOrNull() }.toSet()
}

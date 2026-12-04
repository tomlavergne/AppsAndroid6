package fr.horloge.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode
import org.json.JSONArray

/** Réglages et état de l'app : réveils, villes, minuteur, chronomètre. Écritures immédiates (commit) : un réveil ne doit pas se perdre. */
class Store(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = ctx.getSharedPreferences("horloge", Context.MODE_PRIVATE)

    val accent: String get() = SuiteTheme.accent(app)
    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(SuiteTheme.mode(app)) { ThemeMode.DARK })

    // --- Réveils ---

    var alarms: List<Alarm>
        get() = Alarms.read(sp.getString("alarms", null))
        set(v) { sp.edit().putString("alarms", Alarms.write(v)).commit() }

    fun alarm(id: Int) = alarms.firstOrNull { it.id == id }

    /** Ajoute ou remplace (même id). */
    fun save(a: Alarm) {
        val list = alarms
        alarms = if (list.any { it.id == a.id }) list.map { if (it.id == a.id) a else it } else list + a
    }

    fun delete(id: Int) { alarms = alarms.filter { it.id != id } }

    fun newId(): Int = (alarms.maxOfOrNull { it.id } ?: 0) + 1

    // --- Horloges du monde (fuseaux, dans l'ordre d'ajout) ---

    var cities: List<String>
        get() = runCatching {
            val a = JSONArray(sp.getString("cities", "[]"))
            (0 until a.length()).map { a.getString(it) }
        }.getOrDefault(emptyList())
        set(v) { sp.edit().putString("cities", JSONArray(v).toString()).apply() }

    // --- Minuteur : [timerEnd] (heure de fin, s'il tourne) ou [timerLeft] (en pause) ---

    /** Durée choisie sur les roues (gardée pour la fois suivante). */
    var timerSet: Long
        get() = sp.getLong("timer_set", 5 * 60_000L)
        set(v) { sp.edit().putLong("timer_set", v).apply() }

    /** Durée totale du minuteur en cours (pour la jauge ; +1 min l'allonge). */
    var timerTotal: Long
        get() = sp.getLong("timer_total", 5 * 60_000L)
        set(v) { sp.edit().putLong("timer_total", v).commit() }

    var timerEnd: Long
        get() = sp.getLong("timer_end", 0)
        set(v) { sp.edit().putLong("timer_end", v).commit() }

    var timerLeft: Long
        get() = sp.getLong("timer_left", 0)
        set(v) { sp.edit().putLong("timer_left", v).commit() }

    // --- Chronomètre : temps cumulé + départ (elapsedRealtime) s'il tourne ; temps cumulés à chaque tour ---

    var chronoStart: Long
        get() = sp.getLong("chrono_start", 0)
        set(v) { sp.edit().putLong("chrono_start", v).apply() }

    var chronoAccumulated: Long
        get() = sp.getLong("chrono_acc", 0)
        set(v) { sp.edit().putLong("chrono_acc", v).apply() }

    var laps: List<Long>
        get() = runCatching {
            val a = JSONArray(sp.getString("laps", "[]"))
            (0 until a.length()).map { a.getLong(it) }
        }.getOrDefault(emptyList())
        set(v) { sp.edit().putString("laps", JSONArray(v).toString()).apply() }

    /** Onglet Minuteur : chronomètre affiché plutôt que minuteur. */
    var showChrono: Boolean
        get() = sp.getBoolean("show_chrono", false)
        set(v) { sp.edit().putBoolean("show_chrono", v).apply() }
}

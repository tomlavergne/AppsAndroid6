package fr.carte.data

import android.content.Context
import fr.suite.core.ui.SuiteTheme
import fr.suite.core.ui.Theme
import fr.suite.core.ui.ThemeMode

class Prefs(ctx: Context) {
    private val app = ctx.applicationContext
    private val sp = app.getSharedPreferences("carte", Context.MODE_PRIVATE)

    val accent: String get() = SuiteTheme.accent(app)

    fun applyTheme() = Theme.apply(ThemeMode.entries.getOrElse(SuiteTheme.mode(app)) { ThemeMode.DARK })

    /** Carte vectorielle (MapLibre) ou classique (images, légère) ; classique par défaut sur les téléphones faibles. */
    var vectorMap: Boolean
        get() = if (sp.contains("vector")) sp.getBoolean("vector", false) else fr.suite.core.map.MapMode.vectorByDefault(app)
        set(v) = sp.edit().putBoolean("vector", v).apply()

    /** Dernière vue de la carte (France entière au premier lancement). Zoom en tuiles de 256 px. */
    var lat: Double
        get() = java.lang.Double.longBitsToDouble(sp.getLong("lat", java.lang.Double.doubleToLongBits(46.6)))
        set(v) = sp.edit().putLong("lat", java.lang.Double.doubleToLongBits(v)).apply()
    var lon: Double
        get() = java.lang.Double.longBitsToDouble(sp.getLong("lon", java.lang.Double.doubleToLongBits(2.4)))
        set(v) = sp.edit().putLong("lon", java.lang.Double.doubleToLongBits(v)).apply()
    var zoom: Double
        get() = sp.getFloat("zoom2", 5.6f).toDouble()
        set(v) = sp.edit().putFloat("zoom2", v.toFloat()).apply()

    var mode: Mode
        get() = Mode.of(sp.getString("mode", null))
        set(v) = sp.edit().putString("mode", v.name).apply()

    /** Serveurs (modifiables, pour passer à un serveur à soi). */
    var searchServer: String
        get() = sp.getString("search", null) ?: Online.PHOTON
        set(v) = sp.edit().putString("search", v.trim().ifEmpty { Online.PHOTON }).apply()
    var routeServer: String
        get() = sp.getString("route", null) ?: Online.OSRM
        set(v) = sp.edit().putString("route", v.trim().ifEmpty { Online.OSRM }).apply()

    /** Autorisation de position déjà demandée une fois au lancement. */
    var askedLocation: Boolean
        get() = sp.getBoolean("askedLocation", false)
        set(v) = sp.edit().putBoolean("askedLocation", v).apply()

    /** Pas encore centré sur la position (premier lancement). */
    var firstView: Boolean
        get() = sp.getBoolean("firstView", true)
        set(v) = sp.edit().putBoolean("firstView", v).apply()

    /** Trajet en cours (0 = aucun) et pause. */
    var recording: Long
        get() = sp.getLong("recording", 0)
        set(v) = sp.edit().putLong("recording", v).commit().let { }
    var paused: Boolean
        get() = sp.getBoolean("paused", false)
        set(v) = sp.edit().putBoolean("paused", v).commit().let { }
}

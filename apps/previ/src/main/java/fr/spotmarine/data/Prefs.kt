package fr.spotmarine.data

import android.content.Context
import fr.spotmarine.alerts.AlertRule
import org.json.JSONArray

class Prefs(context: Context) {
    private val app = context.applicationContext
    private val sp = context.applicationContext.getSharedPreferences("vigie", Context.MODE_PRIVATE)

    var favorites: List<Spot>
        get() {
            val raw = sp.getString("favorites", null) ?: return Spot.DEFAULTS
            return runCatching {
                val a = JSONArray(raw)
                (0 until a.length()).map { Spot.fromJson(a.getJSONObject(it)) }
            }.getOrDefault(Spot.DEFAULTS).ifEmpty { Spot.DEFAULTS }
        }
        set(v) {
            val a = JSONArray(); v.forEach { a.put(it.toJson()) }
            sp.edit().putString("favorites", a.toString()).apply()
        }

    var activeSpotId: String
        get() = sp.getString("active", null) ?: favorites.first().id
        set(v) = sp.edit().putString("active", v).apply()

    val activeSpot: Spot get() = favorites.firstOrNull { it.id == activeSpotId } ?: favorites.first()

    var model: String
        get() = sp.getString("model", Api.MODELS.first().id)!!
        set(v) = sp.edit().putString("model", v).apply()

    var mapLayer: Int
        get() = sp.getInt("map_layer", 0)
        set(v) = sp.edit().putInt("map_layer", v).apply()

    /** Dernière vue de la carte et dernière grille affichée. */
    var mapLat: Double
        get() = sp.getFloat("map_lat", 47.7f).toDouble()
        set(v) = sp.edit().putFloat("map_lat", v.toFloat()).apply()
    var mapLon: Double
        get() = sp.getFloat("map_lon", -3.7f).toDouble()
        set(v) = sp.edit().putFloat("map_lon", v.toFloat()).apply()
    var mapZoom: Double
        get() = sp.getFloat("map_zoom", 6.9f).toDouble()
        set(v) = sp.edit().putFloat("map_zoom", v.toFloat()).apply()
    /** Thème de la suite, réglé dans l'app Réglages. */
    val theme: fr.suite.core.ui.ThemeMode
        get() = fr.suite.core.ui.SuiteTheme.themeMode(app)

    /** Couleur d'accent de la suite, réglée dans l'app Réglages (clé de core.ui.Accent). */
    val accent: String
        get() = fr.suite.core.ui.SuiteTheme.accent(app)

    /** Unité d'affichage du vent. */
    var windUnit: fr.spotmarine.util.WindUnit
        get() = runCatching { fr.spotmarine.util.WindUnit.valueOf(sp.getString("wind_unit", "KTS")!!) }
            .getOrDefault(fr.spotmarine.util.WindUnit.KTS)
        set(v) = sp.edit().putString("wind_unit", v.name).apply()

    /** Pas du tableau des prévisions, en heures (1, 2 ou 3). */
    var forecastStep: Int
        get() = sp.getInt("forecast_step", 2).coerceIn(1, 3)
        set(v) = sp.edit().putInt("forecast_step", v).apply()

    /** N'afficher que 6 h – 22 h dans les prévisions. */
    var hideNight: Boolean
        get() = sp.getBoolean("hide_night", false)
        set(v) = sp.edit().putBoolean("hide_night", v).apply()

    /** En données mobiles, ne pas rafraîchir automatiquement : utiliser le cache tant qu'il existe. */
    var wifiOnly: Boolean
        get() = sp.getBoolean("wifi_only", false)
        set(v) = sp.edit().putBoolean("wifi_only", v).apply()

    /** Carte vectorielle MapLibre (true) ou raster osmdroid (false) ; raster par défaut sur les téléphones faibles. */
    var vectorMap: Boolean
        get() = if (sp.contains("vector_map")) sp.getBoolean("vector_map", true) else fr.suite.core.map.MapMode.vectorByDefault(app)
        set(v) = sp.edit().putBoolean("vector_map", v).apply()

    var lastGridKey: String?
        get() = sp.getString("map_grid", null)
        set(v) = sp.edit().putString("map_grid", v).apply()

    var rules: List<AlertRule>
        get() {
            val raw = sp.getString("rules", null) ?: return emptyList()
            return runCatching {
                val a = JSONArray(raw)
                (0 until a.length()).map { AlertRule.fromJson(a.getJSONObject(it)) }
            }.getOrDefault(emptyList())
        }
        set(v) {
            val a = JSONArray(); v.forEach { a.put(it.toJson()) }
            sp.edit().putString("rules", a.toString()).apply()
        }

    /** Début (epoch s) de la fenêtre déjà notifiée pour une règle, pour éviter les doublons. */
    fun notifiedWindow(ruleId: String): Long = sp.getLong("notified_$ruleId", 0)
    fun setNotifiedWindow(ruleId: String, start: Long) = sp.edit().putLong("notified_$ruleId", start).apply()

    /** Statut calculé (début de fenêtre en epoch s, 0 si aucune), utilisé pour le badge. */
    fun ruleStatus(ruleId: String): Long = sp.getLong("status_$ruleId", 0)
    fun setRuleStatus(ruleId: String, start: Long) = sp.edit().putLong("status_$ruleId", start).apply()
}

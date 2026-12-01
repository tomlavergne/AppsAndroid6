package fr.spotmarine.alerts

import fr.spotmarine.util.Units
import fr.spotmarine.util.Nav
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class TideReq(val label: String) { ANY("Marée indifférente"), LOW("Basse mer"), MID("Mi-marée"), HIGH("Pleine mer") }

data class AlertRule(
    val id: String = UUID.randomUUID().toString(),
    val spotId: String,
    val minWind: Int = 14,
    val maxWind: Int = 30,
    /** Secteurs autorisés 0..7 (N, NE, E, SE, S, SO, O, NO). */
    val dirs: Set<Int> = (0..7).toSet(),
    val tide: TideReq = TideReq.ANY,
    val weekendOnly: Boolean = false,
    val eveningOnly: Boolean = false,
    val minWave: Double = 0.0,
    val enabled: Boolean = true,
) {
    fun describe(): String {
        val parts = mutableListOf(Units.range(minWind.toDouble(), maxWind.toDouble()))
        parts += if (dirs.size == 8) "toutes directions" else dirs.sorted().joinToString(" ") { Nav.NAMES8[it] }
        if (tide != TideReq.ANY) parts += tide.label
        if (minWave > 0) parts += "houle ≥ ${minWave} m"
        if (weekendOnly) parts += "week-end"
        if (eveningOnly) parts += "soirée"
        return parts.joinToString(" · ")
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("spot", spotId).put("min", minWind).put("max", maxWind)
        .put("dirs", JSONArray(dirs.sorted())).put("tide", tide.name)
        .put("we", weekendOnly).put("eve", eveningOnly).put("wave", minWave).put("on", enabled)

    companion object {
        fun fromJson(o: JSONObject): AlertRule {
            val d = o.optJSONArray("dirs")
            return AlertRule(
                id = o.getString("id"), spotId = o.getString("spot"),
                minWind = o.optInt("min", 14), maxWind = o.optInt("max", 30),
                dirs = if (d == null) (0..7).toSet() else (0 until d.length()).map { d.getInt(it) }.toSet(),
                tide = runCatching { TideReq.valueOf(o.optString("tide")) }.getOrDefault(TideReq.ANY),
                weekendOnly = o.optBoolean("we"), eveningOnly = o.optBoolean("eve"),
                minWave = o.optDouble("wave", 0.0), enabled = o.optBoolean("on", true),
            )
        }
    }
}

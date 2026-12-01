package fr.spotmarine.data

import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.sin

/**
 * @param facing cap (degrés) vers lequel la plage fait face, c'est-à-dire la direction du large.
 *               Un vent qui VIENT de cette direction est onshore.
 */
data class Spot(
    val id: String,
    val name: String,
    val area: String,
    val lat: Double,
    val lon: Double,
    val facing: Int,
    /** Port de marée imposé (id de port), "model" pour le modèle Open-Meteo, null = automatique. */
    val tidePort: String? = null,
) {
    /** Point décalé vers le large, pour interroger le modèle de houle / marée (maille marine). */
    fun offshore(km: Double = 3.0): Pair<Double, Double> {
        val r = Math.toRadians(facing.toDouble())
        val dLat = km * cos(r) / 111.0
        val dLon = km * sin(r) / (111.0 * cos(Math.toRadians(lat)))
        return lat + dLat to lon + dLon
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("area", area)
        .put("lat", lat).put("lon", lon).put("facing", facing)
        .put("port", tidePort ?: JSONObject.NULL)

    companion object {
        fun fromJson(o: JSONObject) = Spot(
            o.getString("id"), o.getString("name"), o.optString("area"),
            o.getDouble("lat"), o.getDouble("lon"), o.getInt("facing"),
            if (o.isNull("port")) null else o.optString("port").ifEmpty { null },
        )

        val DEFAULTS = listOf(
            Spot("torche", "Plage de la Torche", "29S", 47.8380, -4.3540, 260),
            Spot("goulien", "Crozon - Goulien", "29N", 48.2280, -4.5520, 265),
            Spot("ste_barbe", "Quiberon - Sainte-Barbe", "56", 47.5950, -3.1560, 235),
            Spot("gwendrez", "Gwendrez - Plouhinec", "29S", 48.0050, -4.5050, 190),
            Spot("guidel", "Guidel - Plages", "56", 47.7680, -3.5230, 215),
        )
    }
}

package fr.spotmarine.util

import kotlin.math.abs
import kotlin.math.roundToInt

enum class WindRelation(val label: String) {
    OFFSHORE("Offshore"), SIDE_OFF("Side-offshore"), SIDE("Side-shore"),
    SIDE_ON("Side-onshore"), ONSHORE("Onshore"),
}

object Nav {
    private val NAMES16 = arrayOf(
        "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
        "S", "SSO", "SO", "OSO", "O", "ONO", "NO", "NNO",
    )
    val NAMES8 = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")

    fun norm(deg: Double): Double = ((deg % 360) + 360) % 360

    fun cardinal(deg: Double): String =
        if (deg.isNaN()) "—" else NAMES16[((norm(deg) / 22.5).roundToInt()) % 16]

    /** Secteur 0..7 (N, NE, E, …) d'une direction. */
    fun sector8(deg: Double): Int = ((norm(deg) / 45.0).roundToInt()) % 8

    /** Écart angulaire absolu, 0..180. */
    fun diff(a: Double, b: Double): Double {
        val d = abs(norm(a) - norm(b))
        return if (d > 180) 360 - d else d
    }

    /** Relation du vent (direction d'où il VIENT) avec une plage orientée vers [facing]. */
    fun relation(windFrom: Double, facing: Int): WindRelation {
        val d = diff(windFrom, facing.toDouble())
        return when {
            d < 30 -> WindRelation.ONSHORE
            d < 67.5 -> WindRelation.SIDE_ON
            d <= 112.5 -> WindRelation.SIDE
            d <= 150 -> WindRelation.SIDE_OFF
            else -> WindRelation.OFFSHORE
        }
    }

    /** Qualité du plan d'eau (vision surf) à partir du vent local. */
    fun seaState(wind: Double, gust: Double, rel: WindRelation): String = when {
        wind.isNaN() -> "—"
        wind < 6 -> "Glassy"
        (rel == WindRelation.OFFSHORE || rel == WindRelation.SIDE_OFF) && wind < 18 -> "Propre"
        wind < 12 -> "Correct"
        wind < 22 && (gust.isNaN() || gust < wind * 1.5) -> "Agité"
        else -> "Haché"
    }

    /** Échelle de Beaufort à partir de nœuds. */
    fun beaufort(kts: Double): Int {
        val limits = doubleArrayOf(1.0, 4.0, 7.0, 11.0, 17.0, 22.0, 28.0, 34.0, 41.0, 48.0, 56.0, 64.0)
        return limits.indexOfFirst { kts < it }.let { if (it < 0) 12 else it }
    }
}

package fr.spotmarine.util

import kotlin.math.roundToInt

enum class WindUnit(val label: String) { KTS("kts"), KMH("km/h"), MS("m/s"), BFT("Bft") }

/**
 * Unité d'affichage du vent. Toutes les données restent en nœuds (échelles de couleur, seuils, alertes) :
 * seule la conversion à l'affichage change. Initialisé au démarrage depuis les préférences.
 */
object Units {
    @Volatile var wind = WindUnit.KTS

    fun value(kts: Double): Double = when (wind) {
        WindUnit.KTS -> kts
        WindUnit.KMH -> kts * 1.852
        WindUnit.MS -> kts * 0.514444
        WindUnit.BFT -> Nav.beaufort(kts).toDouble()
    }

    /** Nombre seul, pour les pastilles et le cadran. */
    fun n(kts: Double): String = if (kts.isNaN()) "—" else value(kts).roundToInt().toString()

    /** Valeur avec unité : « 17 kts », « 31 km/h », « 9 m/s », « F5 ». */
    fun w(kts: Double): String = when {
        kts.isNaN() -> "—"
        wind == WindUnit.BFT -> "F${Nav.beaufort(kts)}"
        else -> "${n(kts)} ${wind.label}"
    }

    /** Plage : « 14–30 kts », « F4–F7 ». */
    fun range(a: Double, b: Double): String =
        if (wind == WindUnit.BFT) "F${Nav.beaufort(a)}–F${Nav.beaufort(b)}" else "${n(a)}–${n(b)} ${wind.label}"
}

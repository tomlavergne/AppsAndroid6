package fr.spotmarine.data

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Grille régulière de points demandée à Open-Meteo pour la zone visible de la carte.
 * Le pas dépend du zoom ; l'origine est alignée sur un multiple du pas, si bien que deux vues
 * proches produisent la même grille (même clé de cache, pas de nouveau téléchargement).
 */
class GridSpec(val step: Double, val lat0: Double, val lon0: Double, val rows: Int, val cols: Int) {
    val lats: DoubleArray get() = DoubleArray(rows) { lat0 + it * step }
    val lons: DoubleArray get() = DoubleArray(cols) { lon0 + it * step }
    val latMax get() = lat0 + (rows - 1) * step
    val lonMax get() = lon0 + (cols - 1) * step

    val key: String get() = String.format(Locale.US, "grid_%.2f_%.2f_%.2f_%dx%d", step, lat0, lon0, rows, cols)

    /** Vrai si cette grille, au même pas, couvre entièrement la vue [n, s, e, w]. */
    fun covers(other: GridSpec, n: Double, s: Double, e: Double, w: Double): Boolean =
        abs(step - other.step) < 1e-6 && lat0 <= s + 1e-6 && latMax >= n - 1e-6 && lon0 <= w + 1e-6 && lonMax >= e - 1e-6

    fun encode(): String = String.format(Locale.US, "%.4f,%.4f,%.4f,%d,%d", step, lat0, lon0, rows, cols)

    companion object {
        private val STEPS = doubleArrayOf(0.1, 0.15, 0.2, 0.3, 0.4, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0, 6.0)
        private const val MAX_POINTS = 120
        private const val CELLS_ACROSS = 7.0
        private const val MARGIN = 0.3

        fun decode(s: String): GridSpec? = runCatching {
            val p = s.split(",")
            GridSpec(p[0].toDouble(), p[1].toDouble(), p[2].toDouble(), p[3].toInt(), p[4].toInt())
        }.getOrNull()

        fun fromGrid(g: Grid): GridSpec {
            val step = if (g.lats.size > 1) g.lats[1] - g.lats[0] else 1.0
            return GridSpec(step, g.lats.first(), g.lons.first(), g.rows, g.cols)
        }

        /** Grille couvrant la vue (nord, sud, est, ouest) avec une marge de 30 %. */
        fun forView(n: Double, s: Double, e: Double, w: Double): GridSpec {
            val latSpan = (n - s).coerceAtLeast(0.05)
            val lonSpan = (e - w).coerceAtLeast(0.05)
            val target = maxOf(latSpan, lonSpan) / CELLS_ACROSS
            var idx = STEPS.indexOfFirst { it >= target }.let { if (it < 0) STEPS.size - 1 else it }
            while (true) {
                val step = STEPS[idx]
                val la0 = (floor((s - latSpan * MARGIN) / step) * step).coerceAtLeast(-80.0)
                val la1 = (ceil((n + latSpan * MARGIN) / step) * step).coerceAtMost(80.0)
                val lo0 = (floor((w - lonSpan * MARGIN) / step) * step).coerceAtLeast(-180.0)
                val lo1 = (ceil((e + lonSpan * MARGIN) / step) * step).coerceAtMost(180.0)
                val rows = ((la1 - la0) / step).roundToInt() + 1
                val cols = ((lo1 - lo0) / step).roundToInt() + 1
                if (rows * cols <= MAX_POINTS || idx == STEPS.size - 1) {
                    return GridSpec(step, round4(la0), round4(lo0), maxOf(rows, 2), maxOf(cols, 2))
                }
                idx++
            }
        }

        private fun round4(v: Double) = (v * 10000).roundToInt() / 10000.0
    }
}

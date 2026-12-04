package fr.carte.data

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Guidage le long d'un itinéraire : où en est-on sur le tracé, prochaine consigne et sa distance,
 * reste à parcourir, écart au tracé. Kotlin pur, testé ; l'écran s'occupe du GPS et de l'affichage.
 */
class Guide(val route: Route) {
    private val pts = route.line
    /** Longueur du tracé jusqu'à chaque point (m). */
    private val cum = DoubleArray(pts.size)
    /** Passage des longueurs du tracé à celles du serveur (les consignes sont repérées avec ces dernières). */
    private val scale: Double
    /** Fin de chaque tronçon, cumulée (m). */
    private val legEnds: List<Double>
    private var seg = 0

    init {
        for (i in 1 until pts.size) cum[i] = cum[i - 1] + Geo.distance(pts[i - 1][1], pts[i - 1][0], pts[i][1], pts[i][0])
        val len = cum.lastOrNull() ?: 0.0
        scale = if (len > 0 && route.distance > 0) route.distance / len else 1.0
        legEnds = route.legs.runningReduce { a, b -> a + b }
    }

    /**
     * [along] : distance parcourue sur le trajet ; [off] : écart au tracé ; [next] : prochaine consigne, à
     * [toNext] mètres ; [legsDone] : étapes intermédiaires atteintes ; [arrived] : arrivée atteinte.
     */
    data class State(
        val along: Double, val off: Double, val next: Step?, val toNext: Double,
        val remaining: Double, val remainingSeconds: Double, val legsDone: Int, val arrived: Boolean,
    )

    fun update(lat: Double, lon: Double): State {
        if (pts.size < 2) {
            val d = pts.firstOrNull()?.let { Geo.distance(lat, lon, it[1], it[0]) } ?: 0.0
            return State(0.0, d, null, 0.0, 0.0, 0.0, 0, true)
        }
        // Mètres autour de la position (assez précis sur quelques kilomètres).
        val kx = cos(Math.toRadians(lat)) * 111_320.0
        val ky = 110_540.0
        var best = Double.MAX_VALUE
        var bestSeg = seg
        var bestT = 0.0
        // On cherche un peu en arrière et pas trop loin devant : un trajet qui repasse au même
        // endroit (aller-retour) ne doit pas faire sauter le guidage à la fin.
        val limit = cum[seg] + LOOKAHEAD
        for (i in max(0, seg - 3) until pts.size - 1) {
            if (cum[i] > limit) break
            val ax = (pts[i][0] - lon) * kx; val ay = (pts[i][1] - lat) * ky
            val dx = (pts[i + 1][0] - lon) * kx - ax; val dy = (pts[i + 1][1] - lat) * ky - ay
            val l2 = dx * dx + dy * dy
            val t = if (l2 == 0.0) 0.0 else ((-ax * dx - ay * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(ax + t * dx, ay + t * dy)
            if (d < best - 0.5) { best = d; bestSeg = i; bestT = t }
        }
        seg = bestSeg
        val along = (cum[seg] + bestT * (cum[seg + 1] - cum[seg])) * scale
        val remaining = max(0.0, route.distance - along)
        val next = route.steps.firstOrNull { it.at > along + PASSED }
        val toNext = max(0.0, (next?.at ?: route.distance) - along)
        val legsDone = legEnds.dropLast(1).count { it <= along + REACHED }
        val seconds = if (route.distance > 0) route.duration * remaining / route.distance else 0.0
        return State(along, best, next, toNext, remaining, seconds, legsDone, remaining <= REACHED)
    }

    companion object {
        private const val LOOKAHEAD = 2_000.0
        /** Une consigne dépassée de quelques mètres laisse place à la suivante. */
        private const val PASSED = 3.0
        /** Une étape (ou l'arrivée) est atteinte à cette distance. */
        const val REACHED = 25.0

        /** Hors du tracé : au-delà de quelques dizaines de mètres, plus large si le GPS est imprécis. */
        fun isOff(off: Double, accuracy: Float, mode: Mode): Boolean {
            val base = if (mode == Mode.CAR) 50.0 else 35.0
            return off > min(150.0, max(base, accuracy.toDouble()))
        }

        /** Distance jusqu'à la prochaine consigne, arrondie pour être lue d'un coup d'œil. */
        fun distance(m: Double): String = when {
            m < 1_000 -> "${(m / 10).toInt() * 10} m"
            else -> Geo.km(m)
        }
    }
}

package fr.spotmarine.util

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@Suppress("EnumEntryName")
internal enum class Nodal { none, M2, O1, K1, K2, M3, M2_P2, M2_P3, M2_P4, M2K2 }

/** Composante harmonique : nombres de Doodson (τ, s, h, p, N', p1), phase fixe, correction nodale, amplitude H (m), situation g (°). */
internal class C(
    val name: String, val d1: Int, val d2: Int, val d3: Int, val d4: Int, val d5: Int, val d6: Int,
    val phase: Double, val nodal: Nodal, val amp: Double, val g: Double,
)

/**
 * Prédiction harmonique de la marée à Brest (port de référence français), en mètres au-dessus
 * du zéro hydrographique. Formules identiques à celles de l'analyse (astro.py).
 */
object TideHarmonics {
    private const val RAD = PI / 180.0
    private val SEMI = setOf("2N2", "MU2", "N2", "NU2", "M2", "L2", "T2", "S2", "K2")

    private class Astro(val tau: Double, val s: Double, val h: Double, val p: Double, val np: Double, val p1: Double, val n: Double)

    private fun astro(t: Long): Astro {
        val days = t / 86400.0 - 10957.5
        val tc = days / 36525.0
        val s = 218.3164477 + 481267.88123421 * tc
        val h = 280.46646 + 36000.76983 * tc
        val p = 83.3532465 + 4069.0137287 * tc
        val n = 125.04452 - 1934.136261 * tc
        val p1 = 282.93768 + 1.71946 * tc
        val ut = Math.floorMod(t, 86400L) / 3600.0
        return Astro(15.0 * ut + 180.0 + h - s, s, h, p, -n, p1, n)
    }

    /** (f, u en degrés) */
    private fun nodal(k: Nodal, nDeg: Double): Pair<Double, Double> {
        val n = nDeg * RAD
        val fm = 1.0004 - 0.0373 * cos(n) + 0.0002 * cos(2 * n)
        val um = -2.14 * sin(n)
        return when (k) {
            Nodal.none -> 1.0 to 0.0
            Nodal.M2 -> fm to um
            Nodal.O1 -> (1.0089 + 0.1871 * cos(n) - 0.0147 * cos(2 * n) + 0.0014 * cos(3 * n)) to
                (10.80 * sin(n) - 1.34 * sin(2 * n) + 0.19 * sin(3 * n))
            Nodal.K1 -> (1.0060 + 0.1150 * cos(n) - 0.0088 * cos(2 * n) + 0.0006 * cos(3 * n)) to
                (-8.86 * sin(n) + 0.68 * sin(2 * n) - 0.07 * sin(3 * n))
            Nodal.K2 -> (1.0241 + 0.2863 * cos(n) + 0.0083 * cos(2 * n) - 0.0015 * cos(3 * n)) to
                (-17.74 * sin(n) + 0.68 * sin(2 * n) - 0.04 * sin(3 * n))
            Nodal.M3 -> fm.pow(1.5) to 1.5 * um
            Nodal.M2_P2 -> fm * fm to 2 * um
            Nodal.M2_P3 -> fm.pow(3) to 3 * um
            Nodal.M2_P4 -> fm.pow(4) to 4 * um
            Nodal.M2K2 -> nodal(Nodal.K2, nDeg).let { (fk, uk) -> fm * fk to um + uk }
        }
    }

    private fun argument(c: C, a: Astro) =
        c.d1 * a.tau + c.d2 * a.s + c.d3 * a.h + c.d4 * a.p + c.d5 * a.np + c.d6 * a.p1 + c.phase

    /** Hauteur d'eau à Brest (m, zéro hydrographique) à l'instant t (epoch s). */
    fun brest(t: Long): Double {
        val a = astro(t)
        var sum = TideData.Z0
        for (c in TideData.CONSTITUENTS) {
            val (f, u) = nodal(c.nodal, a.n)
            sum += f * c.amp * cos((argument(c, a) + u - c.g) * RAD)
        }
        return sum
    }

    /**
     * Coefficient de marée (convention SHOM : 100 = vives-eaux moyennes, U = 3,05 m) pour une pleine mer à t.
     * Amplitude de l'enveloppe semi-diurne, évaluée 2 h après la PM (calage sur les coefficients officiels).
     */
    fun coefficient(tHighWater: Long): Int {
        val t = tHighWater + 2 * 3600
        val a = astro(t)
        val m2 = TideData.CONSTITUENTS.first { it.name == "M2" }
        val vm = argument(m2, a)
        var re = 0.0; var im = 0.0
        for (c in TideData.CONSTITUENTS) {
            if (c.name !in SEMI) continue
            val (f, u) = nodal(c.nodal, a.n)
            val ph = (argument(c, a) + u - c.g - vm) * RAD
            re += f * c.amp * cos(ph); im += f * c.amp * sin(ph)
        }
        return (100 * hypot(re, im) / 3.05).roundToInt()
    }

    /** Pleines et basses mers de Brest entre [from] et [to], affinées par interpolation parabolique. */
    fun brestExtrema(from: Long, to: Long, step: Long = 600): List<TideEvent> {
        val n = ((to - from) / step).toInt() + 1
        val h = DoubleArray(n) { brest(from + it * step) }
        val out = ArrayList<TideEvent>()
        for (i in 1 until n - 1) {
            val a = h[i - 1]; val b = h[i]; val c = h[i + 1]
            val high = b > a && b >= c
            if (!high && !(b < a && b <= c)) continue
            val curv = (a - 2 * b + c) / 2; val sl = (c - a) / 2
            val off = if (curv != 0.0) (-sl / (2 * curv)).coerceIn(-1.0, 1.0) else 0.0
            out += TideEvent(from + i * step + (off * step).toLong(), if (curv != 0.0) b - sl * sl / (4 * curv) else b, high)
        }
        return out
    }
}

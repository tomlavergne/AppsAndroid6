package fr.spotmarine.util

import kotlin.math.abs
import kotlin.math.roundToInt

data class TideEvent(val time: Long, val height: Double, val high: Boolean)

/**
 * Exploitation de la hauteur d'eau modélisée (sea_level_height_msl, pas horaire).
 * Les extrema sont affinés par interpolation parabolique.
 */
object Tide {
    fun extrema(time: LongArray, h: DoubleArray): List<TideEvent> {
        val out = ArrayList<TideEvent>()
        for (i in 1 until h.size - 1) {
            val a = h[i - 1]; val b = h[i]; val c = h[i + 1]
            if (a.isNaN() || b.isNaN() || c.isNaN()) continue
            val isMax = b > a && b >= c
            val isMin = b < a && b <= c
            if (!isMax && !isMin) continue
            val curv = (a - 2 * b + c) / 2
            val slope = (c - a) / 2
            var off = if (curv != 0.0) -slope / (2 * curv) else 0.0
            off = off.coerceIn(-1.0, 1.0)
            val step = (time[i + 1] - time[i - 1]) / 2.0
            val height = if (curv != 0.0) b - slope * slope / (4 * curv) else b
            val ev = TideEvent(time[i] + (off * step).toLong(), height, isMax)
            // Évite deux extrema de même type consécutifs (bruit / plateau)
            val last = out.lastOrNull()
            if (last != null && last.high == ev.high) {
                if ((ev.high && ev.height > last.height) || (!ev.high && ev.height < last.height)) out[out.size - 1] = ev
            } else out += ev
        }
        return out
    }

    /** Hauteur interpolée linéairement à l'instant t. */
    fun heightAt(time: LongArray, h: DoubleArray, t: Long): Double {
        if (time.isEmpty()) return Double.NaN
        if (t <= time.first()) return h.first()
        for (i in 1 until time.size) {
            if (t <= time[i]) {
                val f = (t - time[i - 1]).toDouble() / (time[i] - time[i - 1])
                return h[i - 1] + (h[i] - h[i - 1]) * f
            }
        }
        return h.last()
    }

    fun rising(events: List<TideEvent>, t: Long): Boolean? =
        events.firstOrNull { it.time > t }?.high

    /** Position dans le cycle : 0 = basse mer, 1 = pleine mer. */
    fun fraction(events: List<TideEvent>, time: LongArray, h: DoubleArray, t: Long): Double? {
        val prev = events.lastOrNull { it.time <= t } ?: return null
        val next = events.firstOrNull { it.time > t } ?: return null
        val lo = minOf(prev.height, next.height)
        val hi = maxOf(prev.height, next.height)
        if (hi - lo < 0.05) return null
        return ((heightAt(time, h, t) - lo) / (hi - lo)).coerceIn(0.0, 1.0)
    }

    /** Plus grand marnage (PM - BM consécutives) dont le premier extremum est dans [from, to). */
    fun range(events: List<TideEvent>, from: Long, to: Long): Double? {
        var best: Double? = null
        for (i in 0 until events.size - 1) {
            if (events[i].time < from || events[i].time >= to) continue
            val r = abs(events[i].height - events[i + 1].height)
            if (best == null || r > best) best = r
        }
        return best
    }

    /**
     * Coefficient approximatif : le marnage du jour est placé linéairement entre le plus petit
     * et le plus grand marnage de la série (≈ un cycle vives-eaux/mortes-eaux sur 15 jours),
     * ramenés à 35 et 105, les bornes habituelles d'un cycle.
     */
    fun coefficient(events: List<TideEvent>, dayStart: Long, dayEnd: Long): Int? {
        val r = range(events, dayStart, dayEnd) ?: return null
        val all = (0 until events.size - 1).map { abs(events[it].height - events[it + 1].height) }
        if (all.size < 20) return null
        val mn = all.min(); val mx = all.max()
        if (mx - mn < 0.1) return null
        return (35 + (r - mn) / (mx - mn) * 70).roundToInt().coerceIn(20, 120)
    }
}

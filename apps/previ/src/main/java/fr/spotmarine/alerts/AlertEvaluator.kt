package fr.spotmarine.alerts

import fr.spotmarine.util.Units
import fr.spotmarine.data.Forecast
import fr.spotmarine.data.Marine
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.Nav
import fr.spotmarine.util.Tide
import fr.spotmarine.util.TideSeries

class Window(val start: Long, val end: Long, val avgWind: Double, val maxGust: Double) {
    fun describe(nowSec: Long): String {
        val today = Fmt.dayStart(nowSec)
        val day = when (Fmt.dayStart(start)) {
            today -> "aujourd'hui"
            Fmt.dayStart(nowSec, 1) -> "demain"
            else -> Fmt.dayShort(start).lowercase()
        }
        val from = if (start <= nowSec) "en cours" else "$day dès ${Fmt.hm(start)}"
        return "Fenêtre ouverte $from → ${Fmt.hm(end)} · ${Units.w(avgWind)} (raf. ${Units.w(maxGust)})"
    }
}

object AlertEvaluator {
    private const val HORIZON = 48 * 3600L
    private const val MIN_HOURS = 2

    /** Première fenêtre d'au moins 2 h consécutives qui satisfait la règle dans les 48 h. */
    fun firstWindow(
        rule: AlertRule, fc: Forecast, marine: Marine?, tide: TideSeries? = null, nowSec: Long = Fmt.nowSec(),
    ): Window? {
        var runStart = -1
        var count = 0
        for (i in fc.time.indices) {
            val t = fc.time[i]
            if (t < nowSec - 3600 || t > nowSec + HORIZON) { count = 0; continue }
            if (matches(rule, fc, i, marine, tide)) {
                if (count == 0) runStart = i
                count++
            } else {
                if (count >= MIN_HOURS) return window(fc, runStart, i - 1)
                count = 0
            }
        }
        return if (count >= MIN_HOURS) window(fc, runStart, runStart + count - 1) else null
    }

    private fun window(fc: Forecast, a: Int, b: Int): Window {
        var sum = 0.0; var gust = 0.0
        for (k in a..b) { sum += fc.wind[k]; if (!fc.gust[k].isNaN()) gust = maxOf(gust, fc.gust[k]) }
        return Window(fc.time[a], fc.time[b] + 3600, sum / (b - a + 1), gust)
    }

    fun matches(rule: AlertRule, fc: Forecast, i: Int, marine: Marine?, tide: TideSeries?): Boolean {
        val t = fc.time[i]
        val hour = Fmt.hourOfDay(t)
        if (rule.eveningOnly) { if (hour !in 17..20) return false } else if (hour !in 8..20) return false
        if (rule.weekendOnly && !Fmt.isWeekend(t)) return false
        val w = fc.wind[i]
        if (w.isNaN() || w < rule.minWind || w > rule.maxWind) return false
        val d = fc.dir[i]
        if (d.isNaN() || Nav.sector8(d) !in rule.dirs) return false
        if (rule.minWave > 0) {
            val m = marine ?: return false
            val j = indexOf(m.time, t) ?: return false
            if (m.waveH[j].isNaN() || m.waveH[j] < rule.minWave) return false
        }
        if (rule.tide != TideReq.ANY) {
            val ts = tide ?: return false
            val f = Tide.fraction(ts.events, ts.time, ts.h, t) ?: return false
            val ok = when (rule.tide) {
                TideReq.LOW -> f < 0.33
                TideReq.MID -> f in 0.25..0.75
                TideReq.HIGH -> f > 0.67
                TideReq.ANY -> true
            }
            if (!ok) return false
        }
        return true
    }

    private fun indexOf(time: LongArray, t: Long): Int? {
        for (j in time.indices) if (kotlin.math.abs(time[j] - t) < 1800) return j
        return null
    }
}

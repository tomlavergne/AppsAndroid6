package fr.spotmarine

import fr.spotmarine.alerts.AlertEvaluator
import fr.spotmarine.alerts.AlertRule
import fr.spotmarine.data.Forecast
import fr.spotmarine.util.Fmt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AlertEvaluatorTest {
    private fun forecast(start: Long, wind: (Int) -> Double, dir: Double): Forecast {
        val n = 72
        val t = LongArray(n) { start + it * 3600L }
        fun arr(v: (Int) -> Double) = DoubleArray(n) { v(it) }
        return Forecast(
            t, arr(wind), arr { wind(it) * 1.3 }, arr { dir }, arr { 15.0 }, arr { 13.0 },
            arr { 1015.0 }, arr { 1.0 }, arr { 0.0 }, arr { 2.0 }, arr { 1.0 }, null,
        )
    }

    @Test fun findsDaytimeWindowWithMatchingDirection() {
        val day = Fmt.dayStart(Fmt.nowSec(), 1) // demain 00h
        val fc = forecast(day, { h -> if (h in 13..16) 20.0 else 8.0 }, 250.0)
        val rule = AlertRule(spotId = "x", minWind = 15, maxWind = 30, dirs = setOf(6, 5))
        val w = AlertEvaluator.firstWindow(rule, fc, null, nowSec = day)
        assertNotNull(w)
        assertEquals(day + 13 * 3600, w!!.start)
        assertEquals(day + 17 * 3600, w.end)
    }

    @Test fun rejectsWrongDirectionAndNight() {
        val day = Fmt.dayStart(Fmt.nowSec(), 1)
        val fc = forecast(day, { 20.0 }, 90.0)
        assertNull(AlertEvaluator.firstWindow(AlertRule(spotId = "x", dirs = setOf(6)), fc, null, nowSec = day))
        val night = forecast(day, { h -> if (h in 0..5) 20.0 else 5.0 }, 270.0)
        assertNull(AlertEvaluator.firstWindow(AlertRule(spotId = "x"), night, null, nowSec = day))
    }
}

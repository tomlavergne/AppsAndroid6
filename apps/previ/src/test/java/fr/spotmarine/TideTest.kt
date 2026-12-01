package fr.spotmarine

import fr.spotmarine.util.Tide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

class TideTest {
    private val period = 12.42 * 3600 // marée semi-diurne

    /** 15 jours de marée synthétique, amplitude modulée (vives-eaux / mortes-eaux). */
    private fun series(): Pair<LongArray, DoubleArray> {
        val n = 15 * 24
        val t = LongArray(n) { it * 3600L }
        val h = DoubleArray(n) {
            val s = t[it].toDouble()
            val amp = 2.0 + 0.8 * cos(2 * PI * s / (14.77 * 86400))
            amp * cos(2 * PI * s / period)
        }
        return t to h
    }

    @Test fun extremaAlternateAndAreAccurate() {
        val (t, h) = series()
        val ev = Tide.extrema(t, h)
        assertTrue(ev.size in 55..60)
        for (i in 1 until ev.size) assertTrue(ev[i].high != ev[i - 1].high)
        // La première pleine mer théorique est à t = 1 période ; tolérance 15 min.
        val firstHigh = ev.first { it.high && it.time > 6 * 3600 }
        assertTrue(abs(firstHigh.time - period) < 15 * 60)
    }

    @Test fun risingAndFraction() {
        val (t, h) = series()
        val ev = Tide.extrema(t, h)
        val quarter = (period * 0.75).toLong() // entre basse mer (0.5) et pleine mer (1.0)
        assertEquals(true, Tide.rising(ev, quarter))
        assertEquals(false, Tide.rising(ev, (period * 1.25).toLong()))
        val f = Tide.fraction(ev, t, h, quarter)
        assertNotNull(f)
        assertTrue(f!! in 0.35..0.65)
    }

    @Test fun coefficientIsHigherAtSpringTide() {
        val (t, h) = series()
        val ev = Tide.extrema(t, h)
        val spring = Tide.coefficient(ev, 0, 86400)!!
        val neap = Tide.coefficient(ev, (7 * 86400).toLong(), (8 * 86400).toLong())!!
        assertTrue("spring=$spring neap=$neap", spring > 90 && neap < 50)
        assertFalse(spring > 120)
    }
}

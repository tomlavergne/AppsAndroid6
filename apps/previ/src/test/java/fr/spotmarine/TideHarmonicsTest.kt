package fr.spotmarine

import fr.spotmarine.data.Spot
import fr.spotmarine.util.TideHarmonics
import fr.spotmarine.util.Tides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Comparaison avec les annuaires SHOM (maree.info) du 30/11 au 06/12/2026 : [heure epoch, hauteur cm, PM=1]. */
class TideHarmonicsTest {
    private val penmarch = arrayOf(
        longArrayOf(1796002500, 154, 0),
        longArrayOf(1796024700, 466, 1),
        longArrayOf(1796047980, 154, 0),
        longArrayOf(1796070300, 421, 1),
        longArrayOf(1796092740, 175, 0),
        longArrayOf(1796115120, 445, 1),
        longArrayOf(1796138460, 173, 0),
        longArrayOf(1796161080, 409, 1),
        longArrayOf(1796183340, 187, 0),
        longArrayOf(1796205960, 433, 1),
        longArrayOf(1796229060, 182, 0),
        longArrayOf(1796251800, 409, 1),
        longArrayOf(1796273940, 189, 0),
        longArrayOf(1796296560, 431, 1),
        longArrayOf(1796319360, 181, 0),
        longArrayOf(1796341980, 419, 1),
        longArrayOf(1796364180, 182, 0),
        longArrayOf(1796386560, 437, 1),
        longArrayOf(1796409120, 174, 0),
        longArrayOf(1796431560, 433, 1),
        longArrayOf(1796453940, 172, 0),
        longArrayOf(1796476020, 446, 1),
        longArrayOf(1796498460, 166, 0),
        longArrayOf(1796520720, 448, 1),
        longArrayOf(1796543280, 161, 0),
        longArrayOf(1796565060, 455, 1),
        longArrayOf(1796587440, 157, 0),
    )
    private val audierne = arrayOf(
        longArrayOf(1796002620, 154, 0),
        longArrayOf(1796024460, 471, 1),
        longArrayOf(1796048400, 148, 0),
        longArrayOf(1796070360, 432, 1),
        longArrayOf(1796092740, 172, 0),
        longArrayOf(1796114760, 450, 1),
        longArrayOf(1796138700, 164, 0),
        longArrayOf(1796160900, 419, 1),
        longArrayOf(1796183160, 182, 0),
        longArrayOf(1796205360, 436, 1),
        longArrayOf(1796229240, 172, 0),
        longArrayOf(1796251500, 417, 1),
        longArrayOf(1796273640, 184, 0),
        longArrayOf(1796295960, 434, 1),
        longArrayOf(1796319600, 172, 0),
        longArrayOf(1796341740, 426, 1),
        longArrayOf(1796363940, 178, 0),
        longArrayOf(1796386200, 440, 1),
        longArrayOf(1796409540, 167, 0),
        longArrayOf(1796431380, 441, 1),
        longArrayOf(1796453820, 169, 0),
        longArrayOf(1796475840, 450, 1),
        longArrayOf(1796499000, 159, 0),
        longArrayOf(1796520540, 457, 1),
        longArrayOf(1796543280, 160, 0),
        longArrayOf(1796565000, 460, 1),
        longArrayOf(1796587980, 152, 0),
    )

    private fun check(spot: Spot, ref: Array<LongArray>, maxMin: Int, maxCm: Int) {
        val ts = Tides.forSpot(spot, null, ref.first()[0] - 3600, ref.last()[0] + 3600)!!
        var worstT = 0L
        var worstH = 0.0
        for (r in ref) {
            val e = ts.events.filter { (if (it.high) 1L else 0L) == r[2] }.minBy { abs(it.time - r[0]) }
            worstT = maxOf(worstT, abs(e.time - r[0]) / 60)
            worstH = maxOf(worstH, abs(e.height * 100 - r[1]))
        }
        println("${spot.name} : écart max ${worstT} min, ${worstH.toInt()} cm")
        assertTrue("écart horaire max $worstT min", worstT <= maxMin)
        assertTrue("écart hauteur max $worstH cm", worstH <= maxCm)
    }

    @Test fun laTorcheMatchesPenmarch() = check(Spot.DEFAULTS[0], penmarch, 15, 20)

    @Test fun gwendrezMatchesAudierne() = check(Spot.DEFAULTS[3], audierne, 10, 15)

    @Test fun portSelection() {
        assertEquals("88", Tides.portFor(Spot.DEFAULTS[0])!!.id) // La Torche -> Penmarc'h
        assertEquals("83", Tides.portFor(Spot.DEFAULTS[1])!!.id) // Goulien -> Camaret
        assertEquals(null, Tides.portFor(Spot("x", "La Rochelle", "", 46.16, -1.15, 270)))
    }

    @Test fun coefficientMatchesShom() {
        // PM de Brest : 30/11 09h06 -> 66 ; 03/12 12h30 -> 53
        assertEquals(66.0, TideHarmonics.coefficient(1796025960).toDouble(), 2.0)
        assertEquals(53.0, TideHarmonics.coefficient(1796297400).toDouble(), 2.0)
    }
}

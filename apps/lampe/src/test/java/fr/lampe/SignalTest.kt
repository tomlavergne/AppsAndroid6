package fr.lampe

import fr.lampe.data.Signal
import org.junit.Assert.assertEquals
import org.junit.Test

class SignalTest {
    @Test fun sos() {
        val u = 1L
        // S = ... ; O = --- ; S = ... ; puis 7 avant de recommencer
        assertEquals(listOf(1L, 1, 1, 1, 1, 3, 3, 1, 3, 1, 3, 3, 1, 1, 1, 1, 1, 7), Signal.morse("SOS", u))
        assertEquals(0, Signal.morse("SOS", u).size % 2) // finit sur « éteint », la boucle reprend sur « allumé »
    }

    @Test fun words() {
        assertEquals(listOf(1L, 7, 1L, 7), Signal.morse("E E", 1))
        assertEquals(emptyList<Long>(), Signal.morse("123", 1))
    }

    @Test fun strobe() {
        assertEquals(listOf(500L, 500L), Signal.strobe(1))
        assertEquals(listOf(50L, 50L), Signal.strobe(10))
        assertEquals(listOf(50L, 50L), Signal.strobe(99))
        assertEquals(0, Signal.speedIndex(0))
        assertEquals(Signal.SPEEDS.lastIndex, Signal.speedIndex(99))
        assertEquals(10, Signal.SPEEDS[Signal.speedIndex(15)])
        assertEquals(7, Signal.SPEEDS[Signal.speedIndex(7)])
        assertEquals(listOf(500L, 500L), Signal.strobe(0))
        assertEquals(listOf(100L, 100L), Signal.strobe(5))
    }
}

package fr.telephone

import fr.telephone.data.CallEntry
import fr.telephone.data.Grouping
import fr.telephone.data.Phone
import fr.telephone.data.Screening
import fr.telephone.data.Screening.Verdict
import fr.telephone.data.T9
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class T9Test {
    @Test fun lettersToDigits() {
        assertEquals(listOf("5326", "7285"), T9.words("Jean-Paul"))
        assertEquals(listOf("356343"), T9.words("Élodie"))
        assertEquals(listOf("7633"), T9.words("Rœe"))
    }

    @Test fun byName() {
        assertTrue(T9.matchesName("Jean Dupont", "5326"))
        assertTrue(T9.matchesName("Jean Dupont", "387"))       // début du second mot
        assertTrue(T9.matchesName("Jean Dupont", "53263"))     // « jeand… » enchaîné
        assertTrue(T9.matchesName("Jean-Baptiste", "52"))      // initiales J B
        assertTrue(T9.matchesName("Émilie", "3645"))           // accent ignoré
        assertFalse(T9.matchesName("Jean Dupont", "999"))
        assertFalse(T9.matchesName("Jean", "5*"))
        assertFalse(T9.matchesName("Jean", ""))
    }

    @Test fun byNumber() {
        assertTrue(T9.matchesNumber("+33612345678", "0612"))
        assertTrue(T9.matchesNumber("+33612345678", "345"))
        assertTrue(T9.matchesNumber("0612345678", "336"))
        assertFalse(T9.matchesNumber("+33612345678", "6"))      // au moins deux chiffres
        assertFalse(T9.matchesNumber("+33612345678", "999"))
    }
}

class GroupingTest {
    private fun at(day: Int, hour: Int): Long = Calendar.getInstance().apply {
        clear(); set(2026, Calendar.MARCH, day, hour, 0)
    }.timeInMillis

    private var id = 0L
    private fun call(number: String, type: Int, date: Long) = CallEntry(++id, number, null, type, date, 0, null)

    @Test fun groupsConsecutiveSameNumberSameDay() {
        val calls = listOf(
            call("0612345678", CallEntry.MISSED, at(3, 18)),
            call("+33612345678", CallEntry.MISSED, at(3, 17)),
            call("06 12 34 56 78", CallEntry.OUTGOING, at(3, 9)),
            call("0611111111", CallEntry.INCOMING, at(3, 8)),
            call("0612345678", CallEntry.INCOMING, at(3, 7)),   // coupé par l'autre numéro
            call("0612345678", CallEntry.INCOMING, at(2, 20)),  // autre jour
        )
        val g = Grouping.group(calls)
        assertEquals(listOf(3, 1, 1, 1), g.map { it.count })
        assertEquals(CallEntry.MISSED, g[0].last.type)
    }

    @Test fun hiddenNumbersGroupTogether() {
        val g = Grouping.group(listOf(call("", CallEntry.MISSED, at(3, 10)), call("-2", CallEntry.MISSED, at(3, 9)), call("0612345678", CallEntry.MISSED, at(3, 8))))
        assertEquals(listOf(2, 1), g.map { it.count })
    }

    @Test fun missedFilter() {
        val calls = listOf(
            call("0612345678", CallEntry.MISSED, at(3, 18)),
            call("0612345678", CallEntry.INCOMING, at(3, 17)),
            call("0612345678", CallEntry.MISSED, at(3, 16)),
        )
        val g = Grouping.missed(calls)
        assertEquals(1, g.size)
        assertEquals(2, g[0].count)
    }
}

class ScreeningTest {
    private val none = Screening.Rules(hidden = false, unknown = false, telemarketing = false)

    @Test fun telemarketingPrefixes() {
        assertTrue(Screening.isTelemarketing("0162123456"))
        assertTrue(Screening.isTelemarketing("09 48 12 34 56"))
        assertTrue(Screening.isTelemarketing("+33162123456"))
        assertFalse(Screening.isTelemarketing("0612345678"))
        assertFalse(Screening.isTelemarketing("0164123456"))
        assertFalse(Screening.isTelemarketing("+44162123456"))
    }

    @Test fun decisions() {
        val tele = Screening.Rules(hidden = false, unknown = false, telemarketing = true)
        assertEquals(Verdict.ALLOW, Screening.decide("0162123456", false, false, false, none))
        assertEquals(Verdict.TELEMARKETING, Screening.decide("0162123456", false, false, false, tele))
        assertEquals(Verdict.ALLOW, Screening.decide("0162123456", false, true, false, tele))   // contact connu
        assertEquals(Verdict.ALLOW, Screening.decide("0612345678", false, false, false, tele))

        val hidden = Screening.Rules(hidden = true, unknown = false, telemarketing = false)
        assertEquals(Verdict.HIDDEN, Screening.decide("", true, false, false, hidden))
        assertEquals(Verdict.ALLOW, Screening.decide("", true, false, false, none))
        assertEquals(Verdict.ALLOW, Screening.decide("0612345678", false, false, false, hidden))

        val unknown = Screening.Rules(hidden = false, unknown = true, telemarketing = false)
        assertEquals(Verdict.UNKNOWN, Screening.decide("0612345678", false, false, false, unknown))
        assertEquals(Verdict.ALLOW, Screening.decide("0612345678", false, true, false, unknown))
        assertEquals(Verdict.HIDDEN, Screening.decide("", true, false, false, unknown))

        assertEquals(Verdict.BLOCKED, Screening.decide("0612345678", false, true, true, none))
    }
}

class PhoneTest {
    @Test fun normalizeAndCompare() {
        assertEquals("+33612345678", Phone.normalize("06 12 34 56 78"))
        assertEquals("+33612345678", Phone.normalize("0033612345678"))
        assertEquals("3639", Phone.normalize("3639"))
        assertTrue(Phone.same("0612345678", "+33 6 12 34 56 78"))
        assertFalse(Phone.same("0612345678", "0612345679"))
        assertEquals("06 12 34 56 78", Phone.display("+33612345678"))
    }
}

package fr.messages

import fr.messages.data.Phone
import fr.messages.sms.Gsm7
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextTest {
    @Test fun segmentsGsm() {
        Gsm7.count("Bonjour").let { assertEquals(1, it.segments); assertEquals(153, it.remaining); assertFalse(it.unicode) }
        Gsm7.count("a".repeat(160)).let { assertEquals(1, it.segments); assertEquals(0, it.remaining) }
        Gsm7.count("a".repeat(161)).let { assertEquals(2, it.segments); assertEquals(306 - 161, it.remaining) }
        Gsm7.count("a".repeat(307)).let { assertEquals(3, it.segments) }
        assertEquals(0, Gsm7.count("").segments)
    }

    @Test fun caracteresEtendusComptentDouble() {
        assertEquals(1, Gsm7.count("€".repeat(80)).segments)
        assertEquals(2, Gsm7.count("€".repeat(81)).segments)
        assertEquals(158, Gsm7.count("^").remaining)
    }

    @Test fun accentsDeLAlphabetGsm() {
        assertFalse(Gsm7.count("éèàùÉ").unicode)
        assertTrue(Gsm7.count("ê").unicode)
        Gsm7.count("ê").let { assertEquals(1, it.segments); assertEquals(69, it.remaining) }
        Gsm7.count("ê" + "a".repeat(70)).let { assertEquals(2, it.segments); assertEquals(134 - 71, it.remaining) }
    }

    @Test fun simplification() {
        assertEquals("Fete à Noel, l'oeuf \" ici \"...", Gsm7.simplify("Fête à Noël, l’œuf « ici »…"))
        assertFalse(Gsm7.count(Gsm7.simplify("Où êtes-vous ? Ça coûte 5 € — vraiment !")).unicode)
        assertEquals("ca", Gsm7.simplify("ça"))
        assertTrue(Gsm7.count(Gsm7.simplify("Salut 😀")).unicode)
    }

    @Test fun numeros() {
        assertEquals("+33612345678", Phone.normalize("06 12 34 56 78"))
        assertEquals("+33612345678", Phone.normalize("06.12.34.56.78"))
        assertEquals("+33612345678", Phone.normalize("0033612345678"))
        assertEquals("+33612345678", Phone.normalize("+33 6 12 34 56 78"))
        assertEquals("36179", Phone.normalize("36179"))
        assertEquals("BANQUE", Phone.normalize("BANQUE"))
        assertTrue(Phone.same("0612345678", "+33612345678"))
        assertTrue(Phone.same("+33 6 12 34 56 78", "0033612345678"))
        assertFalse(Phone.same("0612345678", "0612345679"))
        assertFalse(Phone.same("36179", "36180"))
        assertEquals("06 12 34 56 78", Phone.display("+33612345678"))
        assertEquals("+44 20 7946 0000", Phone.display("+44 20 7946 0000"))
        assertEquals(listOf("0612345678", "+33698765432"), Phone.fromUri("0612345678;+33698765432?body=salut"))
        assertEquals(Phone.key(listOf("0698765432", "+33612345678")), Phone.key(listOf("0612345678", "+33698765432")))
        assertTrue(Phone.isDialable("06 12"))
        assertFalse(Phone.isDialable("Alice"))
    }
}

package fr.contacts

import fr.contacts.data.B64
import fr.contacts.data.Birthdays
import fr.contacts.data.Card
import fr.contacts.data.Duplicates
import fr.contacts.data.Field
import fr.contacts.data.Names
import fr.contacts.data.Types
import fr.contacts.data.VCard
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class VCardTest {
    private fun sample() = Card(given = "Jean-Éric", family = "Dupont; fils", company = "Crosscall, SA", title = "Chef", note = "Ligne 1\nLigne 2").apply {
        phones += Field("06 12 34 56 78", Types.PHONE_MOBILE)
        phones += Field("01 23 45 67 89", Types.CUSTOM, "Chalet")
        emails += Field("jean@exemple.fr", Types.EMAIL_WORK)
        addresses += Field("3 rue des Lilas\n75011 Paris", Types.POSTAL_HOME)
        websites += Field("https://exemple.fr", Types.WEBSITE_HOMEPAGE)
        events += Field("1985-03-14", Types.EVENT_BIRTHDAY)
        events += Field("--06-21", Types.EVENT_ANNIVERSARY)
        groups += "Famille"
        starred = true
        photo = byteArrayOf(1, 2, 3, 4, 5, -1, -128)
    }

    @Test fun roundTrip() {
        val text = VCard.write(listOf(sample(), Card(given = "Zoé").apply { phones += Field("+33700000000", Types.PHONE_HOME) }))
        val back = VCard.read(text)
        assertEquals(2, back.size)
        val c = back[0]
        assertEquals("Jean-Éric", c.given)
        assertEquals("Dupont; fils", c.family)
        assertEquals("Crosscall, SA", c.company)
        assertEquals("Chef", c.title)
        assertEquals("Ligne 1\nLigne 2", c.note)
        assertEquals(listOf("06 12 34 56 78", "01 23 45 67 89"), c.phones.map { it.value })
        assertEquals(Types.PHONE_MOBILE, c.phones[0].type)
        assertEquals(Types.CUSTOM, c.phones[1].type)
        assertEquals("Chalet", c.phones[1].label)
        assertEquals(Types.EMAIL_WORK, c.emails[0].type)
        assertEquals("3 rue des Lilas\n75011 Paris", c.addresses[0].value)
        assertEquals("https://exemple.fr", c.websites[0].value)
        assertEquals(listOf("1985-03-14" to Types.EVENT_BIRTHDAY, "--06-21" to Types.EVENT_ANNIVERSARY), c.events.map { it.value to it.type })
        assertEquals(listOf("Famille"), c.groups)
        assertTrue(c.starred)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, -1, -128), c.photo)
        assertEquals("Zoé", back[1].given)
    }

    @Test fun linesAreFoldedAt75Bytes() {
        val text = VCard.write(Card(given = "é".repeat(100), note = "x".repeat(300)))
        text.split("\r\n").forEach { assertTrue("ligne trop longue : $it", it.toByteArray().size <= 75) }
        assertEquals("é".repeat(100), VCard.read(text)[0].given)
    }

    @Test fun readsVersion21QuotedPrintable() {
        val v21 = """
            BEGIN:VCARD
            VERSION:2.1
            N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:Lef=C3=A8vre;Ren=C3=A9;;;
            FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:Ren=C3=A9 Lef=C3=A8vre
            TEL;CELL;PREF:0612345678
            TEL;WORK;FAX:0145454545
            NOTE;ENCODING=QUOTED-PRINTABLE:Une note tr=C3=A8s =
            longue
            BDAY:19900102
            END:VCARD
        """.trimIndent()
        val c = VCard.read(v21).single()
        assertEquals("René", c.given)
        assertEquals("Lefèvre", c.family)
        assertEquals(Types.PHONE_MOBILE, c.phones[0].type)
        assertEquals(Types.PHONE_FAX_WORK, c.phones[1].type)
        assertEquals("Une note très longue", c.note)
        assertEquals("1990-01-02", c.events[0].value)
    }

    @Test fun readsGoogleExportAndOnlyFn() {
        val g = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Marie Curie\r\nN:Curie;Marie;;;\r\nitem1.TEL:+33 6 11 22 33 44\r\nitem1.X-ABLabel:Labo\r\n" +
            "EMAIL;TYPE=INTERNET;TYPE=HOME:marie@exemple.fr\r\nCATEGORIES:myContacts,Science\r\nEND:VCARD\r\n" +
            "BEGIN:VCARD\r\nVERSION:4.0\r\nFN:Pierre\r\nTEL;VALUE=uri;TYPE=cell:tel:+33600000000\r\nEND:VCARD\r\n"
        val r = VCard.read(g)
        assertEquals(2, r.size)
        assertEquals("Marie", r[0].given)
        assertEquals("+33 6 11 22 33 44", r[0].phones[0].value)
        assertEquals(listOf("myContacts", "Science"), r[0].groups)
        assertEquals("Pierre", r[1].displayName())
        assertEquals("+33600000000", r[1].phones[0].value)
    }

    @Test fun base64() {
        for (n in 0..10) {
            val bytes = ByteArray(n) { (it * 37 - 100).toByte() }
            assertArrayEquals(bytes, B64.decode(B64.encode(bytes)))
        }
        assertEquals("TWFu", B64.encode("Man".toByteArray()))
        assertArrayEquals("Ma".toByteArray(), B64.decode("TW\nE="))
        assertNull(B64.decode("pas du base64 !"))
    }
}

class BirthdaysTest {
    private fun day(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 10, 0) }

    @Test fun parseFormats() {
        assertEquals(Birthdays.Day(3, 14, 1985), Birthdays.parse("1985-03-14"))
        assertEquals(Birthdays.Day(3, 14, null), Birthdays.parse("--03-14"))
        assertEquals(Birthdays.Day(3, 14, null), Birthdays.parse("--0314"))
        assertEquals(Birthdays.Day(3, 14, 1985), Birthdays.parse("19850314"))
        assertEquals(Birthdays.Day(3, 14, 1985), Birthdays.parse("1985-03-14T00:00:00Z"))
        assertEquals(Birthdays.Day(3, 14, 1985), Birthdays.parse("14/03/1985"))
        assertEquals(Birthdays.Day(3, 14, null), Birthdays.parse("14/03"))
        assertEquals(Birthdays.Day(3, 14, null), Birthdays.parse("1604-03-14"))
        assertNull(Birthdays.parse("1985-13-01"))
        assertNull(Birthdays.parse("demain"))
        assertEquals("1985-03-14", Birthdays.format(Birthdays.Day(3, 14, 1985)))
        assertEquals("--03-14", Birthdays.format(Birthdays.Day(3, 14, null)))
    }

    @Test fun daysUntilAndAge() {
        val today = day(2026, 12, 3)
        assertEquals(0, Birthdays.daysUntil(Birthdays.Day(12, 3, 1990), today))
        assertEquals(36, Birthdays.ageAtNext(Birthdays.Day(12, 3, 1990), today))
        assertEquals(1, Birthdays.daysUntil(Birthdays.Day(12, 4, null), today))
        assertEquals(364, Birthdays.daysUntil(Birthdays.Day(12, 2, 2000), today))
        assertEquals(27, Birthdays.ageAtNext(Birthdays.Day(12, 2, 2000), today))   // l'an prochain
        assertEquals(29, Birthdays.daysUntil(Birthdays.Day(1, 1, null), today))
        // 29 février : le 28 les années non bissextiles.
        assertEquals(87, Birthdays.daysUntil(Birthdays.Day(2, 29, 2004), today))
        assertEquals(0, Birthdays.daysUntil(Birthdays.Day(2, 29, 2004), day(2027, 2, 28)))
    }
}

class DuplicatesTest {
    @Test fun groupsByNumberEmailOrName() {
        val e = listOf(
            Duplicates.Entry(1, "Jean Dupont", listOf("06 12 34 56 78"), emptyList()),
            Duplicates.Entry(2, "J. Dupont", listOf("+33612345678"), emptyList()),
            Duplicates.Entry(3, "Marie", emptyList(), listOf("marie@exemple.fr")),
            Duplicates.Entry(4, "Marie Curie", emptyList(), listOf("MARIE@exemple.fr ")),
            Duplicates.Entry(5, "Élodie Martin", emptyList(), emptyList()),
            Duplicates.Entry(6, "martin elodie", emptyList(), emptyList()),
            Duplicates.Entry(7, "Paul", listOf("3639"), emptyList()),
            Duplicates.Entry(8, "Pierre", listOf("3639"), emptyList()),  // numéro court : pas un doublon
            Duplicates.Entry(9, "Seul", listOf("0700000000"), emptyList()),
        )
        assertEquals(listOf(listOf(1L, 2L), listOf(3L, 4L), listOf(5L, 6L)), Duplicates.find(e))
    }

    @Test fun chainsMerge() {
        val e = listOf(
            Duplicates.Entry(1, "A", listOf("0611111111"), emptyList()),
            Duplicates.Entry(2, "B", listOf("0611111111", "0622222222"), emptyList()),
            Duplicates.Entry(3, "C", listOf("0622222222"), emptyList()),
        )
        assertEquals(listOf(listOf(1L, 2L, 3L)), Duplicates.find(e))
    }
}

class NamesTest {
    @Test fun sectionsAndSearch() {
        assertEquals("E", Names.section("Élodie"))
        assertEquals("O", Names.section("œil"))
        assertEquals("#", Names.section("06 12"))
        assertEquals("#", Names.section(""))
        assertTrue(Names.matches("Jean Dupont", "du"))
        assertTrue(Names.matches("Jean Dupont", "je du"))
        assertTrue(Names.matches("Hélène Faure", "helene"))
        assertTrue(Names.matches("Jean-Baptiste", "bapt"))
        assertFalse(Names.matches("Jean Dupont", "marie"))
    }
}

package fr.agenda

import fr.agenda.data.Birthdays
import fr.agenda.data.Columns
import fr.agenda.data.Days
import fr.agenda.data.Freq
import fr.agenda.data.Holidays
import fr.agenda.data.Ics
import fr.agenda.data.Item
import fr.agenda.data.Items
import fr.agenda.data.Kind
import fr.agenda.data.Rule
import fr.agenda.data.Rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class LogicTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")
    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun days() {
        assertEquals(20261205, Days.fromEpochDay(Days.epochDay(20261205)))
        assertEquals(20270101, Days.add(20261231, 1))
        assertEquals(20240229, Days.add(20240228, 1))
        assertEquals(4, Days.weekday(20261204)) // vendredi
        assertEquals(20261130, Days.monday(20261204))
        assertEquals(20251130, Days.addMonths(20251231, -1))
        assertEquals(20260228, Days.addMonths(20260131, 1))
        assertEquals(20261130, Days.gridStart(20261215))
        assertEquals("Décembre 2026", Days.monthTitle(20261204))
        assertEquals("vendredi 4 décembre", Days.long(20261204, 20261201))
        assertEquals("mardi 1er décembre 2026", Days.long(20261201, 20250101))
        assertEquals("Demain", Days.relative(20261205, 20261204))
        assertEquals("30 nov. – 6 déc. 2026", Days.weekTitle(20261130))
        assertEquals("7 – 13 déc. 2026", Days.weekTitle(20261207))
        // Passage à l'heure d'hiver : la journée dure 25 h, minuit reste minuit.
        assertEquals(20261025, Days.dayOf(Days.at(20261025, 0, paris), paris))
        assertEquals(20261026, Days.dayOf(Days.at(20261025, 0, paris) + 24 * 3600_000L + 3600_000L, paris))
    }

    @Test
    fun holidays() {
        assertEquals(20260405, Holidays.easter(2026))
        assertEquals(20250420, Holidays.easter(2025))
        assertEquals(20240331, Holidays.easter(2024))
        val h = Holidays.of(2026)
        assertEquals(11, h.size)
        assertTrue(20260406 to "Lundi de Pâques" in h)
        assertTrue(20260514 to "Ascension" in h)
        assertTrue(20260525 to "Lundi de Pentecôte" in h)
        assertEquals(listOf(20261225 to "Noël", 20270101 to "Jour de l'an"), Holidays.between(20261201, 20270131))
    }

    private val ics = """
        BEGIN:VCALENDAR
        VERSION:2.0
        BEGIN:VTIMEZONE
        TZID:Europe/Paris
        BEGIN:STANDARD
        DTSTART:19701025T030000
        END:STANDARD
        END:VTIMEZONE
        BEGIN:VEVENT
        UID:cours-1
        SUMMARY:Cours de\, piano
        DESCRIPTION:Ligne 1\nLigne 2
        LOCATION:Salle 3
        DTSTART;TZID=Europe/Paris:20261207T180000
        DTEND;TZID=Europe/Paris:20261207T190000
        RRULE:FREQ=WEEKLY;UNTIL=20270630T160000Z
        EXDATE;TZID=Europe/Paris:20261221T180000,20261228T180000
        BEGIN:VALARM
        TRIGGER:-PT15M
        SUMMARY:Ne doit pas remplacer le titre
        END:VALARM
        END:VEVENT
        BEGIN:VEVENT
        UID:cours-1
        RECURRENCE-ID;TZID=Europe/Paris:20261214T180000
        SUMMARY:Cours de piano (déplacé)
        DTSTART;TZID=Europe/Paris:20261215T180000
        DURATION:PT1H30M
        END:VEVENT
        BEGIN:VEVENT
        UID:ferie
        SUMMARY:Pont
        DTSTART;VALUE=DATE:20261224
        DTEND;VALUE=DATE:20261226
        END:VEVENT
        BEGIN:VEVENT
        UID:annule
        SUMMARY:Annulé
        STATUS:CANCELLED
        DTSTART:20261201T100000Z
        END:VEVENT
        BEGIN:VEVENT
        UID:outlook
        SUMMARY:Réunion
        DTSTART;TZID="Romance Standard Time":20261208T090000
        DTEND;TZID="Romance Standard Time":20261208T093000
        END:VEVENT
        END:VCALENDAR
    """.trimIndent().replace("\n", "\r\n").replace("Ligne 1\\nLigne 2", "Ligne 1\\nLig\r\n ne 2")

    @Test
    fun icsParse() {
        val list = Ics.parse(ics, paris)
        assertEquals(4, list.size)
        val cours = list.first { it.uid == "cours-1" }
        assertEquals("Cours de, piano", cours.title)
        assertEquals("Ligne 1\nLigne 2", cours.description)
        assertEquals("Salle 3", cours.location)
        assertEquals(Days.at(20261207, 18 * 60, paris), cours.start)
        assertEquals(3600_000L, cours.durationMs)
        assertEquals("Europe/Paris", cours.tz)
        assertEquals("FREQ=WEEKLY;UNTIL=20270630T160000Z", cours.rrule)
        // 2 exceptions du fichier + l'occurrence déplacée du 14.
        assertEquals(3, cours.exdates.size)
        assertTrue(Days.at(20261214, 18 * 60, paris) in cours.exdates)
        val moved = list.first { it.title.contains("déplacé") }
        assertEquals(Days.at(20261215, 18 * 60, paris), moved.start)
        assertEquals(90 * 60_000L, moved.durationMs)
        assertNull(moved.rrule)
        val pont = list.first { it.uid == "ferie" }
        assertTrue(pont.allDay)
        assertEquals(Days.at(20261224, 0, utc), pont.start)
        assertEquals(2 * Ics.DAY, pont.durationMs)
        val outlook = list.first { it.uid == "outlook" }
        assertEquals(Days.at(20261208, 9 * 60, paris), outlook.start)
        assertTrue(list.none { it.title == "Annulé" })
        assertEquals("20261221T170000Z,20261228T170000Z", Ics.exdate(listOf(Days.at(20261228, 18 * 60, paris), Days.at(20261221, 18 * 60, paris))))
        assertEquals("P2D", Ics.providerDuration(2 * Ics.DAY, true))
        assertEquals("P3600S", Ics.providerDuration(3600_000L, false))
        assertEquals(-15 * 60_000L, Ics.duration("-PT15M"))
        assertEquals("Europe/Paris", Ics.zone("/mozilla.org/20050126_1/Europe/Paris")?.id)
    }

    @Test(expected = Ics.Invalid::class)
    fun icsRefusesOtherFiles() {
        Ics.parse("<html></html>")
    }

    @Test
    fun rules() {
        assertEquals(Rule(Freq.WEEKLY, 2, 0, 0), Rules.parse("FREQ=WEEKLY;INTERVAL=2;WKST=MO"))
        assertEquals("Tous les 2 semaines", Rules.label("FREQ=WEEKLY;INTERVAL=2"))
        assertEquals("Chaque mois, 10 fois", Rules.label("FREQ=MONTHLY;COUNT=10"))
        assertEquals("Répétition personnalisée", Rules.label("FREQ=WEEKLY;BYDAY=MO,WE"))
        assertEquals("FREQ=WEEKLY;BYDAY=MO,WE", Rules.build(Rules.parse("FREQ=WEEKLY;BYDAY=MO,WE"), false))
        assertNull(Rules.build(Rule(), false))
        // Fin le 31 décembre, heure de Paris : jusqu'à 22:59:59 UTC.
        val r = Rule(Freq.DAILY, untilDay = 20261231)
        assertEquals("FREQ=DAILY;WKST=MO;UNTIL=20261231T225959Z", Rules.build(r, false, paris))
        assertEquals("FREQ=DAILY;WKST=MO;UNTIL=20261231", Rules.build(r, true, paris))
        assertEquals(20261231, Rules.parse("FREQ=DAILY;UNTIL=20261231").untilDay)
        assertEquals("Chaque jour, jusqu'au 31 déc. 2026", Rules.label(Rule(Freq.DAILY, untilDay = 20261231)))
        assertEquals("La veille", Rules.reminderLabel(1440))
        assertEquals("1 h avant", Rules.reminderLabel(60))
        assertEquals("10 min avant", Rules.reminderLabel(10))
    }

    @Test
    fun columns() {
        // 9-10 et 9:30-11 se chevauchent ; 11-12 est seul ; 10-10:30 reprend la colonne libérée.
        val s = Columns.place(listOf(540 to 600, 570 to 660, 660 to 720, 600 to 630))
        assertEquals(0, s[0].column); assertEquals(2, s[0].columns)
        assertEquals(1, s[1].column)
        assertEquals(0, s[3].column)
        assertEquals(1, s[2].columns); assertEquals(0, s[2].column)
    }

    @Test
    fun birthdays() {
        assertEquals(Triple(1990, 5, 12), Birthdays.parse("1990-05-12"))
        assertEquals(Triple(0, 5, 12), Birthdays.parse("--05-12"))
        assertEquals(Triple(1990, 5, 12), Birthdays.parse("19900512"))
        assertNull(Birthdays.parse("demain"))
        assertEquals(listOf(20260512 to "Alice (36 ans)"), Birthdays.between("Alice", Triple(1990, 5, 12), 20260101, 20261231))
        assertEquals(listOf(20270228 to "Bob"), Birthdays.between("Bob", Triple(0, 2, 29), 20270101, 20271231))
    }

    @Test
    fun ordering() {
        val items = listOf(
            Item(Kind.EVENT, "Réunion", 20261207, allDay = false, startMin = 600, endMin = 660),
            Item(Kind.TASK, "Payer", 20261207),
            Item(Kind.HOLIDAY, "Férié", 20261207),
            Item(Kind.EVENT, "Matin", 20261207, allDay = false, startMin = 480, endMin = 500),
            Item(Kind.EVENT, "Vacances", 20261205, 20261210),
        )
        assertEquals(listOf("Férié", "Vacances", "Payer", "Matin", "Réunion"), Items.ofDay(items, 20261207).map { it.title })
        assertEquals("Toute la journée (3/6)", Items.timeLabel(items[4], 20261207))
        assertEquals("10:00 – 11:00", Items.timeLabel(items[0], 20261207))
    }
}

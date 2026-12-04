package fr.horloge

import fr.horloge.data.Alarm
import fr.horloge.data.Alarms
import fr.horloge.data.Clocks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class LogicTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")

    /** Heure de Paris → ms. */
    private fun at(s: String) = LocalDateTime.parse(s).atZone(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()

    @Test
    fun nextRing() {
        val friday8 = at("2026-12-04T08:00") // vendredi
        assertEquals(at("2026-12-05T07:00"), Alarms.next(Alarm(1, 7, 0), friday8, paris))
        assertEquals(at("2026-12-04T09:30"), Alarms.next(Alarm(1, 9, 30), friday8, paris))
        assertEquals(at("2026-12-05T08:00"), Alarms.next(Alarm(1, 8, 0), friday8, paris)) // pile maintenant : demain
        assertEquals(at("2026-12-07T07:00"), Alarms.next(Alarm(1, 7, 0, Alarms.WEEKDAYS), friday8, paris))
        assertEquals(at("2026-12-04T19:00"), Alarms.next(Alarm(1, 19, 0, Alarms.WEEKDAYS), friday8, paris))
        assertEquals(at("2026-12-05T07:00"), Alarms.next(Alarm(1, 7, 0, Alarms.WEEKEND), friday8, paris))
        // Seulement le vendredi, déjà passé : vendredi suivant.
        assertEquals(at("2026-12-11T07:00"), Alarms.next(Alarm(1, 7, 0, 1 shl 4), friday8, paris))
    }

    @Test
    fun daylightSaving() {
        // Passage à l'heure d'été la nuit du 28 au 29 mars 2026 : 7:00 reste 7:00.
        val saturday = at("2026-03-28T08:00")
        assertEquals(at("2026-03-29T07:00"), Alarms.next(Alarm(1, 7, 0, Alarms.ALL_DAYS), saturday, paris))
        assertEquals(at("2026-03-30T07:00"), Alarms.next(Alarm(1, 7, 0, Alarms.WEEKDAYS), saturday, paris))
        // Retour à l'heure d'hiver le 25 octobre 2026.
        assertEquals(at("2026-10-25T07:00"), Alarms.next(Alarm(1, 7, 0), at("2026-10-24T22:00"), paris))
    }

    @Test
    fun snoozeAndDue() {
        val now = at("2026-12-04T07:02")
        val a = Alarm(1, 7, 0, Alarms.WEEKDAYS, snoozedUntil = at("2026-12-04T07:10"))
        assertEquals(at("2026-12-04T07:10"), Alarms.trigger(a, now, paris))
        assertEquals(at("2026-12-04T07:10"), Alarms.trigger(a.copy(enabled = false), now, paris))
        assertNull(Alarms.trigger(a.copy(enabled = false, snoozedUntil = 0), now, paris))
        assertEquals(at("2026-12-07T07:00"), Alarms.trigger(a, at("2026-12-04T07:11"), paris)) // rappel passé

        val list = listOf(Alarm(1, 7, 0), Alarm(2, 7, 0, Alarms.ALL_DAYS), Alarm(3, 7, 1), Alarm(4, 7, 0, enabled = false))
        val seven = at("2026-12-04T07:00")
        assertEquals(listOf(1, 2), Alarms.dueAt(list, seven, paris).map { it.id })
        assertEquals(1 to seven, Alarms.soonest(list, at("2026-12-04T06:00"), paris)!!.let { it.first.id to it.second })
        assertNull(Alarms.soonest(listOf(Alarm(4, 7, 0, enabled = false)), seven, paris))

        assertFalse(Alarms.afterRing(Alarm(1, 7, 0)).enabled) // une seule fois : désactivé
        assertTrue(Alarms.afterRing(Alarm(1, 7, 0, Alarms.WEEKDAYS, snoozedUntil = 5)).enabled)
        assertEquals(0L, Alarms.afterRing(Alarm(1, 7, 0, Alarms.WEEKDAYS, snoozedUntil = 5)).snoozedUntil)
    }

    @Test
    fun labels() {
        assertEquals("dans 7 h 12 min", Alarms.inLabel((7 * 60 + 12) * 60_000L))
        assertEquals("dans 7 h 12 min", Alarms.inLabel((7 * 60 + 11) * 60_000L + 30_000)) // arrondi au-dessus
        assertEquals("dans 1 h", Alarms.inLabel(60 * 60_000L))
        assertEquals("dans 5 min", Alarms.inLabel(5 * 60_000L))
        assertEquals("dans moins d'une minute", Alarms.inLabel(30_000))
        assertEquals("dans 2 j 3 h", Alarms.inLabel((51 * 60) * 60_000L))
        val now = at("2026-12-04T08:00")
        assertEquals("aujourd'hui à 9:05", Alarms.whenLabel(at("2026-12-04T09:05"), now, paris))
        assertEquals("demain à 7:00", Alarms.whenLabel(at("2026-12-05T07:00"), now, paris))
        assertEquals("lundi à 7:00", Alarms.whenLabel(at("2026-12-07T07:00"), now, paris))
        assertEquals("Une fois", Alarms.daysLabel(0))
        assertEquals("En semaine", Alarms.daysLabel(Alarms.WEEKDAYS))
        assertEquals("Le week-end", Alarms.daysLabel(Alarms.WEEKEND))
        assertEquals("Tous les jours", Alarms.daysLabel(Alarms.ALL_DAYS))
        assertEquals("lun., mer., ven.", Alarms.daysLabel(0b10101))
        assertEquals("7:05", Alarms.time(7, 5))
    }

    @Test
    fun saveAndRead() {
        val list = listOf(
            Alarm(1, 6, 45, Alarms.WEEKDAYS, label = "Travail", ringtone = "content://media/internal/audio/media/12", snooze = 5),
            Alarm(2, 9, 0, enabled = false, vibrate = false, progressive = false, snoozedUntil = 1234),
        )
        assertEquals(list, Alarms.read(Alarms.write(list)))
        assertEquals(emptyList<Alarm>(), Alarms.read("pas du json"))
        assertEquals(emptyList<Alarm>(), Alarms.read(null))
        assertEquals(listOf(2, 3, 1), Alarms.sorted(listOf(Alarm(1, 9, 0), Alarm(2, 6, 0), Alarm(3, 6, 30))).map { it.id })
    }

    @Test
    fun worldClocks() {
        val winter = at("2026-12-04T12:00")
        val tz = { z: String -> TimeZone.getTimeZone(z) }
        assertEquals("+8 h", Clocks.offset(tz("Asia/Tokyo"), paris, winter))
        assertEquals("−6 h", Clocks.offset(tz("America/New_York"), paris, winter))
        assertEquals("+4 h 45", Clocks.offset(tz("Asia/Kathmandu"), paris, winter))
        assertEquals("Même heure", Clocks.offset(tz("Europe/Rome"), paris, winter))
        assertEquals("Demain", Clocks.dayLabel(tz("Asia/Tokyo"), paris, at("2026-12-04T20:00")))
        assertEquals("Hier", Clocks.dayLabel(tz("Pacific/Honolulu"), paris, at("2026-12-04T08:00")))
        assertEquals("Aujourd'hui", Clocks.dayLabel(tz("Europe/London"), paris, winter))
        assertEquals(listOf("Genève"), Clocks.search("geneve").map { it.name })
        assertEquals(listOf("New York"), Clocks.search("york").map { it.name })
        assertEquals(listOf("São Paulo"), Clocks.search("SAO").map { it.name })
        assertEquals(Clocks.cities.size, Clocks.search(" ").size)
        // Toutes les villes ont un fuseau connu.
        Clocks.cities.forEach { assertTrue(it.name, TimeZone.getTimeZone(it.zone).id == it.zone) }
        assertEquals(Clocks.cities.size, Clocks.cities.map { it.zone }.toSet().size)
    }

    @Test
    fun timerAndChrono() {
        assertEquals("0:00", Clocks.timer(0))
        assertEquals("0:01", Clocks.timer(1))
        assertEquals("5:00", Clocks.timer(300_000))
        assertEquals("1:02:03", Clocks.timer(3_723_000))
        assertEquals("00:00,00", Clocks.chrono(0))
        assertEquals("01:02,34", Clocks.chrono(62_345))
        assertEquals("1:02:03,45", Clocks.chrono(3_723_450))
        val s = Clocks.laps(listOf(10_000, 25_000, 32_000))
        assertEquals(listOf(10_000L, 15_000L, 7_000L), s.durations)
        assertEquals(2, s.best)
        assertEquals(1, s.worst)
        assertEquals(-1, Clocks.laps(listOf(5_000)).best)
    }
}

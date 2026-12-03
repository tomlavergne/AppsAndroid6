package fr.seances

import fr.seances.data.DoneSet
import fr.seances.data.ExType
import fr.seances.stats.Fmt
import fr.seances.stats.Stats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class StatsTest {
    private val tz = TimeZone.getTimeZone("Europe/Paris")
    private fun date(y: Int, m: Int, d: Int, h: Int = 18) = Calendar.getInstance(tz).apply { clear(); set(y, m - 1, d, h, 0) }.timeInMillis
    private fun set(w: Long, kg: Double, reps: Int, sec: Int = 0) = DoneSet(w, date(2026, 11, w.toInt()), kg, reps, sec)

    @Test fun unRmEpley() {
        assertEquals(100.0, Stats.oneRm(100.0, 1), 1e-9)
        assertEquals(133.33, Stats.oneRm(100.0, 10), 0.01)
        assertEquals(0.0, Stats.oneRm(0.0, 10), 1e-9)
    }

    @Test fun recordsCharge() {
        val prev = listOf(set(1, 60.0, 8), set(1, 60.0, 6))
        assertEquals(listOf("Charge max : 62,5 kg"), Stats.newRecords(ExType.WEIGHT, set(2, 62.5, 5), prev))
        assertTrue(Stats.newRecords(ExType.WEIGHT, set(2, 60.0, 9), prev).single().startsWith("1RM estimé"))
        assertTrue(Stats.newRecords(ExType.WEIGHT, set(2, 60.0, 8), prev).isEmpty())
        // Première séance : pas de record
        assertTrue(Stats.newRecords(ExType.WEIGHT, set(1, 60.0, 8), emptyList()).isEmpty())
    }

    @Test fun recordsPoidsDuCorpsEtDuree() {
        val prev = listOf(set(1, 0.0, 10), set(1, 10.0, 6))
        assertEquals(listOf("Répétitions max : 12"), Stats.newRecords(ExType.BODYWEIGHT, set(2, 0.0, 12), prev))
        // Avec lest, comparé seulement aux séries au moins aussi lestées
        assertEquals(listOf("Répétitions max : 7 (+10 kg)"), Stats.newRecords(ExType.BODYWEIGHT, set(2, 10.0, 7), prev))
        assertTrue(Stats.newRecords(ExType.BODYWEIGHT, set(2, 0.0, 9), prev).isEmpty())
        assertEquals(listOf("Durée max : 1:15"), Stats.newRecords(ExType.DURATION, set(2, 0.0, 0, 75), listOf(set(1, 0.0, 0, 60))))
    }

    @Test fun courbeUnPointParSeance() {
        val h = listOf(set(1, 50.0, 10), set(1, 55.0, 8), set(3, 57.5, 8))
        val s = Stats.series(h, Stats.Metric.MAX_WEIGHT, ExType.WEIGHT)
        assertEquals(listOf(55.0, 57.5), s.map { it.second })
        assertEquals(940.0, Stats.series(h, Stats.Metric.VOLUME, ExType.WEIGHT).first().second, 1e-9)
    }

    @Test fun semainesEtSerie() {
        val now = date(2026, 12, 3) // jeudi
        val dates = listOf(date(2026, 12, 1), date(2026, 11, 26), date(2026, 11, 17), date(2026, 11, 3))
        assertEquals(1, Stats.thisWeek(dates, now, tz))
        assertEquals(3, Stats.streak(dates, now, tz))
        // Semaine en cours encore vide : la série continue depuis la précédente
        assertEquals(2, Stats.streak(dates.drop(1), now, tz))
        // Lundi et dimanche dans la même semaine
        assertEquals(Stats.weekStart(date(2026, 11, 30, 0), tz), Stats.weekStart(date(2026, 12, 6, 23), tz))
    }

    @Test fun musclesRecents() {
        val now = date(2026, 12, 3)
        val m = Stats.recentMuscles(listOf(date(2026, 12, 1) to "Dos", date(2026, 12, 2) to "Pectoraux", date(2026, 11, 1) to "Jambes", date(2026, 11, 30) to "Dos"), now)
        assertEquals(listOf("Pectoraux", "Dos"), m.map { it.first })
    }

    @Test fun miseEnForme() {
        assertEquals("42,5 kg", Fmt.kg(42.5))
        assertEquals("40 kg", Fmt.kg(40.0))
        assertEquals("1,25 kg", Fmt.kg(1.25))
        assertEquals("−15 kg", Fmt.signedKg(-15.0))
        assertEquals("45 s", Fmt.duration(45))
        assertEquals("1:30", Fmt.duration(90))
        assertEquals("1:02:05", Fmt.clock(3725))
    }
}

package fr.habitudes

import fr.habitudes.data.Days
import fr.habitudes.data.Freq
import fr.habitudes.data.Habit
import fr.habitudes.data.Habits
import fr.habitudes.data.Kind
import fr.habitudes.data.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class LogicTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")

    // Lundi 7 décembre 2026
    private val mon = Days.of(2026, 12, 7)

    @Test fun dates() {
        assertEquals(0, Days.of(1970, 1, 1))
        assertEquals(Triple(1970, 1, 1), Days.ymd(0))
        assertEquals(3, Days.weekday(0)) // jeudi
        assertEquals(0, Days.weekday(mon))
        assertEquals(Triple(2026, 12, 7), Days.ymd(mon))
        assertEquals(Triple(2024, 2, 29), Days.ymd(Days.of(2024, 3, 1) - 1))
        assertEquals(29, Days.monthLength(2024, 2))
        assertEquals(28, Days.monthLength(2100, 2))
        assertEquals(31, Days.monthLength(2026, 12))
        assertEquals(Days.of(2026, 12, 1), Days.monthStart(mon))
        assertEquals(Days.of(2026, 12, 31), Days.monthEnd(mon))
        assertEquals(Days.of(2027, 1, 1), Days.addMonths(mon, 1))
        assertEquals(Days.of(2025, 12, 1), Days.addMonths(mon, -12))
        assertEquals(mon, Days.weekStart(mon + 6))
        for (d in -800_000..800_000 step 997) assertEquals(d, Days.ymd(d).let { (y, m, dd) -> Days.of(y, m, dd) })
        assertEquals("lundi 7 décembre", Days.label(mon))
        assertEquals("Décembre 2026", Days.monthTitle(mon))
        assertEquals("8:05", Days.time(485))
    }

    @Test fun todayAndDst() {
        // 29 mars 2026, 0 h 30 à Paris = 28 mars 23 h 30 UTC
        val t = Days.at(Days.of(2026, 3, 29), 30, paris)
        assertEquals(Days.of(2026, 3, 29), Days.today(t, paris))
        // Jour du passage à l'heure d'été : 9 h locale = 7 h UTC
        assertEquals(Days.at(Days.of(2026, 3, 29), 0, paris) + 8 * 3_600_000L, Days.at(Days.of(2026, 3, 29), 9 * 60, paris))
    }

    private fun h(
        kind: Kind = Kind.CHECK, freq: Freq = Freq.DAILY, days: Int = Habit.ALL_DAYS, times: Int = 3, goal: Int = 1,
        created: Int = mon - 60, remind: Int = -1,
    ) = Habit(name = "x", kind = kind, freq = freq, days = days, times = times, goal = goal, created = created, remindMin = remind)

    private fun hist(vararg days: Int, value: Int = 1) = days.associateWith { value }

    @Test fun dailyStreak() {
        val habit = h()
        val today = mon
        // Fait les 3 jours avant aujourd'hui, pas encore aujourd'hui : la série tient (3)
        val hs = hist(today - 1, today - 2, today - 3, today - 5)
        assertEquals(3, Habits.streak(habit, hs, today))
        assertEquals(Status.OPEN, Habits.status(habit, hs, today, today))
        // Fait aujourd'hui : 4
        assertEquals(4, Habits.streak(habit, hs + (today to 1), today))
        // Hier manqué : 0
        assertEquals(0, Habits.streak(habit, hist(today - 2, today - 3), today))
        assertEquals(3, Habits.best(habit, hs, today))
        assertTrue(Habits.dueToday(habit, hs, today))
        assertFalse(Habits.dueToday(habit, hs + (today to 1), today))
    }

    @Test fun someDaysSkipOthers() {
        // Lundi, mercredi, vendredi
        val habit = h(freq = Freq.DAYS, days = 0b0010101)
        val today = mon + 1 // mardi, non prévu
        val hs = hist(mon, mon - 3, mon - 5) // lundi, vendredi, mercredi d'avant
        assertEquals(3, Habits.streak(habit, hs, today))
        assertFalse(Habits.dueToday(habit, hs, today))
        assertEquals(Status.SKIP, Habits.status(habit, hs, mon - 1, today))
        assertEquals("Lun., mer., ven.".lowercase(), Habits.daysLabel(0b0010101).lowercase())
        assertEquals("En semaine", Habits.daysLabel(0b0011111))
    }

    @Test fun weeklyStreak() {
        val habit = h(freq = Freq.WEEKLY, times = 2, created = mon - 30)
        val today = mon + 2 // mercredi
        val hs = hist(
            mon, // cette semaine : 1/2, en cours
            mon - 7, mon - 5, // semaine précédente : 2/2
            mon - 14, mon - 10, mon - 9, // il y a 2 semaines : 3/2
            mon - 20, // il y a 3 semaines : 1/2 → échec
        )
        assertEquals(2, Habits.streak(habit, hs, today))
        assertEquals("1/2 cette semaine", Habits.progress(habit, hs, today))
        assertTrue(Habits.dueToday(habit, hs, today))
        assertEquals(3, Habits.streak(habit, hs + (today to 1), today))
        assertFalse(Habits.dueToday(habit, hs + (today to 1), today + 1))
        assertEquals("2 semaines", Habits.streakLabel(habit, 2))
    }

    @Test fun firstPartialPeriodIsForgiven() {
        // Créée un samedi avec 3 fois par semaine : la première semaine ratée ne compte pas comme échec
        val habit = h(freq = Freq.WEEKLY, times = 3, created = mon - 2)
        assertEquals(Status.SKIP, Habits.status(habit, emptyMap(), mon - 7, mon + 3))
        assertNull(Habits.rate(habit, emptyMap(), mon + 3, 30))
    }

    @Test fun monthly() {
        val habit = h(freq = Freq.MONTHLY, times = 2, created = Days.of(2026, 10, 1))
        val today = Days.of(2026, 12, 3)
        val hs = hist(Days.of(2026, 11, 2), Days.of(2026, 11, 28), Days.of(2026, 10, 5))
        assertEquals(1, Habits.streak(habit, hs, today)) // novembre réussi, octobre raté
        assertEquals("0/2 ce mois-ci", Habits.progress(habit, hs, today))
        assertEquals("1 mois", Habits.streakLabel(habit, 1))
    }

    @Test fun amount() {
        val habit = h(kind = Kind.AMOUNT, goal = 8).copy(unit = "verres")
        val hs = mapOf(mon - 1 to 8, mon - 2 to 9, mon - 3 to 5, mon to 3)
        assertEquals(2, Habits.streak(habit, hs, mon))
        assertEquals("3/8 verres", Habits.progress(habit, hs, mon))
        assertTrue(Habits.dueToday(habit, hs, mon))
    }

    @Test fun avoid() {
        val habit = h(kind = Kind.AVOID, freq = Freq.WEEKLY, created = mon - 10)
        // Écart il y a 4 jours : 3 jours sans avant aujourd'hui, + aujourd'hui = 4
        val hs = hist(mon - 4)
        assertEquals(4, Habits.streak(habit, hs, mon))
        assertEquals(6, Habits.best(habit, hs, mon)) // du jour de création à la veille de l'écart
        assertFalse(Habits.dueToday(habit, hs, mon))
        assertEquals("4 jours sans", Habits.streakLabel(habit, 4))
        assertEquals(Freq.DAILY, habit.effectiveFreq)
    }

    @Test fun rate() {
        val habit = h(created = mon - 9)
        // 10 jours jugés hors aujourd'hui (en cours) : 9 jours passés, 6 réussis
        val hs = hist(mon - 9, mon - 8, mon - 7, mon - 3, mon - 2, mon - 1)
        assertEquals(67, Habits.rate(habit, hs, mon, 30))
        assertEquals(100, Habits.rate(habit, hs, mon, 3))
        assertNull(Habits.rate(h(created = mon), emptyMap(), mon, 30))
    }

    @Test fun reminders() {
        val habit = h(freq = Freq.DAYS, days = 0b0000101, remind = 8 * 60) // lundi et mercredi à 8 h
        val mon9 = Days.at(mon, 9 * 60, paris)
        assertEquals(Days.at(mon + 2, 8 * 60, paris), Habits.nextReminder(habit, mon9, paris))
        assertEquals(Days.at(mon, 8 * 60, paris), Habits.nextReminder(habit, mon9 - 2 * 3_600_000L, paris))
        assertEquals(0L, Habits.nextReminder(h(), mon9, paris))
        assertEquals(Days.at(mon + 1, 21 * 60, paris), Habits.nextDaily(21 * 60, Days.at(mon, 22 * 60, paris), paris))
        assertEquals(0L, Habits.nextDaily(-1, mon9, paris))
    }
}

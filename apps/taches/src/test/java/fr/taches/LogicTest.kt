package fr.taches

import fr.taches.data.Bucket
import fr.taches.data.Repeat
import fr.taches.data.Task
import fr.taches.data.Tasks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class LogicTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")

    private fun ms(y: Int, m: Int, d: Int, h: Int, min: Int) = Calendar.getInstance(paris).apply {
        clear(); set(y, m - 1, d, h, min, 0)
    }.timeInMillis

    @Test fun epochDays() {
        assertEquals(0L, Tasks.epochDay(19700101))
        assertEquals(19700101, Tasks.fromEpochDay(0))
        for (e in -1000L..30000L step 7) assertEquals(e, Tasks.epochDay(Tasks.fromEpochDay(e)))
        assertEquals(20240301, Tasks.addDays(20240228, 2))
        assertEquals(20250301, Tasks.addDays(20250228, 1))
        assertEquals(20270101, Tasks.addDays(20261231, 1))
        assertEquals(3, Tasks.weekday(19700101)) // jeudi
        assertEquals(4, Tasks.weekday(20261204)) // vendredi
    }

    @Test fun buckets() {
        val today = 20261204
        assertEquals(Bucket.OVERDUE, Tasks.bucket(Task(dueDay = 20261203), today))
        assertEquals(Bucket.TODAY, Tasks.bucket(Task(dueDay = today), today))
        assertEquals(Bucket.UPCOMING, Tasks.bucket(Task(dueDay = 20270101), today))
        assertEquals(Bucket.NONE, Tasks.bucket(Task(), today))
        assertEquals(Bucket.DONE, Tasks.bucket(Task(dueDay = 20261203, doneAt = 1), today))
    }

    @Test fun repeats() {
        assertEquals(20261205, Tasks.next(20261204, Repeat.DAILY))
        assertEquals(20261207, Tasks.next(20261204, Repeat.WEEKDAYS)) // vendredi → lundi
        assertEquals(20261208, Tasks.next(20261207, Repeat.WEEKDAYS))
        assertEquals(20261218, Tasks.next(20261204, Repeat.WEEKLY, 2))
        // Le 31 : fin de mois, puis retour au 31.
        assertEquals(20270228, Tasks.next(20270131, Repeat.MONTHLY, anchor = 31))
        assertEquals(20270331, Tasks.next(20270228, Repeat.MONTHLY, anchor = 31))
        assertEquals(20280229, Tasks.next(20280131, Repeat.MONTHLY, anchor = 31))
        assertEquals(20270131, Tasks.next(20261231, Repeat.MONTHLY, anchor = 31))
        // 29 février
        assertEquals(20290228, Tasks.next(20280229, Repeat.YEARLY, anchor = 29))
        assertEquals(20320229, Tasks.next(20310228, Repeat.YEARLY, anchor = 29))
    }

    @Test fun completing() {
        val once = Task(dueDay = 20261204, remindMin = 540, snoozeAt = 5)
        val done = Tasks.complete(once, 99, 20261204)
        assertEquals(99L, done.doneAt)
        assertEquals(0L, done.snoozeAt)
        // Quotidienne cochée aujourd'hui : demain, même heure de rappel.
        val daily = Task(dueDay = 20261204, remindMin = 540, repeat = Repeat.DAILY, notified = 7, snoozeAt = 8)
        val n = Tasks.complete(daily, 99, 20261204)
        assertFalse(n.done)
        assertEquals(20261205, n.dueDay)
        assertEquals(540, n.remindMin)
        assertEquals(0L, n.notified)
        assertEquals(0L, n.snoozeAt)
        // En retard de plusieurs jours : rattrape jusqu'à aujourd'hui.
        assertEquals(20261204, Tasks.complete(daily.copy(dueDay = 20261201), 99, 20261204).dueDay)
        // Hebdomadaire en retard : reste le même jour de la semaine.
        assertEquals(20261208, Tasks.complete(Task(dueDay = 20261124, repeat = Repeat.WEEKLY), 99, 20261204).dueDay)
    }

    @Test fun reminderAcrossDaylightSaving() {
        // 29 mars 2026 : passage à l'heure d'été ; le rappel reste à 9:00 heure locale.
        assertEquals(ms(2026, 3, 29, 9, 0), Tasks.at(20260329, 540, paris))
        assertEquals(ms(2026, 3, 30, 9, 0), Tasks.reminder(Tasks.complete(Task(dueDay = 20260329, remindMin = 540, repeat = Repeat.DAILY), 0, 20260329), paris))
        assertEquals(23 * Tasks.HOUR, ms(2026, 3, 29, 9, 0) - ms(2026, 3, 28, 9, 0))
    }

    @Test fun pendingAndSoonest() {
        val now = ms(2026, 12, 4, 10, 0)
        val a = Task(id = 1, dueDay = 20261204, remindMin = 11 * 60)
        val b = Task(id = 2, dueDay = 20261204, remindMin = 10 * 60 + 30)
        val c = Task(id = 3, dueDay = 20261204, remindMin = 9 * 60) // déjà passé
        val d = Task(id = 4, dueDay = 20261203, remindMin = 9 * 60) // passé depuis plus de 12 h
        val e = Task(id = 5, dueDay = 20261204, remindMin = 10 * 60 + 15, doneAt = 1)
        val list = listOf(a, b, c, d, e)
        assertEquals(ms(2026, 12, 4, 10, 30), Tasks.soonest(list, now, paris))
        val (show, missed) = Tasks.due(list, now, paris)
        assertEquals(listOf(c), show)
        assertEquals(listOf(d), missed)
        // Une fois montré, il ne revient pas.
        val shown = c.copy(notified = Tasks.reminder(c, paris))
        assertEquals(0L, Tasks.pending(shown, paris))
        assertEquals(0L, Tasks.soonest(listOf(shown), now, paris))
        // Sans échéance, pas de rappel.
        assertEquals(0L, Tasks.reminder(Task(remindMin = 600), paris))
    }

    @Test fun snoozeLater() {
        assertEquals(ms(2026, 12, 4, 15, 20), Tasks.snooze(ms(2026, 12, 4, 14, 20), paris))
        assertEquals(ms(2026, 12, 5, 9, 0), Tasks.snooze(ms(2026, 12, 4, 21, 5), paris))
        assertEquals(ms(2027, 1, 1, 9, 0), Tasks.snooze(ms(2026, 12, 31, 23, 0), paris))
        val t = Task(dueDay = 20261204, remindMin = 540, snoozeAt = ms(2026, 12, 4, 15, 0))
        assertEquals(ms(2026, 12, 4, 15, 0), Tasks.reminder(t, paris))
    }

    @Test fun labels() {
        val today = 20261204
        assertEquals("Aujourd'hui", Tasks.dueLabel(today, today))
        assertEquals("Demain", Tasks.dueLabel(20261205, today))
        assertEquals("Hier", Tasks.dueLabel(20261203, today))
        assertEquals("En retard de 3 j", Tasks.dueLabel(20261201, today))
        assertEquals("mer. 9 déc.", Tasks.dueLabel(20261209, today))
        assertEquals("ven. 1 janv. 2027", Tasks.dueLabel(20270101, today))
        assertEquals("9:05", Tasks.time(545))
        assertEquals("Tous les 2 jours", Tasks.repeatLabel(Repeat.DAILY, 2))
        assertEquals("Chaque mois", Tasks.repeatLabel(Repeat.MONTHLY, 1))
        assertTrue(Tasks.order.compare(Task(dueDay = 20261204), Task()) < 0)
    }
}

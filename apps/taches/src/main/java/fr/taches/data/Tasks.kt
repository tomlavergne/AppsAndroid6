package fr.taches.data

import java.util.Calendar
import java.util.TimeZone

enum class Repeat(val label: String) {
    NONE("Jamais"), DAILY("Chaque jour"), WEEKDAYS("En semaine"), WEEKLY("Chaque semaine"), MONTHLY("Chaque mois"), YEARLY("Chaque année");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: NONE
    }
}

data class TaskList(val id: Long, val name: String, val position: Int = 0)

/**
 * Une tâche.
 * - [dueDay] : échéance, date locale aaaammjj (0 = sans date).
 * - [remindMin] : heure du rappel le jour de l'échéance, en minutes depuis minuit (-1 = aucun).
 * - [snoozeAt] : rappel repoussé (« Plus tard »), instant en ms (0 = non).
 * - [notified] : instant du dernier rappel déjà montré, pour ne pas le montrer deux fois.
 * - [anchor] : jour du mois voulu pour les répétitions mensuelles et annuelles (le 31 reste le 31 quand le mois le permet).
 * - [doneAt] : 0 = à faire.
 */
data class Task(
    val id: Long = 0,
    val listId: Long = 0,
    val title: String = "",
    val note: String = "",
    val dueDay: Int = 0,
    val remindMin: Int = -1,
    val snoozeAt: Long = 0,
    val notified: Long = 0,
    val repeat: Repeat = Repeat.NONE,
    val repeatEvery: Int = 1,
    val anchor: Int = 0,
    val doneAt: Long = 0,
    val created: Long = 0,
    val position: Int = 0,
) {
    val done get() = doneAt > 0
}

enum class Bucket(val label: String) { OVERDUE("En retard"), TODAY("Aujourd'hui"), UPCOMING("À venir"), NONE("Sans date"), DONE("Terminées") }

/** Dates, répétitions et rappels des tâches, en Kotlin pur (testé). Les jours sont des dates locales aaaammjj. */
object Tasks {
    const val HOUR = 3600_000L
    /** Au-delà, un rappel manqué (téléphone éteint) n'est plus montré seul mais dans un résumé. */
    const val LATE = 12 * HOUR

    // --- Jours ---

    fun day(y: Int, m: Int, d: Int) = y * 10000 + m * 100 + d
    fun year(day: Int) = day / 10000
    fun month(day: Int) = day / 100 % 100
    fun dom(day: Int) = day % 100

    /** Jours depuis le 1er janvier 1970 (calendrier grégorien, sans fuseau). */
    fun epochDay(day: Int): Long {
        val m = month(day); val d = dom(day)
        val y = year(day) - if (m <= 2) 1 else 0
        val era = Math.floorDiv(y, 400)
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468
    }

    fun fromEpochDay(e: Long): Int {
        val z = e + 719468
        val era = Math.floorDiv(z, 146097L)
        val doe = (z - era * 146097).toInt()
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = yoe + era.toInt() * 400 + if (m <= 2) 1 else 0
        return day(y, m, d)
    }

    fun addDays(day: Int, n: Int) = fromEpochDay(epochDay(day) + n)
    fun daysBetween(from: Int, to: Int) = (epochDay(to) - epochDay(from)).toInt()

    /** 0 = lundi … 6 = dimanche. */
    fun weekday(day: Int) = Math.floorMod(epochDay(day) + 3, 7L).toInt()

    fun leap(y: Int) = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
    fun monthLength(y: Int, m: Int) = when (m) { 2 -> if (leap(y)) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }

    fun today(now: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now }
        return day(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /** Instant du jour [day] à [minutes] heure locale (le changement d'heure est pris en compte). */
    fun at(day: Int, minutes: Int, tz: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(tz).apply {
            clear()
            set(year(day), month(day) - 1, dom(day), minutes / 60, minutes % 60, 0)
        }.timeInMillis

    fun minuteOfDay(now: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val c = Calendar.getInstance(tz).apply { timeInMillis = now }
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    // --- Vues ---

    fun bucket(t: Task, today: Int): Bucket = when {
        t.done -> Bucket.DONE
        t.dueDay == 0 -> Bucket.NONE
        t.dueDay < today -> Bucket.OVERDUE
        t.dueDay == today -> Bucket.TODAY
        else -> Bucket.UPCOMING
    }

    /** Ordre d'affichage : par échéance (sauf sans date), puis selon la position choisie à la main. */
    val order: Comparator<Task> = compareBy<Task>({ if (it.dueDay == 0) Int.MAX_VALUE else it.dueDay }, { it.position }, { it.created })

    // --- Répétitions ---

    /** Échéance suivante après [day]. Le 31 devient la fin du mois quand le mois est plus court ([anchor] le garde). */
    fun next(day: Int, repeat: Repeat, every: Int = 1, anchor: Int = 0): Int {
        val n = every.coerceAtLeast(1)
        val want = if (anchor in 1..31) anchor else dom(day)
        return when (repeat) {
            Repeat.NONE -> day
            Repeat.DAILY -> addDays(day, n)
            Repeat.WEEKLY -> addDays(day, 7 * n)
            Repeat.WEEKDAYS -> {
                var d = addDays(day, 1)
                while (weekday(d) >= 5) d = addDays(d, 1)
                d
            }
            Repeat.MONTHLY -> {
                val total = year(day) * 12 + (month(day) - 1) + n
                val y = total / 12; val m = total % 12 + 1
                day(y, m, minOf(want, monthLength(y, m)))
            }
            Repeat.YEARLY -> {
                val y = year(day) + n; val m = month(day)
                day(y, m, minOf(want, monthLength(y, m)))
            }
        }
    }

    /**
     * Cocher une tâche. Une tâche qui se répète n'est pas terminée : son échéance avance
     * (jusqu'à aujourd'hui au moins, si elle était en retard) et son rappel garde la même heure.
     */
    fun complete(t: Task, now: Long, today: Int): Task {
        if (t.repeat == Repeat.NONE) return t.copy(doneAt = now, snoozeAt = 0)
        val base = if (t.dueDay == 0) today else t.dueDay
        var d = next(base, t.repeat, t.repeatEvery, t.anchor)
        while (d < today) d = next(d, t.repeat, t.repeatEvery, t.anchor)
        return t.copy(dueDay = d, snoozeAt = 0, notified = 0)
    }

    // --- Rappels ---

    /** Instant du rappel (0 = aucun). */
    fun reminder(t: Task, tz: TimeZone = TimeZone.getDefault()): Long = when {
        t.snoozeAt > 0 -> t.snoozeAt
        t.dueDay > 0 && t.remindMin >= 0 -> at(t.dueDay, t.remindMin, tz)
        else -> 0
    }

    /** Rappel encore à montrer (0 = aucun). */
    fun pending(t: Task, tz: TimeZone = TimeZone.getDefault()): Long {
        if (t.done) return 0
        val r = reminder(t, tz)
        return if (r > 0 && r != t.notified) r else 0
    }

    /** Prochain rappel à programmer (0 = aucun). */
    fun soonest(tasks: List<Task>, now: Long, tz: TimeZone = TimeZone.getDefault()): Long =
        tasks.map { pending(it, tz) }.filter { it > now }.minOrNull() ?: 0

    /** Rappels arrivés : [first] à montrer un par un, [second] manqués depuis plus de 12 h. */
    fun due(tasks: List<Task>, now: Long, tz: TimeZone = TimeZone.getDefault()): Pair<List<Task>, List<Task>> {
        val arrived = tasks.filter { val p = pending(it, tz); p in 1..now }
        return arrived.partition { now - pending(it, tz) <= LATE }
    }

    /** « Plus tard » : dans une heure, ou demain à 9 h passé 21 h. */
    fun snooze(now: Long, tz: TimeZone = TimeZone.getDefault()): Long =
        if (minuteOfDay(now, tz) >= 21 * 60) at(addDays(today(now, tz), 1), 9 * 60, tz) else now + HOUR

    // --- Libellés ---

    private val days = arrayOf("lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim.")
    private val months = arrayOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")

    /** « mar. 9 déc. », avec l'année si ce n'est pas celle de [today]. */
    fun date(day: Int, today: Int): String {
        val s = "${days[weekday(day)]} ${dom(day)} ${months[month(day) - 1]}"
        return if (year(day) != year(today)) "$s ${year(day)}" else s
    }

    fun dueLabel(day: Int, today: Int): String {
        val diff = daysBetween(today, day)
        return when {
            diff == 0 -> "Aujourd'hui"
            diff == 1 -> "Demain"
            diff == -1 -> "Hier"
            diff < 0 -> "En retard de ${-diff} j"
            else -> date(day, today)
        }
    }

    fun time(minutes: Int) = "%d:%02d".format(minutes / 60, minutes % 60)

    fun repeatLabel(r: Repeat, every: Int): String {
        if (every <= 1 || r == Repeat.NONE || r == Repeat.WEEKDAYS) return r.label
        return when (r) {
            Repeat.DAILY -> "Tous les $every jours"
            Repeat.WEEKLY -> "Toutes les $every semaines"
            Repeat.MONTHLY -> "Tous les $every mois"
            Repeat.YEARLY -> "Tous les $every ans"
            else -> r.label
        }
    }
}

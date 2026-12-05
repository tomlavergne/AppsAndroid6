package fr.agenda.data

import java.util.Calendar
import java.util.TimeZone

/**
 * Jours en dates locales aaaammjj (Int), comme dans Tâches. Kotlin pur, testé.
 * Les semaines commencent le lundi.
 */
object Days {
    fun of(y: Int, m: Int, d: Int) = y * 10000 + m * 100 + d
    fun year(day: Int) = day / 10000
    fun month(day: Int) = day / 100 % 100
    fun dom(day: Int) = day % 100

    /** Jours depuis le 1er janvier 1970 (calendrier grégorien). */
    fun epochDay(day: Int): Long {
        var y = year(day).toLong()
        val m = month(day)
        val d = dom(day)
        if (m <= 2) y--
        val era = Math.floorDiv(y, 400L)
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    fun fromEpochDay(e: Long): Int {
        val z = e + 719468
        val era = Math.floorDiv(z, 146097L)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        val y = (yoe + era * 400 + if (m <= 2) 1 else 0).toInt()
        return of(y, m, d)
    }

    fun add(day: Int, n: Int) = fromEpochDay(epochDay(day) + n)
    fun between(from: Int, to: Int) = (epochDay(to) - epochDay(from)).toInt()

    /** 0 = lundi … 6 = dimanche. */
    fun weekday(day: Int) = Math.floorMod(epochDay(day) + 3, 7L).toInt()

    fun monday(day: Int) = add(day, -weekday(day))

    fun leap(y: Int) = (y % 4 == 0 && y % 100 != 0) || y % 400 == 0
    fun monthLength(y: Int, m: Int) = when (m) { 2 -> if (leap(y)) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }

    fun addMonths(day: Int, n: Int): Int {
        val total = year(day) * 12 + (month(day) - 1) + n
        val y = Math.floorDiv(total, 12)
        val m = Math.floorMod(total, 12) + 1
        return of(y, m, minOf(dom(day), monthLength(y, m)))
    }

    fun firstOfMonth(day: Int) = of(year(day), month(day), 1)

    /** Premier jour de la grille du mois (lundi de la semaine du 1er) ; la grille fait 6 semaines. */
    fun gridStart(day: Int) = monday(firstOfMonth(day))

    // --- Instants ---

    fun at(day: Int, minutes: Int = 0, tz: TimeZone = TimeZone.getDefault()): Long =
        Calendar.getInstance(tz).apply {
            clear()
            set(year(day), month(day) - 1, dom(day), minutes / 60, minutes % 60, 0)
        }.timeInMillis

    fun dayOf(ms: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val c = Calendar.getInstance(tz).apply { timeInMillis = ms }
        return of(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    fun minuteOf(ms: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val c = Calendar.getInstance(tz).apply { timeInMillis = ms }
        return c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    }

    fun today(tz: TimeZone = TimeZone.getDefault()) = dayOf(System.currentTimeMillis(), tz)

    // --- Libellés ---

    val MONTHS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
    val WEEKDAYS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
    val SHORT_WEEKDAYS = listOf("lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim.")
    val LETTERS = listOf("L", "M", "M", "J", "V", "S", "D")

    fun monthTitle(day: Int) = MONTHS[month(day) - 1].replaceFirstChar { it.uppercase() } + " " + year(day)

    /** « lundi 7 décembre » (et l'année si ce n'est pas celle de [today]). */
    fun long(day: Int, today: Int = 0): String {
        val base = "${WEEKDAYS[weekday(day)]} ${dom(day).let { if (it == 1) "1er" else it.toString() }} ${MONTHS[month(day) - 1]}"
        return if (today != 0 && year(day) != year(today)) "$base ${year(day)}" else base
    }

    /** « Aujourd'hui », « Demain », sinon la date longue avec une majuscule. */
    fun relative(day: Int, today: Int): String = when (between(today, day)) {
        0 -> "Aujourd'hui"
        1 -> "Demain"
        -1 -> "Hier"
        else -> long(day, today).replaceFirstChar { it.uppercase() }
    }

    /** « 7 déc. » */
    fun short(day: Int) = "${dom(day)} ${SHORT_MONTHS[month(day) - 1]}"

    val SHORT_MONTHS = listOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")

    fun time(minutes: Int) = "%d:%02d".format(minutes / 60, minutes % 60)

    /** Titre d'une semaine : « 7 – 13 déc. 2026 ». */
    fun weekTitle(monday: Int): String {
        val sunday = add(monday, 6)
        return if (month(monday) == month(sunday)) "${dom(monday)} – ${short(sunday)} ${year(sunday)}"
        else "${short(monday)} – ${short(sunday)} ${year(sunday)}"
    }
}

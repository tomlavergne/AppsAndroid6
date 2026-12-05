package fr.habitudes.data

import java.util.Calendar
import java.util.TimeZone

/**
 * Jours comptés depuis le 1er janvier 1970 (heure locale), sans java.time (absent avant Android 8).
 * Semaine du lundi (0) au dimanche (6).
 */
object Days {
    private const val DAY_MS = 86_400_000L

    /** Jour du calendrier → numéro de jour (algorithme « days from civil »). */
    fun of(y: Int, m: Int, d: Int): Int {
        val yy = if (m <= 2) y - 1 else y
        val era = Math.floorDiv(yy, 400)
        val yoe = yy - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }

    /** Numéro de jour → (année, mois 1-12, jour 1-31). */
    fun ymd(day: Int): Triple<Int, Int, Int> {
        val z = day + 719468
        val era = Math.floorDiv(z, 146097)
        val doe = z - era * 146097
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        return Triple(yoe + era * 400 + if (m <= 2) 1 else 0, m, d)
    }

    /** 0 = lundi … 6 = dimanche (le 1er janvier 1970 était un jeudi). */
    fun weekday(day: Int): Int = Math.floorMod(day + 3, 7)

    fun today(now: Long = System.currentTimeMillis(), tz: TimeZone = TimeZone.getDefault()): Int =
        Math.floorDiv(now + tz.getOffset(now), DAY_MS).toInt()

    /** Instant du jour [day] à [minute] (minutes depuis minuit), heure locale (changements d'heure compris). */
    fun at(day: Int, minute: Int, tz: TimeZone = TimeZone.getDefault()): Long {
        val (y, m, d) = ymd(day)
        return Calendar.getInstance(tz).apply {
            clear()
            set(y, m - 1, d, minute / 60, minute % 60, 0)
        }.timeInMillis
    }

    fun weekStart(day: Int) = day - weekday(day)

    fun monthStart(day: Int): Int = ymd(day).let { (y, m, _) -> of(y, m, 1) }

    fun monthLength(y: Int, m: Int): Int = if (m == 12) of(y + 1, 1, 1) - of(y, 12, 1) else of(y, m + 1, 1) - of(y, m, 1)

    fun monthEnd(day: Int): Int = ymd(day).let { (y, m, _) -> of(y, m, 1) + monthLength(y, m) - 1 }

    /** Le mois précédent ou suivant ([delta]) : son premier jour. */
    fun addMonths(day: Int, delta: Int): Int {
        val (y, m, _) = ymd(day)
        val total = y * 12 + (m - 1) + delta
        return of(Math.floorDiv(total, 12), Math.floorMod(total, 12) + 1, 1)
    }

    val LETTERS = listOf("L", "M", "M", "J", "V", "S", "D")
    private val WEEKDAYS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
    val MONTHS = listOf(
        "janvier", "février", "mars", "avril", "mai", "juin",
        "juillet", "août", "septembre", "octobre", "novembre", "décembre",
    )

    fun weekdayName(i: Int) = WEEKDAYS[i]

    fun monthTitle(day: Int): String = ymd(day).let { (y, m, _) -> "${MONTHS[m - 1].replaceFirstChar { it.uppercase() }} $y" }

    /** « lundi 7 décembre » */
    fun label(day: Int): String = ymd(day).let { (_, m, d) -> "${WEEKDAYS[weekday(day)]} ${if (d == 1) "1er" else d.toString()} ${MONTHS[m - 1]}" }

    fun time(minute: Int) = "${minute / 60}:${(minute % 60).toString().padStart(2, '0')}"
}

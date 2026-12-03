package fr.contacts.data

import java.util.Calendar

/** Dates des contacts (« 1985-03-14 », « --03-14 », « 19850314 ») et prochain anniversaire. Kotlin pur. */
object Birthdays {
    data class Day(val month: Int, val day: Int, val year: Int?)

    fun parse(raw: String?): Day? {
        val s = raw?.trim().orEmpty().substringBefore('T').substringBefore(' ')
        val m = Regex("^(\\d{4}|-)-?(\\d{2})-?(\\d{2})$").find(s)
            ?: Regex("^--(\\d{2})-?(\\d{2})$").find(s)?.let { r -> return day(null, r.groupValues[1], r.groupValues[2]) }
            ?: Regex("^(\\d{1,2})[/.](\\d{1,2})(?:[/.](\\d{4}))?$").find(s)?.let { r ->
                return day(r.groupValues[3].ifEmpty { null }, r.groupValues[2], r.groupValues[1])
            }
            ?: return null
        return day(m.groupValues[1].takeIf { it.length == 4 }, m.groupValues[2], m.groupValues[3])
    }

    private fun day(year: String?, month: String, day: String): Day? {
        val mo = month.toIntOrNull() ?: return null
        val d = day.toIntOrNull() ?: return null
        if (mo !in 1..12 || d !in 1..31) return null
        val y = year?.toIntOrNull()?.takeIf { it in 1800..2200 && it != 1604 } // 1604 : année « inconnue » de certains téléphones
        return Day(mo, d, y)
    }

    /** Date au format de la base : « 1985-03-14 » ou « --03-14 » sans année. */
    fun format(d: Day): String =
        (if (d.year != null) String.format(java.util.Locale.ROOT, "%04d", d.year) else "-") + String.format(java.util.Locale.ROOT, "-%02d-%02d", d.month, d.day)

    /** Jours avant le prochain anniversaire (0 = aujourd'hui) ; le 29 février tombe le 28 les autres années. */
    fun daysUntil(d: Day, today: Calendar): Int {
        val start = (today.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        fun on(year: Int): Calendar = (start.clone() as Calendar).apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.YEAR, year); set(Calendar.MONTH, d.month - 1)
            set(Calendar.DAY_OF_MONTH, minOf(d.day, getActualMaximum(Calendar.DAY_OF_MONTH)))
        }
        var next = on(start.get(Calendar.YEAR))
        if (next.before(start) && !sameDay(next, start)) next = on(start.get(Calendar.YEAR) + 1)
        return Math.round((next.timeInMillis - start.timeInMillis) / 86_400_000.0).toInt()
    }

    /** Âge atteint au prochain anniversaire, si l'année est connue. */
    fun ageAtNext(d: Day, today: Calendar): Int? {
        val y = d.year ?: return null
        val next = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, daysUntil(d, today)) }
        return (next.get(Calendar.YEAR) - y).takeIf { it in 0..150 }
    }

    private fun sameDay(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
}

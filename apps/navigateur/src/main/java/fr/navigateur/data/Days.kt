package fr.navigateur.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** En-têtes de l'historique : « Aujourd'hui », « Hier », « lundi 1 décembre ». Kotlin pur, testé sur JVM. */
object Days {
    fun label(time: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz, Locale.FRANCE).apply { timeInMillis = time }
        val today = Calendar.getInstance(tz, Locale.FRANCE).apply { timeInMillis = now }
        fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (same(c, today)) return "Aujourd'hui"
        today.add(Calendar.DAY_OF_MONTH, -1)
        if (same(c, today)) return "Hier"
        val pattern = if (c.get(Calendar.YEAR) == Calendar.getInstance(tz).apply { timeInMillis = now }.get(Calendar.YEAR)) "EEEE d MMMM" else "d MMMM yyyy"
        return SimpleDateFormat(pattern, Locale.FRANCE).apply { timeZone = tz }.format(Date(time)).replaceFirstChar { it.uppercase() }
    }

    /** Début du jour de [now] (pour « Effacer : aujourd'hui »). */
    fun startOfDay(now: Long, tz: TimeZone = TimeZone.getDefault()): Long = Calendar.getInstance(tz, Locale.FRANCE).apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

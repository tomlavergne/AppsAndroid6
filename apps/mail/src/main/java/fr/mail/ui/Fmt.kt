package fr.mail.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Dates et tailles affichées. */
object Fmt {
    private val fr = Locale.FRANCE

    /** Liste : « 14:03 » aujourd'hui, « hier », « 5 déc. » cette année, « 05/12/2024 » avant. */
    fun short(ms: Long, now: Long = System.currentTimeMillis()): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val t = Calendar.getInstance().apply { timeInMillis = now }
        return when {
            same(c, t) -> SimpleDateFormat("HH:mm", fr).format(Date(ms))
            same(c, t.apply { add(Calendar.DAY_OF_YEAR, -1) }) -> "hier"
            c.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR) -> SimpleDateFormat("d MMM", fr).format(Date(ms))
            else -> SimpleDateFormat("dd/MM/yyyy", fr).format(Date(ms))
        }
    }

    /** Message ouvert : « ven. 5 déc. 2026, 14:03 ». */
    fun long(ms: Long): String = SimpleDateFormat("EEE d MMM yyyy, HH:mm", fr).format(Date(ms))

    /** Citation : « le ven. 5 déc. 2026 à 14:03 ». */
    fun quote(ms: Long): String = SimpleDateFormat("EEE d MMM yyyy 'à' HH:mm", fr).format(Date(ms))

    private fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    fun size(b: Long): String = when {
        b < 1024 -> "$b o"
        b < 1024 * 1024 -> "${(b + 512) / 1024} Ko"
        else -> String.format(fr, "%.1f Mo", b / 1048576.0)
    }
}

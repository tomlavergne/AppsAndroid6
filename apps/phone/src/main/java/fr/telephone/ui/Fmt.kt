package fr.telephone.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Dates à la française (sans java.time, absent d'Android 6). */
object Fmt {
    private val FR = Locale.FRANCE

    private fun cal(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }

    private fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    fun time(ms: Long): String = SimpleDateFormat("HH:mm", FR).format(Date(ms))

    /** Liste des conversations : « 14:05 », « lun. », « 3 déc. », « 03/12/2024 ». */
    fun short(ms: Long): String {
        val now = Calendar.getInstance()
        val c = cal(ms)
        return when {
            sameDay(c, now) -> time(ms)
            now.timeInMillis - ms < 6 * 24 * 3600_000L && ms < now.timeInMillis -> SimpleDateFormat("EEE", FR).format(Date(ms))
            c.get(Calendar.YEAR) == now.get(Calendar.YEAR) -> SimpleDateFormat("d MMM", FR).format(Date(ms))
            else -> SimpleDateFormat("dd/MM/yyyy", FR).format(Date(ms))
        }
    }

    /** Séparateur de jour dans une conversation : « Aujourd'hui », « Hier », « mercredi 3 décembre ». */
    fun day(ms: Long): String {
        val now = Calendar.getInstance()
        val c = cal(ms)
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        return when {
            sameDay(c, now) -> "Aujourd'hui"
            sameDay(c, yesterday) -> "Hier"
            c.get(Calendar.YEAR) == now.get(Calendar.YEAR) -> SimpleDateFormat("EEEE d MMMM", FR).format(Date(ms))
            else -> SimpleDateFormat("EEEE d MMMM yyyy", FR).format(Date(ms))
        }
    }

    fun isSameDay(a: Long, b: Long) = sameDay(cal(a), cal(b))

    /** Date et heure complètes : « mer. 3 déc. 2025 à 14:05 ». */
    fun full(ms: Long): String = SimpleDateFormat("EEE d MMM yyyy 'à' HH:mm", FR).format(Date(ms))

    /** Échéance d'un envoi programmé : « aujourd'hui à 18:00 », « demain à 8:30 », « ven. 5 déc. à 9:00 ». */
    fun due(ms: Long): String {
        val now = Calendar.getInstance()
        val c = cal(ms)
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        return when {
            sameDay(c, now) -> "aujourd'hui à " + time(ms)
            sameDay(c, tomorrow) -> "demain à " + time(ms)
            else -> SimpleDateFormat("EEE d MMM 'à' HH:mm", FR).format(Date(ms))
        }
    }

    fun size(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 -> "$bytes o"
        bytes < 1024 * 1024 -> "${bytes / 1024} Ko"
        else -> String.format(FR, "%.1f Mo", bytes / 1048576.0)
    }

    /** Durée d'un appel : « 45 s », « 2 min 05 s », « 1 h 03 min ». */
    fun duration(seconds: Long): String = when {
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> String.format(FR, "%d min %02d s", seconds / 60, seconds % 60)
        else -> String.format(FR, "%d h %02d min", seconds / 3600, (seconds % 3600) / 60)
    }

    /** Chrono de l'écran d'appel : « 03:27 », « 1:03:27 ». */
    fun chrono(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) String.format(FR, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
        else String.format(FR, "%02d:%02d", s / 60, s % 60)
    }
}

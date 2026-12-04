package fr.horloge.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Un réveil. [days] : un bit par jour, lundi = bit 0 … dimanche = bit 6 ; 0 = une seule fois.
 * [ringtone] : adresse de la sonnerie, null = sonnerie de réveil du téléphone.
 * [snoozedUntil] : heure du rappel en cours (ms), 0 = aucun.
 */
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val days: Int = 0,
    val enabled: Boolean = true,
    val label: String = "",
    val ringtone: String? = null,
    val vibrate: Boolean = true,
    val progressive: Boolean = true,
    val snooze: Int = 10,
    val snoozedUntil: Long = 0,
)

/** Calculs des réveils : prochaine sonnerie, libellés. Kotlin pur, testé sur JVM. */
object Alarms {
    const val ALL_DAYS = 0b1111111
    const val WEEKDAYS = 0b0011111
    const val WEEKEND = 0b1100000
    val DAY_SHORT = arrayOf("L", "M", "M", "J", "V", "S", "D")
    private val DAY_NAMES = arrayOf("lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim.")

    /** Lundi = 0 … dimanche = 6. */
    fun dayIndex(c: Calendar) = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7

    /** Prochaine heure de sonnerie strictement après [now], selon l'heure et les jours (sans le rappel). */
    fun next(a: Alarm, now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val c = Calendar.getInstance(tz, Locale.FRANCE)
        c.timeInMillis = now
        c.set(Calendar.HOUR_OF_DAY, a.hour)
        c.set(Calendar.MINUTE, a.minute)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_MONTH, 1)
        if (a.days != 0) {
            var guard = 0
            while (a.days and (1 shl dayIndex(c)) == 0 && guard++ < 7) c.add(Calendar.DAY_OF_MONTH, 1)
            // add() garde l'heure locale : 7:00 reste 7:00 après un changement d'heure.
            c.set(Calendar.HOUR_OF_DAY, a.hour)
            c.set(Calendar.MINUTE, a.minute)
        }
        return c.timeInMillis
    }

    /** Prochaine sonnerie effective : le rappel en cours s'il y en a un, sinon l'heure prévue si le réveil est actif. */
    fun trigger(a: Alarm, now: Long, tz: TimeZone = TimeZone.getDefault()): Long? {
        val regular = if (a.enabled) next(a, now, tz) else null
        val snooze = a.snoozedUntil.takeIf { it > now }
        return listOfNotNull(regular, snooze).minOrNull()
    }

    /** Le réveil qui sonnera en premier, et quand. */
    fun soonest(list: List<Alarm>, now: Long, tz: TimeZone = TimeZone.getDefault()): Pair<Alarm, Long>? =
        list.mapNotNull { a -> trigger(a, now, tz)?.let { a to it } }.minByOrNull { it.second }

    /** Les réveils qui sonnent exactement à [at] (plusieurs à la même minute sonnent ensemble). */
    fun dueAt(list: List<Alarm>, at: Long, tz: TimeZone = TimeZone.getDefault()): List<Alarm> =
        list.filter { trigger(it, at - 1000, tz) == at }

    /** Après la sonnerie : un réveil unique se désactive, le rappel est consommé. */
    fun afterRing(a: Alarm): Alarm = a.copy(enabled = a.enabled && a.days != 0, snoozedUntil = 0)

    fun daysLabel(days: Int): String = when (days) {
        0 -> "Une fois"
        ALL_DAYS -> "Tous les jours"
        WEEKDAYS -> "En semaine"
        WEEKEND -> "Le week-end"
        else -> (0..6).filter { days and (1 shl it) != 0 }.joinToString(", ") { DAY_NAMES[it] }
    }

    fun time(h: Int, m: Int) = "%d:%02d".format(h, m)

    /** « dans 7 h 12 min », « dans 2 j 3 h », « dans moins d'une minute ». */
    fun inLabel(ms: Long): String {
        if (ms < 60_000) return "dans moins d'une minute"
        val totalMin = (ms + 59_999) / 60_000
        val d = totalMin / 1440
        val h = (totalMin % 1440) / 60
        val m = totalMin % 60
        return "dans " + when {
            d > 0 -> "$d j" + if (h > 0) " $h h" else ""
            h > 0 -> "$h h" + if (m > 0) " $m min" else ""
            else -> "$m min"
        }
    }

    /** « aujourd'hui à 7:00 », « demain à 7:00 », « lundi à 7:00 ». */
    fun whenLabel(at: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz, Locale.FRANCE).apply { timeInMillis = at }
        val today = Calendar.getInstance(tz, Locale.FRANCE).apply { timeInMillis = now }
        val time = time(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        fun sameDay(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        if (sameDay(c, today)) return "aujourd'hui à $time"
        today.add(Calendar.DAY_OF_MONTH, 1)
        if (sameDay(c, today)) return "demain à $time"
        val names = arrayOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
        return "${names[dayIndex(c)]} à $time"
    }

    fun write(list: List<Alarm>): String = JSONArray().apply {
        list.forEach {
            put(JSONObject().put("id", it.id).put("h", it.hour).put("m", it.minute).put("days", it.days).put("on", it.enabled)
                .put("label", it.label).put("ring", it.ringtone ?: "").put("vib", it.vibrate).put("prog", it.progressive)
                .put("snooze", it.snooze).put("snoozed", it.snoozedUntil))
        }
    }.toString()

    fun read(json: String?): List<Alarm> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Alarm(
                o.getInt("id"), o.getInt("h"), o.getInt("m"), o.optInt("days"), o.optBoolean("on", true), o.optString("label"),
                o.optString("ring").ifEmpty { null }, o.optBoolean("vib", true), o.optBoolean("prog", true),
                o.optInt("snooze", 10), o.optLong("snoozed"),
            )
        }
    }.getOrDefault(emptyList())

    /** Tri de la liste : par heure de la journée. */
    fun sorted(list: List<Alarm>) = list.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))
}

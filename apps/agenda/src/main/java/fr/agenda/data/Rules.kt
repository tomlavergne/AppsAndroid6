package fr.agenda.data

import java.util.TimeZone

/** Fréquences proposées dans l'éditeur. */
enum class Freq(val rrule: String?, val label: String, val unit: String) {
    NONE(null, "Jamais", ""),
    DAILY("DAILY", "Chaque jour", "jours"),
    WEEKLY("WEEKLY", "Chaque semaine", "semaines"),
    MONTHLY("MONTHLY", "Chaque mois", "mois"),
    YEARLY("YEARLY", "Chaque année", "ans"),
}

/**
 * Règle de répétition simple : fréquence, intervalle, fin (jour aaaammjj inclus) ou nombre de fois.
 * [custom] : la règle d'origine est plus riche que ce que l'éditeur sait modifier (BYDAY…).
 */
data class Rule(
    val freq: Freq = Freq.NONE,
    val interval: Int = 1,
    val untilDay: Int = 0,
    val count: Int = 0,
    val custom: String? = null,
)

/** RRULE ↔ [Rule] et libellés en français. Kotlin pur, testé. */
object Rules {
    fun parse(rrule: String?): Rule {
        if (rrule.isNullOrBlank()) return Rule()
        val parts = rrule.removePrefix("RRULE:").split(';').filter { '=' in it }
            .associate { it.substringBefore('=').uppercase() to it.substringAfter('=') }
        val freq = Freq.entries.firstOrNull { it.rrule == parts["FREQ"]?.uppercase() } ?: return Rule(custom = rrule)
        val simple = parts.keys.all { it in setOf("FREQ", "INTERVAL", "UNTIL", "COUNT", "WKST") }
        val until = parts["UNTIL"]?.takeIf { it.length >= 8 }?.let { u ->
            val utc = u.endsWith("Z")
            if (utc && u.length >= 15) {
                // Fin en UTC : jour local correspondant.
                Days.dayOf(Days.at(Days.of(u.substring(0, 4).toInt(), u.substring(4, 6).toInt(), u.substring(6, 8).toInt()),
                    u.substring(9, 11).toInt() * 60 + u.substring(11, 13).toInt(), TimeZone.getTimeZone("UTC")))
            } else Days.of(u.substring(0, 4).toInt(), u.substring(4, 6).toInt(), u.substring(6, 8).toInt())
        } ?: 0
        return Rule(
            freq = freq,
            interval = parts["INTERVAL"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1,
            untilDay = until,
            count = parts["COUNT"]?.toIntOrNull() ?: 0,
            custom = if (simple) null else rrule,
        )
    }

    /** RRULE pour le calendrier d'Android ; null = pas de répétition. */
    fun build(r: Rule, allDay: Boolean, tz: TimeZone = TimeZone.getDefault()): String? {
        r.custom?.let { return it }
        val f = r.freq.rrule ?: return null
        val sb = StringBuilder("FREQ=").append(f).append(";WKST=MO")
        if (r.interval > 1) sb.append(";INTERVAL=").append(r.interval)
        when {
            r.untilDay > 0 && allDay -> sb.append(";UNTIL=").append("%08d".format(r.untilDay))
            r.untilDay > 0 -> {
                // Jusqu'à la fin du jour choisi, heure locale, écrit en UTC.
                val end = Days.at(Days.add(r.untilDay, 1), 0, tz) - 1000
                val d = Days.dayOf(end, TimeZone.getTimeZone("UTC"))
                val m = Days.minuteOf(end, TimeZone.getTimeZone("UTC"))
                sb.append(";UNTIL=%08dT%02d%02d59Z".format(d, m / 60, m % 60))
            }
            r.count > 0 -> sb.append(";COUNT=").append(r.count)
        }
        return sb.toString()
    }

    fun label(r: Rule): String {
        if (r.custom != null) return "Répétition personnalisée"
        if (r.freq == Freq.NONE) return "Ne se répète pas"
        val base = if (r.interval <= 1) r.freq.label else "Tous les ${r.interval} ${r.freq.unit}"
        return when {
            r.untilDay > 0 -> "$base, jusqu'au ${Days.short(r.untilDay)} ${Days.year(r.untilDay)}"
            r.count > 0 -> "$base, ${r.count} fois"
            else -> base
        }
    }

    fun label(rrule: String?) = label(parse(rrule))

    /** Rappels proposés (minutes avant le début). */
    val REMINDERS = listOf(0, 5, 10, 15, 30, 60, 120, 1440, 2880, 10080)

    fun reminderLabel(min: Int, allDay: Boolean = false): String = when {
        allDay && min == 0 -> "Le jour même à minuit"
        min == 0 -> "Au début"
        min < 60 -> "$min min avant"
        min % 10080 == 0 -> if (min == 10080) "1 semaine avant" else "${min / 10080} semaines avant"
        min % 1440 == 0 -> if (min == 1440) "La veille" else "${min / 1440} jours avant"
        min % 60 == 0 -> "${min / 60} h avant"
        else -> "${min / 60} h ${min % 60} avant"
    }
}

package fr.horloge.data

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Une ville des horloges du monde. */
data class City(val name: String, val zone: String)

/** Horloges du monde, durées du minuteur et du chronomètre. Kotlin pur, testé sur JVM. */
object Clocks {
    val cities = listOf(
        City("Paris", "Europe/Paris"), City("Londres", "Europe/London"), City("Lisbonne", "Europe/Lisbon"),
        City("Madrid", "Europe/Madrid"), City("Berlin", "Europe/Berlin"), City("Rome", "Europe/Rome"),
        City("Bruxelles", "Europe/Brussels"), City("Genève", "Europe/Zurich"), City("Amsterdam", "Europe/Amsterdam"),
        City("Athènes", "Europe/Athens"), City("Istanbul", "Europe/Istanbul"), City("Moscou", "Europe/Moscow"),
        City("Helsinki", "Europe/Helsinki"), City("Stockholm", "Europe/Stockholm"), City("Varsovie", "Europe/Warsaw"),
        City("Dublin", "Europe/Dublin"), City("Reykjavik", "Atlantic/Reykjavik"), City("Açores", "Atlantic/Azores"),
        City("Canaries", "Atlantic/Canary"), City("Casablanca", "Africa/Casablanca"), City("Alger", "Africa/Algiers"),
        City("Tunis", "Africa/Tunis"), City("Dakar", "Africa/Dakar"), City("Abidjan", "Africa/Abidjan"),
        City("Le Caire", "Africa/Cairo"), City("Nairobi", "Africa/Nairobi"), City("Johannesburg", "Africa/Johannesburg"),
        City("La Réunion", "Indian/Reunion"), City("Maurice", "Indian/Mauritius"), City("Mayotte", "Indian/Mayotte"),
        City("Dubaï", "Asia/Dubai"), City("Jérusalem", "Asia/Jerusalem"), City("Téhéran", "Asia/Tehran"),
        City("Bombay", "Asia/Kolkata"), City("Katmandou", "Asia/Kathmandu"), City("Bangkok", "Asia/Bangkok"),
        City("Hô Chi Minh-Ville", "Asia/Ho_Chi_Minh"), City("Singapour", "Asia/Singapore"), City("Pékin", "Asia/Shanghai"),
        City("Hong Kong", "Asia/Hong_Kong"), City("Séoul", "Asia/Seoul"), City("Tokyo", "Asia/Tokyo"),
        City("Perth", "Australia/Perth"), City("Sydney", "Australia/Sydney"), City("Nouméa", "Pacific/Noumea"),
        City("Auckland", "Pacific/Auckland"), City("Papeete", "Pacific/Tahiti"), City("Honolulu", "Pacific/Honolulu"),
        City("Anchorage", "America/Anchorage"), City("Los Angeles", "America/Los_Angeles"), City("Denver", "America/Denver"),
        City("Mexico", "America/Mexico_City"), City("Chicago", "America/Chicago"), City("New York", "America/New_York"),
        City("Montréal", "America/Toronto"), City("Saint-Pierre-et-Miquelon", "America/Miquelon"),
        City("Pointe-à-Pitre", "America/Guadeloupe"), City("Fort-de-France", "America/Martinique"),
        City("Cayenne", "America/Cayenne"), City("Bogota", "America/Bogota"), City("Lima", "America/Lima"),
        City("Santiago", "America/Santiago"), City("Buenos Aires", "America/Argentina/Buenos_Aires"),
        City("São Paulo", "America/Sao_Paulo"),
    ).sortedBy { it.name }

    /** Recherche sans accents ni majuscules, au début des mots. */
    fun search(query: String): List<City> {
        val q = fold(query.trim())
        if (q.isEmpty()) return cities
        return cities.filter { c -> fold(c.name).split(' ', '-').any { it.startsWith(q) } || fold(c.name).startsWith(q) }
    }

    private fun fold(s: String) = java.text.Normalizer.normalize(s.lowercase(Locale.FRANCE), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "")

    /** Décalage d'une ville par rapport à l'heure locale : « +5 h », « −1 h 30 », « Même heure ». */
    fun offset(zone: TimeZone, local: TimeZone, now: Long): String {
        val diffMin = (zone.getOffset(now) - local.getOffset(now)) / 60_000
        if (diffMin == 0) return "Même heure"
        val sign = if (diffMin > 0) "+" else "−"
        val a = kotlin.math.abs(diffMin)
        return sign + "${a / 60} h" + if (a % 60 != 0) " ${a % 60}" else ""
    }

    /** « Aujourd'hui », « Demain » ou « Hier » pour la date de la ville. */
    fun dayLabel(zone: TimeZone, local: TimeZone, now: Long): String {
        fun key(tz: TimeZone) = Calendar.getInstance(tz, Locale.FRANCE).apply { timeInMillis = now }.let {
            it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR)
        }
        val d = key(zone) - key(local)
        return when {
            d == 0 -> "Aujourd'hui"
            d > 0 -> "Demain"
            else -> "Hier"
        }
    }

    /** Minuteur : « 5:00 », « 1:02:03 » ; les secondes sont arrondies au-dessus (le minuteur affiche 0:01 jusqu'au bout). */
    fun timer(ms: Long): String {
        val s = (ms.coerceAtLeast(0) + 999) / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** Chronomètre : « 01:02,34 », « 1:02:03,45 ». */
    fun chrono(ms: Long): String {
        val cs = ms.coerceAtLeast(0) / 10
        val h = cs / 360_000
        val m = (cs % 360_000) / 6000
        val s = (cs % 6000) / 100
        val c = cs % 100
        return if (h > 0) "%d:%02d:%02d,%02d".format(h, m, s, c) else "%02d:%02d,%02d".format(m, s, c)
    }

    /**
     * Tours : à partir des temps cumulés à chaque tour, durée de chaque tour,
     * avec l'index du meilleur et du moins bon (s'il y a au moins deux tours).
     */
    data class LapStats(val durations: List<Long>, val best: Int, val worst: Int)

    fun laps(splits: List<Long>): LapStats {
        val d = splits.mapIndexed { i, t -> t - (if (i == 0) 0 else splits[i - 1]) }
        if (d.size < 2) return LapStats(d, -1, -1)
        return LapStats(d, d.indices.minByOrNull { d[it] }!!, d.indices.maxByOrNull { d[it] }!!)
    }
}

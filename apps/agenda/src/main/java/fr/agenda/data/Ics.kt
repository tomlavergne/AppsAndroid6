package fr.agenda.data

import java.util.Calendar
import java.util.TimeZone

/** Un événement lu dans un fichier iCalendar (.ics). Heures en ms ; jour entier = minuit UTC. */
data class IcsEvent(
    val uid: String,
    val title: String,
    val description: String,
    val location: String,
    val start: Long,
    val end: Long,
    val allDay: Boolean,
    /** Fuseau de l'événement (« UTC » pour un jour entier). */
    val tz: String,
    /** Règle de répétition (RRULE), telle quelle. */
    val rrule: String? = null,
    /** Occurrences retirées (début de chaque occurrence, en ms). */
    val exdates: List<Long> = emptyList(),
) {
    val durationMs get() = end - start
}

/**
 * Lecture des fichiers iCalendar (RFC 5545) : abonnements et imports. Kotlin pur, testé.
 * Seuls les VEVENT sont lus. Une occurrence modifiée (RECURRENCE-ID) devient un événement à part,
 * retirée de la série ; une occurrence annulée est seulement retirée.
 */
object Ics {
    class Invalid(message: String) : Exception(message)

    private data class Prop(val name: String, val params: Map<String, String>, val value: String)

    fun parse(text: String, defaultTz: TimeZone = TimeZone.getDefault()): List<IcsEvent> {
        if (!text.contains("BEGIN:VCALENDAR", ignoreCase = true)) throw Invalid("Ce fichier n'est pas un agenda iCalendar (.ics).")
        val lines = unfold(text)
        val raw = ArrayList<List<Prop>>()
        var current: ArrayList<Prop>? = null
        var depth = 0 // composants imbriqués dans un VEVENT (VALARM…)
        for (line in lines) {
            val p = prop(line) ?: continue
            when {
                p.name == "BEGIN" && p.value.equals("VEVENT", true) -> { current = ArrayList(); depth = 0 }
                p.name == "BEGIN" && current != null -> depth++
                p.name == "END" && p.value.equals("VEVENT", true) -> { current?.let { raw += it }; current = null }
                p.name == "END" && current != null -> depth--
                current != null && depth == 0 -> current += p
            }
        }
        // Événements, puis rattachement des occurrences modifiées à leur série.
        data class Parsed(val e: IcsEvent, val recurrenceId: Long?, val cancelled: Boolean)
        val parsed = raw.mapNotNull { props -> runCatching { event(props, defaultTz) }.getOrNull() }
            .map { (e, rid, cancelled) -> Parsed(e, rid, cancelled) }
        val masters = parsed.filter { it.recurrenceId == null && !it.cancelled }.map { it.e }.toMutableList()
        val out = ArrayList<IcsEvent>()
        for (p in parsed.filter { it.recurrenceId != null }) {
            val i = masters.indexOfFirst { it.uid == p.e.uid && it.rrule != null }
            if (i >= 0) masters[i] = masters[i].copy(exdates = masters[i].exdates + p.recurrenceId!!)
            if (!p.cancelled) out += p.e.copy(uid = "${p.e.uid}#${p.recurrenceId}")
        }
        return masters + out
    }

    private fun unfold(text: String): List<String> {
        val out = ArrayList<String>()
        for (l in text.replace("\r\n", "\n").replace('\r', '\n').split('\n')) {
            if ((l.startsWith(" ") || l.startsWith("\t")) && out.isNotEmpty()) out[out.size - 1] = out.last() + l.substring(1)
            else if (l.isNotEmpty()) out += l
        }
        return out
    }

    /** « NOM;P=V;P2="V:2":valeur » */
    private fun prop(line: String): Prop? {
        var quoted = false
        var colon = -1
        for ((i, c) in line.withIndex()) {
            if (c == '"') quoted = !quoted
            if (c == ':' && !quoted) { colon = i; break }
        }
        if (colon < 0) return null
        val head = line.substring(0, colon).split(';')
        val params = head.drop(1).mapNotNull {
            val k = it.substringBefore('=', "")
            if (k.isEmpty()) null else k.uppercase() to it.substringAfter('=').trim('"')
        }.toMap()
        return Prop(head[0].uppercase().substringAfter('.'), params, line.substring(colon + 1))
    }

    private fun text(v: String) = buildString {
        var i = 0
        while (i < v.length) {
            val c = v[i]
            if (c == '\\' && i + 1 < v.length) {
                when (val n = v[i + 1]) { 'n', 'N' -> append('\n'); else -> append(n) }
                i += 2
            } else { append(c); i++ }
        }
    }.trim()

    private fun event(props: List<Prop>, defaultTz: TimeZone): Triple<IcsEvent, Long?, Boolean> {
        fun one(name: String) = props.firstOrNull { it.name == name }
        val startProp = one("DTSTART") ?: throw Invalid("DTSTART")
        val (start, allDay, tz) = time(startProp, defaultTz)
        val end = one("DTEND")?.let { time(it, defaultTz).first }
            ?: one("DURATION")?.let { start + duration(it.value) }
            ?: (start + if (allDay) DAY else 0)
        val exdates = props.filter { it.name == "EXDATE" }.flatMap { p ->
            p.value.split(',').mapNotNull { v -> runCatching { time(p.copy(value = v.trim()), defaultTz).first }.getOrNull() }
        }
        val e = IcsEvent(
            uid = one("UID")?.value?.trim().orEmpty(),
            title = one("SUMMARY")?.let { text(it.value) }.orEmpty().ifEmpty { "(Sans titre)" },
            description = one("DESCRIPTION")?.let { text(it.value) }.orEmpty(),
            location = one("LOCATION")?.let { text(it.value) }.orEmpty(),
            start = start,
            end = maxOf(end, start),
            allDay = allDay,
            tz = tz,
            rrule = one("RRULE")?.value?.trim()?.takeIf { it.isNotEmpty() },
            exdates = exdates,
        )
        val rid = one("RECURRENCE-ID")?.let { time(it, defaultTz).first }
        val cancelled = one("STATUS")?.value.equals("CANCELLED", true)
        return Triple(e, rid, cancelled)
    }

    const val DAY = 86_400_000L

    /** (instant, jour entier ?, fuseau) d'une propriété de date. */
    private fun time(p: Prop, defaultTz: TimeZone): Triple<Long, Boolean, String> {
        val v = p.value.trim()
        val date = p.params["VALUE"].equals("DATE", true) || (v.length == 8 && v.all { it.isDigit() })
        if (date) {
            if (v.length < 8) throw Invalid("date")
            return Triple(Days.at(Days.of(v.substring(0, 4).toInt(), v.substring(4, 6).toInt(), v.substring(6, 8).toInt()), 0, UTC), true, "UTC")
        }
        if (v.length < 15 || v[8] != 'T') throw Invalid("date")
        val tz = when {
            v.endsWith("Z") -> UTC
            p.params["TZID"] != null -> zone(p.params.getValue("TZID")) ?: defaultTz
            else -> defaultTz
        }
        val c = Calendar.getInstance(tz).apply {
            clear()
            set(v.substring(0, 4).toInt(), v.substring(4, 6).toInt() - 1, v.substring(6, 8).toInt(),
                v.substring(9, 11).toInt(), v.substring(11, 13).toInt(), v.substring(13, 15).toInt())
        }
        return Triple(c.timeInMillis, false, tz.id)
    }

    private val UTC: TimeZone = TimeZone.getTimeZone("UTC")
    private val known by lazy { TimeZone.getAvailableIDs().toSet() }

    /** Noms de fuseaux Windows (Outlook) les plus courants en France et autour. */
    private val WINDOWS = mapOf(
        "Romance Standard Time" to "Europe/Paris",
        "W. Europe Standard Time" to "Europe/Berlin",
        "Central Europe Standard Time" to "Europe/Budapest",
        "Central European Standard Time" to "Europe/Warsaw",
        "GMT Standard Time" to "Europe/London",
        "Greenwich Standard Time" to "Atlantic/Reykjavik",
        "UTC" to "UTC",
        "Eastern Standard Time" to "America/New_York",
        "Pacific Standard Time" to "America/Los_Angeles",
    )

    /** Fuseau connu d'après un TZID, même préfixé (« /mozilla.org/…/Europe/Paris ») ; null sinon. */
    fun zone(id: String): TimeZone? {
        val clean = id.trim().trim('"')
        WINDOWS[clean]?.let { return TimeZone.getTimeZone(it) }
        val parts = clean.split('/').filter { it.isNotEmpty() }
        for (i in parts.indices) {
            val candidate = parts.drop(i).joinToString("/")
            if (candidate in known) return TimeZone.getTimeZone(candidate)
        }
        return null
    }

    /** Durée « P1D », « PT1H30M », « P1W », « -PT15M » en ms. */
    fun duration(v: String): Long {
        val m = Regex("([+-])?P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?").matchEntire(v.trim()) ?: throw Invalid("durée")
        fun g(i: Int) = m.groupValues[i].toLongOrNull() ?: 0
        val ms = ((g(2) * 7 + g(3)) * 86400 + g(4) * 3600 + g(5) * 60 + g(6)) * 1000
        return if (m.groupValues[1] == "-") -ms else ms
    }

    /** Liste d'exceptions au format du calendrier d'Android (instants UTC séparés par des virgules). */
    fun exdate(list: List<Long>): String? {
        if (list.isEmpty()) return null
        return list.sorted().joinToString(",") { ms ->
            val c = Calendar.getInstance(UTC).apply { timeInMillis = ms }
            "%04d%02d%02dT%02d%02d%02dZ".format(
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH),
                c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND),
            )
        }
    }

    /** Durée RFC 5545 pour le calendrier d'Android (événements répétés) : « P86400S ». */
    fun providerDuration(ms: Long, allDay: Boolean): String =
        if (allDay) "P${maxOf(1, (ms + DAY - 1) / DAY)}D" else "P${maxOf(0, ms / 1000)}S"
}

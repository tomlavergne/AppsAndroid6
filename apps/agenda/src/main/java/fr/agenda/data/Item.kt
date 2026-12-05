package fr.agenda.data

/** D'où vient un élément affiché dans l'agenda. */
enum class Kind { EVENT, TASK, HOLIDAY, BIRTHDAY }

/**
 * Un élément à afficher : occurrence d'un événement, tâche à échéance, jour férié ou anniversaire.
 * [startDay]/[endDay] : jours locaux couverts (inclus). [startMin]/[endMin] : minutes depuis minuit
 * le premier et le dernier jour (sans objet pour un jour entier).
 */
data class Item(
    val kind: Kind,
    val title: String,
    val startDay: Int,
    val endDay: Int = startDay,
    val allDay: Boolean = true,
    val startMin: Int = 0,
    val endMin: Int = 0,
    val color: Int = 0,
    val location: String = "",
    /** Événement : id de l'événement ; tâche : id de la tâche. */
    val id: Long = 0,
    /** Événement : début de l'occurrence (ms), pour la retrouver. */
    val begin: Long = 0,
    val end: Long = 0,
    val calendarId: Long = 0,
    val done: Boolean = false,
    val repeats: Boolean = false,
) {
    fun covers(day: Int) = day in startDay..endDay

    /** Ordre dans une journée : fériés, anniversaires, événements d'un jour entier, tâches, puis par heure. */
    fun sortKey(day: Int): Long =
        if (kind == Kind.EVENT && !allDay) 10_000L + (if (day == startDay) startMin else 0)
        else when (kind) { Kind.HOLIDAY -> 0L; Kind.BIRTHDAY -> 1L; Kind.EVENT -> 2L; Kind.TASK -> 3L }
}

object Items {
    /** Éléments d'un jour, dans l'ordre d'affichage. */
    fun ofDay(items: List<Item>, day: Int) = items.filter { it.covers(day) }.sortedWith(compareBy({ it.sortKey(day) }, { it.title.lowercase() }))

    /** Libellé horaire d'un élément pour un jour donné : « Toute la journée », « 14:00 – 15:30 »… */
    fun timeLabel(i: Item, day: Int): String = when {
        i.kind == Kind.TASK -> "Tâche"
        i.kind == Kind.HOLIDAY -> "Jour férié"
        i.kind == Kind.BIRTHDAY -> "Anniversaire"
        i.allDay -> if (i.startDay != i.endDay) "Toute la journée (${Days.between(i.startDay, day) + 1}/${Days.between(i.startDay, i.endDay) + 1})" else "Toute la journée"
        i.startDay == i.endDay -> if (i.startMin == i.endMin) Days.time(i.startMin) else "${Days.time(i.startMin)} – ${Days.time(i.endMin)}"
        day == i.startDay -> "À partir de ${Days.time(i.startMin)}"
        day == i.endDay -> "Jusqu'à ${Days.time(i.endMin)}"
        else -> "Toute la journée"
    }
}

/**
 * Placement des événements d'une journée en colonnes dans la vue Semaine : deux événements qui se
 * chevauchent sont côte à côte. Kotlin pur, testé.
 */
object Columns {
    data class Slot(val index: Int, val column: Int, val columns: Int)

    /** [spans] : (début, fin) en minutes ; renvoie la colonne et le nombre de colonnes de chaque élément. */
    fun place(spans: List<Pair<Int, Int>>): List<Slot> {
        val order = spans.indices.sortedWith(compareBy({ spans[it].first }, { -spans[it].second }))
        val out = arrayOfNulls<Slot>(spans.size)
        var group = ArrayList<Int>()
        var colEnds = ArrayList<Int>()
        var groupEnd = Int.MIN_VALUE
        val cols = IntArray(spans.size)
        fun flush() {
            group.forEach { out[it] = Slot(it, cols[it], colEnds.size) }
            group = ArrayList(); colEnds = ArrayList(); groupEnd = Int.MIN_VALUE
        }
        for (i in order) {
            val (s, e0) = spans[i]
            val e = maxOf(e0, s + 15) // un événement très court occupe au moins un quart d'heure
            if (group.isNotEmpty() && s >= groupEnd) flush()
            val free = colEnds.indexOfFirst { it <= s }
            val c = if (free >= 0) free else colEnds.size.also { colEnds.add(0) }
            colEnds[c] = e
            cols[i] = c
            group.add(i)
            groupEnd = maxOf(groupEnd, e)
        }
        flush()
        return out.map { it!! }
    }
}

/** Anniversaires des contacts. Kotlin pur, testé. */
object Birthdays {
    /** Date d'un anniversaire (« 1990-05-12 », « --05-12 », « 19900512 ») : (année ou 0, mois, jour). */
    fun parse(s: String?): Triple<Int, Int, Int>? {
        val t = s?.trim() ?: return null
        Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})").find(t)?.let { m ->
            return Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()).takeIf { valid(it) }
        }
        Regex("^--(\\d{1,2})-?(\\d{1,2})").find(t)?.let { m ->
            return Triple(0, m.groupValues[1].toInt(), m.groupValues[2].toInt()).takeIf { valid(it) }
        }
        Regex("^(\\d{4})(\\d{2})(\\d{2})$").find(t)?.let { m ->
            return Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()).takeIf { valid(it) }
        }
        return null
    }

    private fun valid(d: Triple<Int, Int, Int>) = d.second in 1..12 && d.third in 1..31

    /** Jours d'anniversaire entre [from] et [to] ; le 29 février tombe le 28 les autres années. */
    fun between(name: String, date: Triple<Int, Int, Int>, from: Int, to: Int): List<Pair<Int, String>> =
        (Days.year(from)..Days.year(to)).mapNotNull { y ->
            val d = minOf(date.third, Days.monthLength(y, date.second))
            val day = Days.of(y, date.second, d)
            if (day !in from..to) return@mapNotNull null
            val age = if (date.first in 1..y) y - date.first else 0
            day to if (age > 0) "$name ($age ans)" else name
        }
}

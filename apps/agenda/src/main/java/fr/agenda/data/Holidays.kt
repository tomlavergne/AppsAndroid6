package fr.agenda.data

/** Les 11 jours fériés nationaux français, calculés sans Internet. Kotlin pur, testé. */
object Holidays {
    /** Dimanche de Pâques (algorithme de Meeus/Jones/Butcher, calendrier grégorien). */
    fun easter(y: Int): Int {
        val a = y % 19
        val b = y / 100
        val c = y % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return Days.of(y, month, day)
    }

    /** Jours fériés de l'année [y] : (jour aaaammjj, nom), dans l'ordre. */
    fun of(y: Int): List<Pair<Int, String>> {
        val e = easter(y)
        return listOf(
            Days.of(y, 1, 1) to "Jour de l'an",
            Days.add(e, 1) to "Lundi de Pâques",
            Days.of(y, 5, 1) to "Fête du Travail",
            Days.of(y, 5, 8) to "Victoire 1945",
            Days.add(e, 39) to "Ascension",
            Days.add(e, 50) to "Lundi de Pentecôte",
            Days.of(y, 7, 14) to "Fête nationale",
            Days.of(y, 8, 15) to "Assomption",
            Days.of(y, 11, 1) to "Toussaint",
            Days.of(y, 11, 11) to "Armistice 1918",
            Days.of(y, 12, 25) to "Noël",
        ).sortedBy { it.first }
    }

    /** Jours fériés entre [from] et [to] inclus. */
    fun between(from: Int, to: Int): List<Pair<Int, String>> =
        (Days.year(from)..Days.year(to)).flatMap { of(it) }.filter { it.first in from..to }
}

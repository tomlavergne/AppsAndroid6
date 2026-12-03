package fr.telephone.data

import java.util.Calendar

/** Regroupement du journal : « Alice (3) » pour trois appels de suite le même jour. Kotlin pur. */
object Grouping {
    fun sameDay(a: Long, b: Long): Boolean {
        val ca = Calendar.getInstance().apply { timeInMillis = a }
        val cb = Calendar.getInstance().apply { timeInMillis = b }
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }

    private fun sameNumber(a: CallEntry, b: CallEntry) =
        if (a.hidden || b.hidden) a.hidden && b.hidden else Phone.same(a.number, b.number)

    /** [calls] du plus récent au plus ancien ; un autre numéro intercalé coupe le groupe. */
    fun group(calls: List<CallEntry>): List<CallGroup> {
        val out = ArrayList<CallGroup>()
        var current = ArrayList<CallEntry>()
        for (c in calls) {
            val head = current.firstOrNull()
            if (head != null && (!sameNumber(head, c) || !sameDay(head.date, c.date))) {
                out += CallGroup(current)
                current = ArrayList()
            }
            current += c
        }
        if (current.isNotEmpty()) out += CallGroup(current)
        return out
    }

    fun isMissed(c: CallEntry) = c.type == CallEntry.MISSED

    /** Filtre « Manqués » : seuls les appels manqués, regroupés entre eux. */
    fun missed(calls: List<CallEntry>) = group(calls.filter(::isMissed))
}

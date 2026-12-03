package fr.contacts.data

/** Doublons : même numéro, même e-mail ou même nom (sans accents ni casse). Kotlin pur. */
object Duplicates {
    class Entry(val id: Long, val name: String, val numbers: List<String>, val emails: List<String>)

    /** Groupes d'au moins deux contacts, dans l'ordre de [entries]. */
    fun find(entries: List<Entry>): List<List<Long>> {
        val parent = HashMap<Long, Long>()
        fun root(x: Long): Long {
            var r = x
            while (parent[r] != r) r = parent[r]!!
            var c = x
            while (parent[c] != r) { val n = parent[c]!!; parent[c] = r; c = n }
            return r
        }
        fun union(a: Long, b: Long) { val ra = root(a); val rb = root(b); if (ra != rb) parent[rb] = ra }
        entries.forEach { parent[it.id] = it.id }
        val seen = HashMap<String, Long>()
        for (e in entries) {
            val keys = buildList {
                Names.fold(e.name).replace(Regex("[^a-z0-9]+"), " ").trim().split(' ').filter { it.isNotEmpty() }.sorted()
                    .joinToString(" ").takeIf { it.length >= 2 && it.any(Char::isLetter) }?.let { add("n:$it") }
                e.numbers.map { Phone.normalize(it) }.filter { n -> n.count { it.isDigit() } >= 6 }.forEach { add("p:$it") }
                e.emails.map { it.trim().lowercase() }.filter { '@' in it }.forEach { add("e:$it") }
            }
            for (k in keys) {
                val other = seen[k]
                if (other == null) seen[k] = e.id else union(other, e.id)
            }
        }
        return entries.groupBy { root(it.id) }.values.filter { it.size > 1 }.map { g -> g.map { it.id } }
    }
}

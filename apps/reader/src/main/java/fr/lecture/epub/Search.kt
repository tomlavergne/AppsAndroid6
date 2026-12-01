package fr.lecture.epub

/** Recherche dans tout le livre, sans tenir compte des accents ni de la casse. */
object Search {
    /** Résultat : position dans le texte du chapitre, extrait à afficher et place du mot dans l'extrait. */
    class Hit(val spine: Int, val start: Int, val end: Int, val snippet: String, val matchStart: Int, val matchEnd: Int)

    /** Positions de [query] dans [text] (repliés tous les deux, voir [Markup.fold]). */
    fun findIn(text: String, query: String): List<Int> {
        val q = Markup.fold(query.trim())
        if (q.isEmpty()) return emptyList()
        val folded = Markup.fold(text)
        val out = ArrayList<Int>()
        var i = folded.indexOf(q)
        while (i >= 0) {
            out += i
            i = folded.indexOf(q, i + q.length)
        }
        return out
    }

    fun find(book: EpubBook, query: String, limit: Int = 500, cancelled: () -> Boolean = { false }): List<Hit> {
        val len = query.trim().length
        if (len < 2) return emptyList()
        val hits = ArrayList<Hit>()
        for (i in book.spine.indices) {
            if (cancelled()) break
            val text = book.text(i)
            for (start in findIn(text, query)) {
                hits += hit(i, text, start, start + len)
                if (hits.size >= limit) return hits
            }
        }
        return hits
    }

    fun hit(spine: Int, text: String, start: Int, end: Int, context: Int = 40): Hit {
        val ws = Regex("\\s+")
        // Extrait coupé sur des mots entiers
        var from = (start - context).coerceAtLeast(0)
        if (from > 0) text.indexOf(' ', from).let { if (it in from until start) from = it + 1 }
        var to = (end + context).coerceAtMost(text.length)
        if (to < text.length) text.lastIndexOf(' ', to).let { if (it > end) to = it }
        val pre = (if (from > 0) "…" else "") + text.substring(from, start).replace(ws, " ").trimStart()
        val match = text.substring(start, end).replace(ws, " ")
        val post = text.substring(end, to).replace(ws, " ").trimEnd() + if (to < text.length) "…" else ""
        return Hit(spine, start, end, pre + match + post, pre.length, pre.length + match.length)
    }
}

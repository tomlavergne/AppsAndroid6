package fr.contacts.data

import java.text.Normalizer

/** Noms : comparaison sans accents et lettre de section de la liste (A…Z, #). Kotlin pur. */
object Names {
    fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "").replace("œ", "oe").replace("æ", "ae").trim()

    /** Lettre de section : première lettre sans accent en majuscule, « # » pour le reste. */
    fun section(sortKey: String?): String {
        val c = fold(sortKey.orEmpty()).firstOrNull() ?: return "#"
        return if (c in 'a'..'z') c.uppercaseChar().toString() else "#"
    }

    /** Recherche : tous les mots tapés se retrouvent au début d'un mot du nom (« je du » → Jean Dupont). */
    fun matches(name: String, query: String): Boolean {
        val q = fold(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (q.isEmpty()) return true
        val words = fold(name).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
        val whole = fold(name)
        return q.all { part -> words.any { it.startsWith(part) } } || whole.contains(fold(query))
    }
}

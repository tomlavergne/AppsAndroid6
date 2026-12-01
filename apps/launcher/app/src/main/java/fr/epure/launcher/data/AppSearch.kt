package fr.epure.launcher.data

import java.text.Normalizer

/** Filtre local du tiroir : sans accents ni majuscules, les meilleures correspondances d'abord. */
object AppSearch {
    private val marks = Regex("\\p{Mn}+")
    private val wordSplit = Regex("[\\s\\-_.·/]+")

    fun normalize(s: String): String =
        marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase().trim()

    /**
     * Garde les éléments dont le nom contient la requête. Ordre : le nom commence par la requête,
     * puis un de ses mots commence par elle, puis elle est ailleurs dans le nom ; ordre d'origine
     * conservé à pertinence égale. Requête vide : liste inchangée.
     */
    fun <T> filter(items: List<T>, query: String, labelOf: (T) -> String): List<T> {
        val q = normalize(query)
        if (q.isEmpty()) return items
        return items.mapNotNull { item ->
            val label = normalize(labelOf(item))
            when {
                label.startsWith(q) -> 0
                label.split(wordSplit).any { it.startsWith(q) } -> 1
                q in label -> 2
                else -> null
            }?.let { rank -> rank to item }
        }.sortedBy { it.first }.map { it.second }
    }
}

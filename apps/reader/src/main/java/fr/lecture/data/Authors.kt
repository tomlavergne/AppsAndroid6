package fr.lecture.data

import fr.lecture.epub.Markup

/** Regroupement des livres par auteur, pour la vue Auteurs de la bibliothèque. */
object Authors {
    class Group(val name: String, val books: List<Book>)

    /** Auteurs d'un livre : [Book.author] joint jusqu'à deux noms par « & » (voir EpubBook.author). */
    fun of(b: Book): List<String> = b.author.split(" & ").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf(UNKNOWN) }

    /**
     * Un groupe par auteur, sans tenir compte des accents ni de la casse ; un livre à plusieurs
     * auteurs apparaît sous chacun. Triés par nom, « Auteur inconnu » en dernier.
     */
    fun group(books: List<Book>): List<Group> {
        val byKey = LinkedHashMap<String, Pair<String, MutableList<Book>>>()
        for (b in books) for (a in of(b)) {
            byKey.getOrPut(key(a)) { a to mutableListOf() }.second += b
        }
        return byKey.values
            .map { (name, list) -> Group(name, list.sortedBy { Markup.fold(it.title) }) }
            .sortedWith(compareBy<Group> { it.name == UNKNOWN }.thenBy { key(it.name) })
    }

    fun key(name: String) = Markup.collapse(Markup.fold(name))

    const val UNKNOWN = "Auteur inconnu"
}

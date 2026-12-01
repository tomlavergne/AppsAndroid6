package fr.lecture

import fr.lecture.data.Authors
import fr.lecture.data.Book
import org.junit.Assert.assertEquals
import org.junit.Test

class AuthorsTest {
    private fun book(title: String, author: String) = Book(
        key = title, uri = "u", title = title, author = author, added = 0, opened = 0, spine = 0, pos = 0,
        percent = 0.0, status = Book.NEW, present = true, hidden = false, isProtected = false,
    )

    @Test fun regroupeSansTenirCompteDesAccents() {
        val groups = Authors.group(
            listOf(
                book("Les Misérables", "Hugo, Victor"),
                book("Notre-Dame", "HUGO, Victor"),
                book("Œuvre à deux", "Émile Zola & Hugo, Victor"),
                book("Germinal", "Emile Zola"),
                book("Anonyme", ""),
            )
        )
        assertEquals(listOf("Émile Zola", "Hugo, Victor", Authors.UNKNOWN), groups.map { it.name })
        assertEquals(listOf("Germinal", "Œuvre à deux"), groups[0].books.map { it.title })
        assertEquals(3, groups[1].books.size)
    }
}

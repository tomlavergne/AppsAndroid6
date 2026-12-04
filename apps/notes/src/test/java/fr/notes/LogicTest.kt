package fr.notes

import fr.notes.data.Note
import fr.notes.data.NoteText
import fr.notes.data.NoteText.Item
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {

    @Test fun textToChecklistAndBack() {
        val list = NoteText.toChecklist("lait\n\n  pain \n[x] œufs")
        assertEquals("[ ] lait\n[ ] pain\n[x] œufs", list)
        assertEquals("lait\npain\nœufs", NoteText.toText(list))
    }

    @Test fun itemsKeepEmptyOnes() {
        assertEquals(listOf(Item("", false), Item("a", true)), NoteText.items("[ ] \n[X] a"))
        assertEquals("[ ] \n[x] a", NoteText.body(listOf(Item("", false), Item("a", true))))
    }

    @Test fun toggleMovesCheckedDown() {
        val items = listOf(Item("a", false), Item("b", false), Item("c", true))
        assertEquals(listOf(Item("b", false), Item("a", true), Item("c", true)), NoteText.toggle(items, 0))
        assertEquals(listOf(Item("a", false), Item("b", false), Item("c", false)), NoteText.toggle(items, 2))
    }

    @Test fun emptyNote() {
        assertTrue(Note().isEmpty)
        assertTrue(Note(body = "[ ] \n[ ]  ", checklist = true).isEmpty)
        assertFalse(Note(body = "x").isEmpty)
        assertFalse(Note(title = "t").isEmpty)
    }

    @Test fun labelAndPreview() {
        assertEquals("Courses", NoteText.label(Note(title = " Courses ", body = "x")))
        assertEquals("première", NoteText.label(Note(body = "\n première\ndeux")))
        assertEquals("lait", NoteText.label(Note(body = "[ ] \n[ ] lait", checklist = true)))
        val n = Note(body = (1..10).joinToString("\n") { "[ ] e$it" }, checklist = true)
        val p = NoteText.preview(n, max = 3)
        assertEquals("☐ e1\n☐ e2\n☐ e3\n+ 7", p)
    }

    @Test fun searchIgnoresAccentsAndCase() {
        val n = Note(title = "Été", body = "Réunion à Besançon")
        assertTrue(NoteText.matches(n, "ete"))
        assertTrue(NoteText.matches(n, "BESANCON"))
        assertTrue(NoteText.matches(n, "  "))
        assertFalse(NoteText.matches(n, "hiver"))
    }

    @Test fun links() {
        assertEquals(
            listOf("https://exemple.fr/a?b=1", "https://www.site.org"),
            NoteText.links("Voir https://exemple.fr/a?b=1, puis www.site.org."),
        )
    }

    @Test fun trashExpiresAfter30Days() {
        val day = NoteText.DAY
        val n = Note(trashedAt = 1000)
        assertFalse(NoteText.expired(n, 1000 + 29 * day))
        assertTrue(NoteText.expired(n, 1000 + 30 * day))
        assertFalse(NoteText.expired(Note(), Long.MAX_VALUE))
        assertEquals(30, NoteText.daysLeft(n, 1000))
        assertEquals(1, NoteText.daysLeft(n, 1000 + 30 * day - 1))
    }

    @Test fun jsonRoundTripAndDedup() {
        val notes = listOf(
            Note(id = 4, title = "Idée", body = "texte \"cité\"\nligne 2", color = "blue", pinned = true, created = 10, updated = 20),
            Note(id = 5, body = "[x] a\n[ ] b", checklist = true, archived = true, created = 30, updated = 30),
        )
        val back = NoteText.fromJson(NoteText.toJson(notes))
        assertEquals(notes.map { it.copy(id = 0) }, back)
        assertEquals(emptyList<Note>(), NoteText.fresh(notes, back))
        val other = Note(body = "nouvelle", created = 99, updated = 99)
        assertEquals(listOf(other), NoteText.fresh(notes, back + other + other))
    }

    @Test fun shareText() {
        assertEquals("Courses\n\n☐ lait\n☑ pain", NoteText.share(Note(title = "Courses", body = "[ ] lait\n[x] pain", checklist = true)))
        assertEquals("juste du texte", NoteText.share(Note(body = " juste du texte \n")))
    }
}

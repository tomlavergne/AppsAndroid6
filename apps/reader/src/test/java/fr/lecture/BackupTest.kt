package fr.lecture

import fr.lecture.data.Backup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTest {
    private fun book(key: String, title: String = "Titre", author: String = "Auteur") = Backup.BookData(
        key, title, author, spine = 3, pos = 120, percent = 0.42, status = 1, opened = 99,
        bookmarks = listOf(Backup.Mark(1, 10, "début", 5)),
        highlights = listOf(Backup.Note(2, 4, 9, 1, "texte", "ma note", 6)),
    )

    @Test fun allerRetour() {
        val d = Backup.fromJson(Backup.toJson(listOf(book("urn:a|100")), 123)).single()
        assertEquals("urn:a|100", d.key)
        assertEquals(3, d.spine)
        assertEquals(120, d.pos)
        assertEquals(0.42, d.percent, 1e-9)
        assertEquals("début", d.bookmarks.single().snippet)
        assertEquals("ma note", d.highlights.single().note)
        assertEquals(9, d.highlights.single().end)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refuseUnAutreJson() { Backup.fromJson("{\"format\":\"musique-backup\"}") }

    @Test fun retrouveLesLivres() {
        val local = listOf(
            Backup.Local("urn:a|200", "Autre fichier", "X"),
            Backup.Local("sans-id:Mon Livre:Moi|50", "Mon Livre", "Moi"),
            Backup.Local("urn:z|1", "Élégie", "Auteur"),
        )
        // Même clé
        assertEquals("urn:a|200", Backup.match(book("urn:a|200"), local))
        // Même identifiant, taille différente (autre copie du fichier)
        assertEquals("urn:a|200", Backup.match(book("urn:a|999"), local))
        // Titre et auteur, accents et casse ignorés
        assertEquals("urn:z|1", Backup.match(book("urn:q|1", "elegie", "AUTEUR"), local))
        assertNull(Backup.match(book("urn:q|1", "Inconnu"), local))
    }
}

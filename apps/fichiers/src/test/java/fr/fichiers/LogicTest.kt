package fr.fichiers

import fr.fichiers.data.Duplicates
import fr.fichiers.data.Entry
import fr.fichiers.data.Fmt
import fr.fichiers.data.Kind
import fr.fichiers.data.Kinds
import fr.fichiers.data.Names
import fr.fichiers.data.Retention
import fr.fichiers.data.Sort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class LogicTest {
    @Test fun extensionsAndKinds() {
        assertEquals("jpg", Names.ext("Photo.JPG"))
        assertEquals("", Names.ext(".profile"))
        assertEquals("", Names.ext("LISEZMOI"))
        assertEquals("", Names.ext("fin."))
        assertEquals("gz", Names.ext("a.tar.gz"))
        assertEquals(Kind.IMAGE, Kinds.of("IMG_001.jpeg"))
        assertEquals(Kind.APK, Kinds.of("store.apk"))
        assertEquals(Kind.OTHER, Kinds.of("x.bin"))
        assertTrue("pdf" in Kinds.extensions(Kind.DOC))
    }

    @Test fun uniqueNames() {
        val taken = setOf("photo.jpg", "photo (2).jpg", "Dossier", "notes", ".profile")
        assertEquals("autre.jpg", Names.unique("autre.jpg", false) { it in taken })
        assertEquals("photo (3).jpg", Names.unique("photo.jpg", false) { it in taken })
        assertEquals("photo (3).jpg", Names.unique("photo (2).jpg", false) { it in taken })
        assertEquals("Dossier (2)", Names.unique("Dossier", true) { it in taken })
        assertEquals("notes (2)", Names.unique("notes", false) { it in taken })
        assertEquals(".profile (2)", Names.unique(".profile", false) { it in taken })
        // Un dossier « v1.2 » n'a pas d'extension.
        assertEquals("v1.2 (2)", Names.unique("v1.2", true) { it == "v1.2" })
    }

    @Test fun validity() {
        assertNull(Names.invalid("Mon fichier.txt"))
        assertEquals("Le nom est vide", Names.invalid("  "))
        assertEquals("Le nom ne peut pas contenir « / »", Names.invalid("a/b"))
        assertEquals("Ce nom est réservé", Names.invalid(".."))
        assertEquals("Le nom est trop long", Names.invalid("é".repeat(200)))
    }

    @Test fun search() {
        assertEquals("ete a noel", Names.fold("Été à Noël"))
        assertTrue(Names.fold("Facture_Électricité.pdf").contains(Names.fold("electricite")))
    }

    @Test fun naturalOrder() {
        val names = listOf("img10.jpg", "Img2.jpg", "img1.jpg", "École", "ecole 2", "b", "img02.jpg")
        assertEquals(listOf("b", "École", "ecole 2", "img1.jpg", "Img2.jpg", "img02.jpg", "img10.jpg"), names.sortedWith { a, b -> Names.natural(a, b) })
    }

    @Test fun sorting() {
        val e = listOf(
            Entry("/a/z.txt", "z.txt", false, 10, 300),
            Entry("/a/B", "B", true, 0, 100, count = 5),
            Entry("/a/a.pdf", "a.pdf", false, 500, 200),
            Entry("/a/A", "A", true, 0, 400, count = 1),
        )
        assertEquals(listOf("A", "B", "a.pdf", "z.txt"), e.sortedWith(Sort.NAME.comparator(false)).map { it.name })
        assertEquals(listOf("B", "A", "z.txt", "a.pdf"), e.sortedWith(Sort.NAME.comparator(true)).map { it.name })
        assertEquals(listOf("A", "B", "z.txt", "a.pdf"), e.sortedWith(Sort.DATE.comparator(true)).map { it.name })
        assertEquals(listOf("A", "B", "z.txt", "a.pdf"), e.sortedWith(Sort.SIZE.comparator(false)).map { it.name })
        assertEquals(listOf("A", "B", "a.pdf", "z.txt"), e.sortedWith(Sort.TYPE.comparator(false)).map { it.name })
        assertEquals(Sort.NAME, Sort.of("inconnu"))
    }

    @Test fun paths() {
        assertTrue(Names.inside("/sd/A/B", "/sd/A"))
        assertTrue(Names.inside("/sd/A", "/sd/A/"))
        assertFalse(Names.inside("/sd/AB", "/sd/A"))
        assertEquals("/sd/A", Names.parent("/sd/A/b.txt"))
        assertEquals("/", Names.parent("/sd"))
    }

    @Test fun formats() {
        assertEquals("0 octet", Fmt.size(0))
        assertEquals("12 octets", Fmt.size(12))
        assertEquals("480 ko", Fmt.size(480_000))
        assertEquals("3,2 Mo", Fmt.size(3_200_000))
        assertEquals("1,1 Go", Fmt.size(1_100_000_000))
        assertEquals("1 élément", Fmt.count(1, "élément", "éléments"))
        assertEquals("0 élément", Fmt.count(0, "élément", "éléments"))
        val tz = TimeZone.getTimeZone("Europe/Paris")
        fun at(y: Int, m: Int, d: Int, h: Int) = Calendar.getInstance(tz).apply { clear(); set(y, m - 1, d, h, 5) }.timeInMillis
        val now = at(2026, 12, 5, 12)
        assertEquals("Aujourd'hui, 8:05", Fmt.date(at(2026, 12, 5, 8), now, tz))
        assertEquals("Hier, 23:05", Fmt.date(at(2026, 12, 4, 23), now, tz))
        assertEquals("1er déc.", Fmt.date(at(2026, 12, 1, 8), now, tz))
        assertEquals("3 mars 2025", Fmt.date(at(2025, 3, 3, 8), now, tz))
    }

    @Test fun trashAndDuplicates() {
        val day = 24L * 3600 * 1000
        assertFalse(Retention.expired(0, 29 * day))
        assertTrue(Retention.expired(0, 30 * day))
        assertEquals(30, Retention.daysLeft(0, 1))
        assertEquals(1, Retention.daysLeft(0, 29 * day + 5))
        val files = listOf("/a" to 200_000L, "/b" to 200_000L, "/c" to 300_000L, "/d" to 50L, "/e" to 50L, "/f" to 300_000L, "/g" to 200_000L)
        assertEquals(listOf(listOf("/c", "/f"), listOf("/a", "/b", "/g")), Duplicates.candidates(files))
        val hashes = mapOf("/a" to "x", "/b" to "y", "/g" to "x")
        assertEquals(listOf(listOf("/a", "/g")), Duplicates.confirm(listOf("/g", "/a", "/b", "/z")) { hashes[it] })
    }
}

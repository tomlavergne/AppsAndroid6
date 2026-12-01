package fr.lecture

import fr.lecture.epub.ZipReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.RandomAccessFile

class ZipReaderTest {
    @Test fun litEntreesStockeesEtCompressees() {
        val big = "Lorem ipsum dolor sit amet. ".repeat(2000)
        val f = TestEpub.zip(linkedMapOf("mimetype" to "application/epub+zip", "a/b.txt" to big, "vide.txt" to ""))
        RandomAccessFile(f, "r").use { raf ->
            val z = ZipReader(raf.channel)
            assertEquals(listOf("mimetype", "a/b.txt", "vide.txt"), z.entries.keys.toList())
            assertEquals("application/epub+zip", String(z.read("mimetype")!!))
            assertEquals(big, String(z.read("a/b.txt")!!))
            assertEquals("", String(z.read("vide.txt")!!))
            assertEquals(big.length.toLong(), z.find("a/b.txt")!!.size)
        }
    }

    @Test fun nomSansTenirCompteDeLaCasse() {
        val f = TestEpub.zip(linkedMapOf("mimetype" to "x", "OEBPS/Image.JPG" to "img"))
        RandomAccessFile(f, "r").use { raf ->
            val z = ZipReader(raf.channel)
            assertEquals("img", String(z.read("oebps/image.jpg")!!))
            assertNull(z.read("absent"))
        }
    }

    @Test(expected = java.io.IOException::class)
    fun refuseUnFichierQuiNestPasUnZip() {
        val f = java.io.File.createTempFile("pas-zip", ".epub").apply { writeText("ceci n'est pas un zip"); deleteOnExit() }
        RandomAccessFile(f, "r").use { ZipReader(it.channel) }
    }
}

package fr.lecture

import fr.lecture.epub.Opf
import fr.lecture.epub.Paths
import fr.lecture.epub.Search
import fr.lecture.epub.Toc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpubTest {
    @Test fun ouvreUnEpub2() {
        TestEpub.open(TestEpub.epub2()).use { b ->
            assertEquals("Le Tour du monde en quatre-vingts jours", b.title)
            assertEquals("Jules Verne", b.author)
            assertEquals("fr", b.opf.language)
            assertTrue(b.key.startsWith("urn:uuid:1234|"))
            assertEquals(listOf("OEBPS/Text/chap 1.xhtml", "OEBPS/Text/chap2.xhtml"), b.spine.map { it.path })
            assertEquals("OEBPS/Images/couv.jpg", b.opf.coverPath)
            assertEquals("JPEG", String(b.coverBytes()!!))
            assertFalse(b.isProtected)
        }
    }

    @Test fun sommaireNcxImbrique() {
        TestEpub.open(TestEpub.epub2()).use { b ->
            assertEquals(listOf("Chapitre I", "Une section", "Chapitre II"), b.toc.map { it.title })
            assertEquals(listOf(0, 1, 0), b.toc.map { it.depth })
            assertEquals("s2", b.toc[1].anchor)
            assertEquals("Chapitre I", b.chapterTitle(0))
            assertEquals("Chapitre II", b.chapterTitle(1))
        }
    }

    @Test fun texteEtRecherche() {
        TestEpub.open(TestEpub.epub2()).use { b ->
            assertEquals("Chapitre IPhileas Fogg était l'un des membres…Élégant.", b.text(0))
            val hits = Search.find(b, "elegant")
            assertEquals(1, hits.size)
            assertEquals(0, hits[0].spine)
            assertEquals("Élégant", b.text(0).substring(hits[0].start, hits[0].end))
            assertEquals("chapitre i", Search.find(b, "CHAPITRE I").first().let { b.text(it.spine).substring(it.start, it.end).lowercase().replace(' ', ' ') })
        }
    }

    @Test fun pourcentageEtRetour() {
        TestEpub.open(TestEpub.epub2()).use { b ->
            assertEquals(0.0, b.percentOf(0, 0.0), 1e-9)
            assertEquals(1.0, b.percentOf(1, 1.0), 1e-9)
            val p = b.percentOf(0, 0.5)
            val (i, f) = b.locate(p)
            assertEquals(0, i)
            assertEquals(0.5, f, 1e-6)
        }
    }

    @Test fun opfEpub3() {
        val opf = Opf.parse(
            """<package version="3.0" unique-identifier="pub-id" xmlns="http://www.idpf.org/2007/opf">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:identifier id="pub-id">urn:isbn:978</dc:identifier>
                <dc:title>Titre &amp; sous-titre</dc:title>
                <dc:creator>A</dc:creator><dc:creator>B</dc:creator><dc:creator>A</dc:creator>
              </metadata>
              <manifest>
                <item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/>
                <item id="img" href="../img/c.png" properties="cover-image" media-type="image/png"/>
                <item id="t" href="./text/t.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine><itemref idref="t"/><itemref idref="absent"/></spine>
            </package>""",
            "EPUB/package.opf",
        )
        assertEquals("Titre & sous-titre", opf.title)
        assertEquals(listOf("A", "B"), opf.authors)
        assertEquals("urn:isbn:978", opf.identifier)
        assertEquals("EPUB/nav.xhtml", opf.navPath)
        assertEquals("img/c.png", opf.coverPath)
        assertEquals(listOf("EPUB/text/t.xhtml"), opf.spine.map { it.path })
        assertNull(opf.ncxPath)
    }

    @Test fun sommaireNavEpub3() {
        val toc = Toc.parseNav(
            """<html xmlns:epub="http://www.idpf.org/2007/ops"><body>
              <nav epub:type="landmarks"><ol><li><a href="t.xhtml">Repère</a></li></ol></nav>
              <nav epub:type="toc" id="toc"><h1>Table</h1>
                <ol>
                  <li><a href="text/t.xhtml">Un&nbsp;<em>titre</em></a>
                    <ol><li><a href="text/t.xhtml#p2">Sous-partie</a></li></ol>
                  </li>
                  <li><span>Sans lien</span><ol><li><a href="text/u.xhtml">Deux</a></li></ol></li>
                </ol>
              </nav></body></html>""",
            "EPUB/nav.xhtml",
        )
        assertEquals(listOf("Un titre", "Sous-partie", "Deux"), toc.map { it.title.replace(' ', ' ') })
        assertEquals(listOf(0, 1, 1), toc.map { it.depth })
        assertEquals("EPUB/text/t.xhtml", toc[1].path)
        assertEquals("p2", toc[1].anchor)
    }

    @Test fun chemins() {
        assertEquals("OEBPS/Images/a b.jpg", Paths.resolve("OEBPS/Text/", "../Images/a%20b.jpg#x"))
        assertEquals("a.xhtml", Paths.resolve("", "./a.xhtml"))
        assertEquals("é.xhtml", Paths.percentDecode("%C3%A9.xhtml"))
        assertEquals("OEBPS/", Paths.dir("OEBPS/content.opf"))
        assertEquals("", Paths.dir("content.opf"))
    }

    @Test fun detecteUnDrm() {
        val f = TestEpub.zip(
            linkedMapOf(
                "mimetype" to "application/epub+zip",
                "META-INF/container.xml" to TestEpub.CONTAINER,
                "META-INF/encryption.xml" to """<encryption><EncryptedData><EncryptionMethod Algorithm="http://www.w3.org/2001/04/xmlenc#aes128-cbc"/>
                    <CipherData><CipherReference URI="OEBPS/c1.xhtml"/></CipherData></EncryptedData></encryption>""",
                "OEBPS/content.opf" to """<package><metadata><dc:title>X</dc:title></metadata>
                    <manifest><item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="c1"/></spine></package>""",
                "OEBPS/c1.xhtml" to "????",
            )
        )
        TestEpub.open(f).use { assertTrue(it.isProtected) }
    }
}

package fr.lecture

import fr.lecture.epub.EpubBook
import fr.lecture.epub.ZipReader
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Fabrique de petits EPUB pour les tests. */
object TestEpub {
    fun zip(files: Map<String, String>, storedFirst: Boolean = true): File {
        val f = File.createTempFile("test", ".epub").apply { deleteOnExit() }
        ZipOutputStream(f.outputStream()).use { z ->
            files.entries.forEachIndexed { i, (name, text) ->
                val bytes = text.toByteArray()
                val e = ZipEntry(name)
                if (i == 0 && storedFirst) {
                    // « mimetype » est stocké sans compression, comme l'exige le format
                    e.method = ZipEntry.STORED
                    e.size = bytes.size.toLong()
                    e.crc = CRC32().apply { update(bytes) }.value
                }
                z.putNextEntry(e)
                z.write(bytes)
                z.closeEntry()
            }
        }
        return f
    }

    fun open(f: File): EpubBook {
        val raf = RandomAccessFile(f, "r")
        return EpubBook.open(ZipReader(raf.channel, raf), f.length())
    }

    val CONTAINER = """<?xml version="1.0"?>
        <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
          <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
        </container>"""

    /** EPUB 2 : NCX, couverture par <meta name="cover">, chemins avec espaces encodés. */
    fun epub2(): File = zip(
        linkedMapOf(
            "mimetype" to "application/epub+zip",
            "META-INF/container.xml" to CONTAINER,
            "OEBPS/content.opf" to """<?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" unique-identifier="BookId" version="2.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">
                    <dc:title>Le Tour du monde en quatre-vingts jours</dc:title>
                    <dc:creator opf:role="aut">Jules Verne</dc:creator>
                    <dc:language>fr</dc:language>
                    <dc:identifier id="other">isbn:000</dc:identifier>
                    <dc:identifier id="BookId">urn:uuid:1234</dc:identifier>
                    <meta name="cover" content="cover-img"/>
                  </metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="cover-img" href="Images/couv.jpg" media-type="image/jpeg"/>
                    <item id="c1" href="Text/chap%201.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c2" href="Text/chap2.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine toc="ncx"><itemref idref="c1"/><itemref idref="c2" linear="no"/></spine>
                </package>""",
            "OEBPS/toc.ncx" to """<?xml version="1.0"?>
                <ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1">
                  <docTitle><text>Titre du livre</text></docTitle>
                  <navMap>
                    <navPoint id="n1" playOrder="1"><navLabel><text>Chapitre I</text></navLabel><content src="Text/chap%201.xhtml"/>
                      <navPoint id="n2" playOrder="2"><navLabel><text>Une   section</text></navLabel><content src="Text/chap%201.xhtml#s2"/></navPoint>
                    </navPoint>
                    <navPoint id="n3" playOrder="3"><navLabel><text>Chapitre II</text></navLabel><content src="Text/chap2.xhtml"/></navPoint>
                  </navMap>
                </ncx>""",
            "OEBPS/Images/couv.jpg" to "JPEG",
            "OEBPS/Text/chap 1.xhtml" to """<?xml version="1.0" encoding="utf-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml"><head><title>I</title></head>
                <body><h1>Chapitre&nbsp;I</h1><p>Phileas Fogg était l'un des membres&hellip;</p><p id="s2">Él&#233;gant.</p></body></html>""",
            "OEBPS/Text/chap2.xhtml" to """<html><head><title>II</title></head><body><p>Fin.</p></body></html>""",
        )
    )
}

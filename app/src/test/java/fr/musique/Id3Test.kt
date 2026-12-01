package fr.musique

import fr.musique.tags.ChannelIo
import fr.musique.tags.Genres
import fr.musique.tags.Id3
import fr.musique.tags.Id3Frame
import fr.musique.tags.Id3Tag
import fr.musique.tags.Mp3TagFile
import fr.musique.tags.TagEdit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

class Id3Test {
    /** Faux flux audio : en-têtes de trame MP3 répétés, reconnaissables. */
    private val audio = ByteArray(50_000) { i -> if (i % 418 == 0) 0xFF.toByte() else (i % 251).toByte() }

    private fun tmp(bytes: ByteArray): File = File.createTempFile("tag", ".mp3").apply { writeBytes(bytes); deleteOnExit() }
    private fun backup() = File.createTempFile("bak", ".bak").apply { delete() }

    private fun edit(f: File, e: TagEdit) =
        ChannelIo.of(RandomAccessFile(f, "rw")).use { Mp3TagFile.write(it, e, backup()) }

    private fun info(f: File) = ChannelIo.of(RandomAccessFile(f, "r")).use { Mp3TagFile.readInfo(it) }

    private fun audioOf(f: File): ByteArray {
        val b = f.readBytes()
        val start = Id3.tagSize(b)
        val end = if (b.size >= 128 && Id3.isV1(b.copyOfRange(b.size - 128, b.size))) b.size - 128 else b.size
        return b.copyOfRange(start, end)
    }

    private fun v1(title: String): ByteArray = ByteArray(128).also {
        "TAG".toByteArray().copyInto(it)
        title.toByteArray(Charsets.ISO_8859_1).copyInto(it, 3)
    }

    @Test fun ajouteUnTagAUnFichierQuiNenAPas() {
        val f = tmp(audio)
        edit(f, TagEdit(title = "Été indien", artist = "Joe Dassin", album = "Album", track = "3/12", year = "1975", genre = "Pop"))
        val i = info(f)
        assertEquals("Été indien", i.title)
        assertEquals("Joe Dassin", i.artist)
        assertEquals("Album", i.album)
        assertEquals("3/12", i.track)
        assertEquals("1975", i.year)
        assertEquals("Pop", i.genre)
        assertArrayEquals(audio, audioOf(f))
        assertEquals(3, f.readBytes()[3].toInt())
    }

    @Test fun texteUnicodeHorsLatin1() {
        val f = tmp(audio)
        edit(f, TagEdit(title = "東京 ★ Ωmega"))
        assertEquals("東京 ★ Ωmega", info(f).title)
    }

    @Test fun reecritureSurPlaceQuandLeTagTient() {
        val f = tmp(audio)
        edit(f, TagEdit(title = "Un titre assez long pour commencer", artist = "A"))
        val sizeBefore = f.length()
        edit(f, TagEdit(title = "Court"))
        assertEquals(sizeBefore, f.length()) // le remplissage absorbe la différence
        assertEquals("Court", info(f).title)
        assertEquals("A", info(f).artist) // trame non éditée conservée
        assertArrayEquals(audio, audioOf(f))
    }

    @Test fun pochetteAjouteeRemplaceeSupprimee() {
        val f = tmp(audio)
        val jpeg1 = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(30_000) { 7 }
        val jpeg2 = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(1_000) { 9 }
        edit(f, TagEdit(title = "T", cover = jpeg1))
        assertArrayEquals(jpeg1, info(f).cover)
        edit(f, TagEdit(cover = jpeg2))
        assertArrayEquals(jpeg2, info(f).cover)
        assertEquals("T", info(f).title)
        edit(f, TagEdit(removeCover = true))
        assertNull(info(f).cover)
        assertArrayEquals(audio, audioOf(f))
    }

    @Test fun champVideSupprimeLaTrame() {
        val f = tmp(audio)
        edit(f, TagEdit(title = "T", genre = "Rock"))
        edit(f, TagEdit(genre = ""))
        assertEquals("", info(f).genre)
        assertEquals("T", info(f).title)
    }

    @Test fun conserveLesTramesInconnuesEtLaVersion24() {
        val priv = Id3Frame("PRIV", 0, "owner\u0000data".toByteArray())
        val tag = Id3Tag(4, listOf(Id3.textFrame("TIT2", "Ancien", 4), Id3.textFrame("TDRC", "2001-05-02", 4), priv))
        val f = tmp(Id3.serialize(tag, 10 + Id3.framesSize(tag)) + audio)
        edit(f, TagEdit(title = "Nouveau titre bien plus long que l'ancien", year = "2002"))
        val bytes = f.readBytes()
        assertEquals(4, bytes[3].toInt())
        val parsed = Id3.parse(bytes.copyOfRange(0, Id3.tagSize(bytes)))!!
        assertTrue(parsed.frames.any { it.id == "PRIV" && it.data.contentEquals(priv.data) })
        assertEquals("Nouveau titre bien plus long que l'ancien", info(f).title)
        assertEquals("2002", info(f).year)
        assertArrayEquals(audio, audioOf(f))
    }

    @Test fun convertitUnTagV22() {
        fun v22Frame(id: String, data: ByteArray): ByteArray {
            val n = data.size
            return id.toByteArray() + byteArrayOf((n shr 16).toByte(), (n shr 8).toByte(), n.toByte()) + data
        }
        val body = v22Frame("TT2", byteArrayOf(0) + "Vieux".toByteArray()) +
            v22Frame("TP1", byteArrayOf(0) + "Artiste".toByteArray()) +
            v22Frame("PIC", byteArrayOf(0) + "JPG".toByteArray() + byteArrayOf(3, 0, 1, 2, 3))
        val size = body.size
        val header = "ID3".toByteArray() + byteArrayOf(2, 0, 0, 0, 0, (size shr 7).toByte(), (size and 0x7F).toByte())
        val f = tmp(header + body + audio)
        assertEquals("Vieux", info(f).title)
        edit(f, TagEdit(album = "Neuf"))
        assertEquals(3, f.readBytes()[3].toInt())
        val i = info(f)
        assertEquals("Vieux", i.title)
        assertEquals("Artiste", i.artist)
        assertEquals("Neuf", i.album)
        assertArrayEquals(byteArrayOf(1, 2, 3), i.cover)
        assertArrayEquals(audio, audioOf(f))
    }

    @Test fun metAJourId3v1() {
        val f = tmp(audio + v1("Ancien"))
        edit(f, TagEdit(title = "Nouveau"))
        val last = f.readBytes().let { it.copyOfRange(it.size - 128, it.size) }
        assertTrue(Id3.isV1(last))
        assertEquals("Nouveau", String(last, 3, 30, Charsets.ISO_8859_1).trimEnd('\u0000'))
        assertArrayEquals(audio, audioOf(f))
    }

    @Test fun litReplayGainEtTexteUtf16() {
        val txxx = ByteArrayOutputStream().apply {
            write(0); write("REPLAYGAIN_TRACK_GAIN".toByteArray()); write(0); write("-7.25 dB".toByteArray())
        }.toByteArray()
        val tag = Id3Tag(3, listOf(Id3Frame("TXXX", 0, txxx), Id3.textFrame("TPE1", "Björk ✓", 3)))
        val f = tmp(Id3.serialize(tag, 10 + Id3.framesSize(tag) + 100) + audio)
        val i = info(f)
        assertEquals(-7.25f, i.trackGainDb!!, 0.001f)
        assertEquals("Björk ✓", i.artist)
    }

    @Test fun genresNumeriques() {
        assertEquals("Rock", Genres.clean("(17)"))
        assertEquals("Rock", Genres.clean("17"))
        assertEquals("Chanson", Genres.clean("(12)Chanson"))
        assertEquals("Électro", Genres.clean("Électro"))
    }

    @Test fun editionVideNeChangeRien() {
        assertTrue(TagEdit().isEmpty)
        assertFalse(TagEdit(title = "").isEmpty)
    }
}

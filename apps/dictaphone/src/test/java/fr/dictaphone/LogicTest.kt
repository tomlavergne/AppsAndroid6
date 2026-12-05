package fr.dictaphone

import fr.dictaphone.data.Adts
import fr.dictaphone.data.Fmt
import fr.dictaphone.data.Trash
import fr.dictaphone.data.Trim
import fr.dictaphone.data.Wave
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class LogicTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")
    private fun at(y: Int, m: Int, d: Int, h: Int, min: Int) =
        Calendar.getInstance(paris).apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    @Test fun durations() {
        assertEquals("0:00", Fmt.duration(0))
        assertEquals("0:42", Fmt.duration(42_999))
        assertEquals("12:05", Fmt.duration(725_000))
        assertEquals("1:02:09", Fmt.duration(3_729_000))
        assertEquals("0:00", Fmt.duration(-5))
    }

    @Test fun sizes() {
        assertEquals("1 ko", Fmt.size(10))
        assertEquals("480 ko", Fmt.size(480_000))
        assertEquals("3,2 Mo", Fmt.size(3_200_000))
        assertEquals("1,1 Go", Fmt.size(1_100_000_000))
    }

    @Test fun dates() {
        val now = at(2026, 12, 5, 10, 34)
        assertEquals("Enregistrement du 5 déc. à 10:34", Fmt.defaultName(now, paris))
        assertEquals("Enregistrement du 1er mars à 9:05", Fmt.defaultName(at(2026, 3, 1, 9, 5), paris))
        assertEquals("Aujourd'hui, 8:00", Fmt.date(at(2026, 12, 5, 8, 0), now, paris))
        assertEquals("Hier, 23:59", Fmt.date(at(2026, 12, 4, 23, 59), now, paris))
        assertEquals("1er déc., 9:15", Fmt.date(at(2026, 12, 1, 9, 15), now, paris))
        assertEquals("31 déc. 2025, 9:15", Fmt.date(at(2025, 12, 31, 9, 15), now, paris))
        // 1er janvier : « hier » est le 31 décembre de l'année d'avant.
        assertEquals("Hier, 22:00", Fmt.date(at(2025, 12, 31, 22, 0), at(2026, 1, 1, 8, 0), paris))
    }

    @Test fun fileNames() {
        assertEquals("Réunion 3_4.m4a", Fmt.fileName("Réunion 3/4"))
        assertEquals("Enregistrement.m4a", Fmt.fileName("  ...  "))
        assertEquals("a_b_c.m4a", Fmt.fileName("a:b*c"))
        assertEquals(84, Fmt.fileName("x".repeat(200)).length)
    }

    @Test fun wave() {
        assertEquals(0, Wave.level(0))
        assertEquals(255, Wave.level(32767))
        assertEquals(255, Wave.level(40000))
        assertTrue(Wave.level(328) in 20..30) // 1 % de la crête reste visible
        val w = ByteArray(50) { it.toByte() }
        assertArrayEquals(ByteArray(10) { (it + 10).toByte() }, Wave.slice(w, 1000, 2000))
        assertArrayEquals(ByteArray(11) { (it + 10).toByte() }, Wave.slice(w, 1000, 2050))
        assertEquals(0, Wave.slice(w, 9000, 10000).size)
        val bars = Wave.bars(byteArrayOf(0, 51, 102, -1), 4, 2)
        assertEquals(0.2f, bars[0], 0.001f)
        assertEquals(1f, bars[1], 0.001f)
        assertEquals(3, Wave.bars(byteArrayOf(10), 1, 3).size) // plus de barres que de mesures
    }

    @Test fun adts() {
        val h = ByteArray(7)
        Adts.header(h, 7 + 300, 44100, 1)
        // Synchro, AAC LC, 44,1 kHz, mono, longueur 307
        assertEquals(0xFF, h[0].toInt() and 0xFF)
        assertEquals(0xF1, h[1].toInt() and 0xFF)
        assertEquals(1, (h[2].toInt() and 0xFF) shr 6)
        assertEquals(4, (h[2].toInt() shr 2) and 0xF)
        val ch = ((h[2].toInt() and 1) shl 2) or ((h[3].toInt() and 0xFF) shr 6)
        assertEquals(1, ch)
        val len = ((h[3].toInt() and 3) shl 11) or ((h[4].toInt() and 0xFF) shl 3) or ((h[5].toInt() and 0xFF) shr 5)
        assertEquals(307, len)
    }

    @Test fun trash() {
        val day = 24L * 3600 * 1000
        assertFalse(Trash.expired(0, 1000 * day))
        assertFalse(Trash.expired(day, 30 * day))
        assertTrue(Trash.expired(day, 31 * day))
        assertEquals(30, Trash.daysLeft(day, day))
        assertEquals(1, Trash.daysLeft(day, 30 * day + day - 1))
    }

    @Test fun trim() {
        assertTrue(Trim.valid(1000, 5000, 10_000))
        assertFalse(Trim.valid(0, 10_000, 10_000)) // rien de coupé
        assertFalse(Trim.valid(1000, 1200, 10_000)) // trop court
        assertFalse(Trim.valid(1000, 11_000, 10_000))
        assertEquals("Cours (extrait)", Trim.copyName("Cours"))
        assertEquals("Cours (extrait)", Trim.copyName("Cours (extrait)"))
    }
}

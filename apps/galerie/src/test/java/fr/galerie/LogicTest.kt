package fr.galerie

import fr.galerie.data.Bitmaps
import fr.galerie.data.Editor
import fr.galerie.data.Grouping
import fr.galerie.data.Media
import fr.galerie.data.Row
import fr.galerie.data.TrashIndex
import fr.galerie.data.TrashItem
import fr.galerie.ui.Actions
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class LogicTest {
    private val paris = TimeZone.getTimeZone("Europe/Paris")

    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = Calendar.getInstance(paris).apply {
        clear(); set(y, m - 1, d, h, 0)
    }.timeInMillis

    private fun media(id: Long, date: Long, bucket: String = "Camera", bucketId: Long = 1, video: Boolean = false, rel: String? = null) =
        Media(id, video, if (video) "video/mp4" else "image/jpeg", "IMG_$id.jpg", bucketId, bucket, date, 1000, 100, 100, relPath = rel)

    @Test
    fun dayLabels() {
        val now = at(2026, 12, 4, 15)
        assertEquals("Aujourd'hui", Grouping.dayLabel(at(2026, 12, 4, 1), now, paris))
        assertEquals("Hier", Grouping.dayLabel(at(2026, 12, 3, 23), now, paris))
        assertEquals("Lundi 30 novembre", Grouping.dayLabel(at(2026, 11, 30), now, paris))
        assertEquals("14 juillet 2025", Grouping.dayLabel(at(2025, 7, 14), now, paris))
        // Changement d'année.
        assertEquals("Hier", Grouping.dayLabel(at(2026, 1, 1, 0), at(2026, 1, 2, 0), paris))
    }

    @Test
    fun byDayGroupsAndKeepsIndexes() {
        val now = at(2026, 12, 4, 15)
        val items = Grouping.sort(listOf(media(1, at(2026, 12, 3)), media(2, at(2026, 12, 4, 9)), media(3, at(2026, 12, 4, 10))))
        val rows = Grouping.byDay(items, now, paris)
        assertEquals(5, rows.size)
        assertEquals("Aujourd'hui", (rows[0] as Row.Header).label)
        assertEquals(listOf(3L, 2L), rows.subList(1, 3).map { (it as Row.Item).media.id })
        assertEquals("Hier", (rows[3] as Row.Header).label)
        assertEquals(2, (rows[4] as Row.Item).index)
    }

    @Test
    fun albumsCameraFirstThenRecent() {
        val list = listOf(
            media(1, at(2026, 12, 1), "WhatsApp Images", 10),
            media(2, at(2026, 11, 1), "Camera", 20, rel = "DCIM/Camera/"),
            media(3, at(2026, 12, 2), "Screenshots", 30),
            media(4, at(2026, 12, 3), "Download", 40),
            media(5, at(2026, 10, 1), "Camera", 20, rel = "DCIM/Camera/"),
        )
        val albums = Grouping.albums(list)
        assertEquals(listOf("Appareil photo", "Captures d'écran", "Téléchargements", "WhatsApp Images"), albums.map { it.name })
        assertEquals(2, albums[0].count)
        assertEquals(2L, albums[0].cover.id)
    }

    @Test
    fun counts() {
        assertEquals("1 photo", Grouping.count(listOf(media(1, 0))))
        assertEquals("2 vidéos", Grouping.count(listOf(media(1, 0, video = true), media(2, 0, video = true))))
        assertEquals("2 photos et 1 vidéo", Grouping.count(listOf(media(1, 0), media(2, 0), media(3, 0, video = true))))
        assertEquals("0:05", Grouping.duration(4_600))
        assertEquals("1:02:03", Grouping.duration(3_723_000))
    }

    @Test
    fun editedNameAvoidsExisting() {
        val taken = setOf("IMG_1_modifiee.jpg", "IMG_1_modifiee_2.jpg")
        assertEquals("IMG_1_modifiee_3.jpg", Grouping.editedName("IMG_1.png") { it in taken })
        assertEquals("photo_modifiee.jpg", Grouping.editedName(".jpg") { false })
        assertEquals("DCIM/Camera/", Editor.relativeDir("DCIM/Camera/"))
        assertEquals("Pictures/Galerie/", Editor.relativeDir("Download/"))
        assertEquals("Pictures/Galerie/", Editor.relativeDir(null))
    }

    @Test
    fun cropRectStaysInside() {
        assertArrayEquals(intArrayOf(0, 0, 100, 50), Editor.cropRect(100, 50, 0f, 0f, 1f, 1f))
        assertArrayEquals(intArrayOf(25, 10, 75, 40), Editor.cropRect(100, 50, 0.25f, 0.2f, 0.75f, 0.8f))
        // Cadre aplati ou hors de l'image : au moins un pixel, dans l'image.
        assertArrayEquals(intArrayOf(99, 49, 100, 50), Editor.cropRect(100, 50, 1.2f, 1f, 1f, 1f))
    }

    @Test
    fun sampleSizeKeepsEnoughPixels() {
        assertEquals(1, Bitmaps.sampleSize(1000, 800, 1000))
        assertEquals(2, Bitmaps.sampleSize(4000, 3000, 1500))
        assertEquals(4, Bitmaps.sampleSize(4000, 3000, 1000))
        assertTrue(4000 / Bitmaps.sampleSize(4000, 3000, 1000) >= 1000)
    }

    @Test
    fun trashIndexRoundTripAndExpiry() {
        val now = 1_000_000_000_000L
        val a = TrashItem("i1", "a.jpg", false, "image/jpeg", now - TrashIndex.RETENTION - 1, 0, "/t/1.jpg", "/DCIM/a.jpg")
        val b = TrashItem("v2", "b.mp4", true, "video/mp4", now - 86_400_000L * 29 - 1000, 0, "/t/2.mp4", "/DCIM/b.mp4")
        val back = TrashIndex.read(TrashIndex.write(listOf(a, b)))
        assertEquals(listOf("i1", "v2"), back.map { it.key })
        assertEquals("/DCIM/b.mp4", back[1].original)
        assertTrue(back[1].video)
        assertEquals(listOf("i1"), TrashIndex.expired(back, now).map { it.key })
        assertEquals(1, TrashIndex.daysLeft(back[1], now))
        assertEquals(emptyList<TrashItem>(), TrashIndex.read("pas du json"))
        assertEquals("a (2).jpg", TrashIndex.freeName("a.jpg") { it == "a.jpg" })
        assertEquals("a (3)", TrashIndex.freeName("a") { it == "a" || it == "a (2)" })
    }

    @Test
    fun mimeForSharing() {
        assertEquals("image/jpeg", Actions.commonMime(listOf("image/jpeg", "image/jpeg")))
        assertEquals("image/*", Actions.commonMime(listOf("image/jpeg", "image/png")))
        assertEquals("*/*", Actions.commonMime(listOf("image/jpeg", "video/mp4")))
    }
}

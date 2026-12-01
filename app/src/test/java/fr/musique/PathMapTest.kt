package fr.musique

import fr.musique.tags.PathMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PathMapTest {
    @Test fun carteSd() {
        assertEquals("1A2B-3C4D" to "Music/Album/01.mp3", PathMap.split("/storage/1A2B-3C4D/Music/Album/01.mp3"))
        assertEquals("1A2B-3C4D:Music/a.mp3", PathMap.documentId("/storage/1A2B-3C4D/Music/a.mp3"))
    }

    @Test fun memoireInterne() {
        assertEquals("primary:Music/a.mp3", PathMap.documentId("/storage/emulated/0/Music/a.mp3"))
        assertEquals("primary:Music/a.mp3", PathMap.documentId("/sdcard//Music/a.mp3"))
    }

    @Test fun cheminsInconnus() {
        assertNull(PathMap.split("/data/data/x.mp3"))
        assertNull(PathMap.split("/storage/emulated/10/a.mp3"))
    }

    @Test fun couverture() {
        assertTrue(PathMap.covers("1A2B-3C4D:", "1A2B-3C4D:Music/a.mp3"))
        assertTrue(PathMap.covers("1A2B-3C4D:Music", "1A2B-3C4D:Music/a.mp3"))
        assertFalse(PathMap.covers("1A2B-3C4D:Music", "1A2B-3C4D:Musique/a.mp3"))
        assertFalse(PathMap.covers("primary:", "1A2B-3C4D:Music/a.mp3"))
    }

    @Test fun libelle() {
        assertEquals("Carte SD (1A2B-3C4D)", PathMap.label("1A2B-3C4D:"))
        assertEquals("Mémoire interne › Music › Rap", PathMap.label("primary:Music/Rap"))
    }
}

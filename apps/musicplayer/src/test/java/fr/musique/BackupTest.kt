package fr.musique

import fr.musique.data.Backup
import fr.musique.data.Playlist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupTest {
    @Test fun allerRetour() {
        val json = Backup.toJson(
            listOf("/storage/0000-0000/Music/a.mp3"),
            listOf(Playlist(1, "Sport", listOf("/storage/0000-0000/Music/b.mp3", "/storage/0000-0000/Music/a.mp3"), 0)),
            123,
        )
        val d = Backup.fromJson(json)
        assertEquals(listOf("/storage/0000-0000/Music/a.mp3"), d.liked)
        assertEquals("Sport", d.playlists.single().first)
        assertEquals(2, d.playlists.single().second.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refuseUnAutreJson() { Backup.fromJson("{\"a\":1}") }

    @Test fun retrouveLesTitresSurUnAutreTelephone() {
        val r = Backup.Resolver(listOf(
            "/storage/emulated/0/Music/a.mp3",
            "/storage/emulated/0/Rap/b.mp3",
            "/storage/emulated/0/X/c.mp3",
            "/storage/emulated/0/Y/c.mp3",
        ))
        assertEquals("/storage/emulated/0/Music/a.mp3", r.resolve("/storage/emulated/0/Music/a.mp3"))
        // carte SD → mémoire interne, même chemin relatif
        assertEquals("/storage/emulated/0/Music/a.mp3", r.resolve("/storage/0000-0000/Music/a.mp3"))
        // dossier différent, nom unique
        assertEquals("/storage/emulated/0/Rap/b.mp3", r.resolve("/storage/0000-0000/spotify/b.mp3"))
        // nom ambigu
        assertNull(r.resolve("/storage/0000-0000/Z/c.mp3"))
        assertNull(r.resolve("/storage/0000-0000/Music/inconnu.mp3"))
    }
}

package fr.musique

import fr.musique.tags.FileName
import org.junit.Assert.assertEquals
import org.junit.Test

class FileNameTest {
    @Test fun artisteTitre() {
        assertEquals(FileName.Parsed("\$UICIDEBOY\$", "Kill Yourself (Part III)", null),
            FileName.parse("/storage/0000-0000/spotify/\$UICIDEBOY\$ - Kill Yourself (Part III).mp3"))
    }

    @Test fun numeroDePiste() {
        assertEquals(FileName.Parsed("Daft Punk", "One More Time", "3"), FileName.parse("/a/03 - Daft Punk - One More Time.mp3"))
        assertEquals(FileName.Parsed(null, "Intro", "1"), FileName.parse("/a/01. Intro.mp3"))
    }

    @Test fun artisteCommencantParUnNombre() {
        assertEquals(FileName.Parsed("50 Cent", "In Da Club", null), FileName.parse("/a/50 Cent - In Da Club.mp3"))
        assertEquals(FileName.Parsed("2Pac", "Changes", null), FileName.parse("/a/2Pac - Changes.mp3"))
        assertEquals(FileName.Parsed("Daft Punk", "Aerodynamic", "7"), FileName.parse("/a/07 Daft Punk - Aerodynamic.mp3"))
    }

    @Test fun titreSeul() {
        assertEquals(FileName.Parsed(null, "Sans tiret", null), FileName.parse("/a/Sans tiret.mp3"))
        assertEquals(FileName.Parsed(null, "Jay-Z remix", null), FileName.parse("/a/Jay-Z remix.mp3"))
    }

    @Test fun tiretDansLeTitre() {
        assertEquals(FileName.Parsed("A", "B - C", null), FileName.parse("/a/A - B - C.mp3"))
    }
}

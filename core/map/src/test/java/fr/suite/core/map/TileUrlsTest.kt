package fr.suite.core.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileUrlsTest {
    @Test fun sourceNamesAreStableAndChecked() {
        assertEquals("EsriDarkBase@2.00", TileUrls.sourceName(TileUrls.Esri.EsriDarkBase, 2f))
        assertEquals("EsriLightLabels@1.50", TileUrls.sourceName(TileUrls.Esri.EsriLightLabels, 1.5f))
        assertEquals("EsriLightBase@3.00", TileUrls.sourceName(TileUrls.Esri.EsriLightBase, 4f))
        assertEquals(TileUrls.Esri.EsriDarkBase to 2f, TileUrls.parseSource("EsriDarkBase@2.00"))
        assertNull(TileUrls.parseSource("EsriDarkBase@2"))
        assertNull(TileUrls.parseSource("Autre@2.00"))
        assertNull(TileUrls.parseSource("EsriDarkBase@9.00"))
    }

    @Test fun esriUrl() {
        val u = TileUrls.esriUrl("EsriLightBase@2.00", 1, 0, 0)!!
        assertTrue(u, u.startsWith("https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Light_Gray_Base/MapServer/export?bbox=-20037508.34,0.00,0.00,20037508.34"))
        assertTrue(u.contains("size=512,512&dpi=192&format=jpg&transparent=false"))
        assertNull(TileUrls.esriUrl("EsriLightBase@2.00", 1, 2, 0))
        assertNull(TileUrls.esriUrl("x", 1, 0, 0))
        // Au-delà du 15 : tuile toute prête (z/y/x) ; au-delà du 16 : rien.
        assertEquals("https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/16/23456/34567",
            TileUrls.esriUrl("EsriDarkBase@1.50", 16, 34567, 23456))
        assertNull(TileUrls.esriUrl("EsriDarkBase@1.50", 17, 0, 0))
    }

    @Test fun onlyOpenFreeMapIsShared() {
        assertTrue(TileUrls.sharedWeb("https://tiles.openfreemap.org/planet/20251203_001001_pt/14/8400/5850.pbf"))
        assertFalse(TileUrls.sharedWeb("http://tiles.openfreemap.org/styles/dark"))
        assertFalse(TileUrls.sharedWeb("https://tiles.openfreemap.org.evil.fr/x"))
        assertFalse(TileUrls.sharedWeb("https://user@tiles.openfreemap.org/x"))
        assertFalse(TileUrls.sharedWeb("https://tiles.openfreemap.org:8443/x"))
    }

    @Test fun freshness() {
        assertEquals(365 * TileUrls.DAY, TileUrls.maxAge("https://tiles.openfreemap.org/planet/20251203_001001_pt/14/8400/5850.pbf"))
        assertEquals(TileUrls.DAY, TileUrls.maxAge("https://tiles.openfreemap.org/planet"))
        assertEquals(TileUrls.DAY, TileUrls.maxAge("https://tiles.openfreemap.org/styles/dark"))
        assertEquals(30 * TileUrls.DAY, TileUrls.maxAge("https://tiles.openfreemap.org/fonts/Noto%20Sans%20Regular/0-255.pbf"))
        assertEquals(60 * TileUrls.DAY, TileUrls.maxAge("EsriDarkBase@2.00/12/1/1"))
    }
}

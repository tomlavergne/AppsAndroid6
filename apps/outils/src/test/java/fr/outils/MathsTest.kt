package fr.outils

import fr.outils.data.Angles
import fr.outils.data.Compass
import fr.outils.data.Protractor
import fr.outils.data.Ruler
import fr.outils.data.Sound
import fr.outils.data.Tilt
import fr.outils.data.Zoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MathsTest {
    private val eps = 0.01f

    @Test fun angles() {
        assertEquals(10f, Angles.norm(370f), eps)
        assertEquals(350f, Angles.norm(-10f), eps)
        assertEquals(20f, Angles.diff(350f, 10f), eps)
        assertEquals(-20f, Angles.diff(10f, 350f), eps)
        // Lissage autour de 0 : 350 → 10 passe par 0, pas par 180.
        assertEquals(0f, Angles.smooth(350f, 10f, 0.5f), eps)
        assertEquals(355f, Angles.smooth(350f, 10f, 0.25f), eps)
    }

    @Test fun compass() {
        assertEquals("N", Compass.point(0f))
        assertEquals("N", Compass.point(359f))
        assertEquals("NE", Compass.point(30f))
        assertEquals("SO", Compass.point(225f))
        assertEquals("O", Compass.point(-90f))
        assertEquals("Nord-ouest", Compass.name(315f))
        assertEquals("12° N", Compass.label(12.4f))
        assertEquals("40° NE", Compass.label(40f))
        assertEquals("0° N", Compass.label(359.7f))
    }

    @Test fun tilt() {
        // À plat, écran vers le ciel : pas d'inclinaison.
        val (r, p) = Tilt.flat(0f, 0f, 9.81f)
        assertEquals(0f, r, eps); assertEquals(0f, p, eps)
        assertTrue(Tilt.isFlat(0.5f, 0.5f, 9.7f))
        assertFalse(Tilt.isFlat(0f, 9.8f, 0.5f))
        // Debout bien droit, puis penché de 30° vers la droite.
        assertEquals(0f, Tilt.edge(0f, 9.81f), eps)
        assertEquals(30f, Tilt.edge(9.81f * 0.5f, 9.81f * 0.8660254f), 0.05f)
        assertEquals(30f, Tilt.slope(-9.81f * 0.5f, 9.81f * 0.8660254f), 0.05f)
        assertEquals(30f, Tilt.slope(9.81f * 0.5f, -9.81f * 0.8660254f), 0.05f) // à l'envers
        assertEquals(0f, Tilt.surface(0f, 0f, -9.81f), eps)
        assertEquals(30f, Tilt.surface(0f, 9.81f * 0.5f, 9.81f * 0.8660254f), 0.05f)
    }

    @Test fun protractor() {
        assertEquals(90f, Protractor.between(1f, 0f, 0f, 1f), eps)
        assertEquals(180f, Protractor.between(1f, 0f, -1f, 0f), eps)
        assertEquals(45f, Protractor.between(1f, 0f, 1f, -1f), eps)
        assertEquals(0f, Protractor.between(2f, 2f, 1f, 1f), eps)
    }

    @Test fun sound() {
        assertEquals(-100f, Sound.dbfs(0.0), eps)
        assertEquals(0f, Sound.dbfs(32768.0), eps)
        assertEquals(-6.02f, Sound.dbfs(16384.0), 0.01f)
        assertEquals(94f, Sound.spl(32768.0), eps)
        assertEquals(0f, Sound.spl(0.0), eps)
        val s = ShortArray(4) { if (it % 2 == 0) 1000 else -1000 }
        assertEquals(1000.0, Sound.rms(s, 4), 1e-6)
        val st = Sound.Stats()
        assertTrue(st.empty)
        st.add(60f); st.add(70f)
        assertEquals(60f, st.min, eps)
        assertEquals(70f, st.max, eps)
        assertEquals(67.4f, st.avg, 0.1f) // moyenne énergétique, plus proche du plus fort
        assertEquals("Conversation", Sound.describe(65f))
    }

    @Test fun ruler() {
        assertEquals(10f, Ruler.pxPerMm(254f), eps)
        assertEquals(1.1f, Ruler.scaleFromCard(85.6f * 11f, 254f), eps)
        assertEquals("4,2 cm", Ruler.cm(42f))
        assertEquals("1,00 po", Ruler.inches(25.4f))
    }

    @Test fun zoom() {
        assertEquals(Zoom.Crop(0, 0, 4000, 3000), Zoom.crop(4000, 3000, 1f))
        assertEquals(Zoom.Crop(1000, 750, 2000, 1500), Zoom.crop(4000, 3000, 2f))
        assertEquals(Zoom.Crop(0, 0, 4000, 3000), Zoom.crop(4000, 3000, 0.5f))
    }
}

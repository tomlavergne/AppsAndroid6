package fr.spotmarine

import fr.spotmarine.data.GridSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridSpecTest {
    @Test fun coversViewWithMarginAndStaysSmall() {
        val s = GridSpec.forView(n = 48.6, s = 46.9, e = -2.2, w = -5.2)
        assertTrue(s.lat0 <= 46.9 && s.latMax >= 48.6 && s.lon0 <= -5.2 && s.lonMax >= -2.2)
        assertTrue(s.rows * s.cols <= 220)
        assertTrue(s.covers(s, 48.6, 46.9, -2.2, -5.2))
    }

    @Test fun smallPanReusesSameGrid() {
        val a = GridSpec.forView(48.6, 46.9, -2.2, -5.2)
        val b = GridSpec.forView(48.7, 47.0, -2.1, -5.1)
        assertTrue(a.covers(b, 48.7, 47.0, -2.1, -5.1))
    }

    @Test fun zoomingOutUsesCoarserStep() {
        val near = GridSpec.forView(48.0, 47.6, -4.0, -4.6)
        val far = GridSpec.forView(55.0, 40.0, 5.0, -15.0)
        assertTrue(far.step > near.step)
        assertTrue(far.rows * far.cols <= 220)
        assertEquals(far.key, GridSpec.decode(far.encode())!!.key)
    }
}

package fr.spotmarine

import fr.spotmarine.data.Grid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridParseTest {
    private fun res(n: String) = javaClass.classLoader!!.getResource(n)!!.readText()

    @Test fun parsesRealGrid() {
        val lats = DoubleArray(8) { 46.4 + it * 0.4 }
        val lons = DoubleArray(13) { -6.4 + it * 0.4 }
        val g = Grid.parse(lats, lons, res("grid_wind.json"), res("grid_marine.json"))
        assertEquals(104, g.wind[0].size)
        assertTrue(g.time.size >= 16)
        assertTrue(g.wind[0].count { !it.isNaN() } > 100)
        assertTrue(g.wave[0].count { !it.isNaN() } > 30)
    }
}

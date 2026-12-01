package fr.spotmarine

import fr.spotmarine.data.Spot
import fr.spotmarine.util.Tides
import fr.spotmarine.util.Units
import fr.spotmarine.util.WindUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsTest {
    @After fun reset() { Units.wind = WindUnit.KTS }

    @Test fun windUnits() {
        Units.wind = WindUnit.KTS; assertEquals("17 kts", Units.w(17.0))
        Units.wind = WindUnit.KMH; assertEquals("31 km/h", Units.w(17.0)); assertEquals("31", Units.n(17.0))
        Units.wind = WindUnit.MS; assertEquals("9 m/s", Units.w(17.0))
        Units.wind = WindUnit.BFT; assertEquals("F5", Units.w(17.0)); assertEquals("F4–F7", Units.range(14.0, 30.0))
        assertEquals("—", Units.w(Double.NaN))
    }

    @Test fun forcedTidePort() {
        val torche = Spot.DEFAULTS[0]
        assertEquals("88", Tides.portFor(torche)!!.id)                       // automatique : Penmarc'h
        assertEquals("87", Tides.portFor(torche.copy(tidePort = "87"))!!.id) // forcé : Audierne
        assertNull(Tides.portFor(torche.copy(tidePort = Tides.MODEL)))       // modèle Open-Meteo
    }

    @Test fun spotJsonRoundTripAndBackwardCompatible() {
        val old = JSONObject("""{"id":"x","name":"X","area":"29","lat":47.8,"lon":-4.3,"facing":260}""")
        assertNull(Spot.fromJson(old).tidePort)
        val s = Spot("x", "X", "29", 47.8, -4.3, 260, "87")
        assertEquals(s, Spot.fromJson(s.toJson()))
        assertEquals(s.copy(tidePort = null), Spot.fromJson(s.copy(tidePort = null).toJson()))
    }
}

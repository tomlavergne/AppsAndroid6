package fr.carte

import fr.carte.data.Fix
import fr.carte.data.Guide
import fr.carte.data.Route
import fr.carte.data.Step
import fr.carte.data.Geo
import fr.carte.data.Gpx
import fr.carte.data.Mode
import fr.carte.data.Online
import fr.carte.data.Plan
import fr.carte.data.Stop
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test fun distanceParisLyon() {
        val d = Geo.distance(48.8566, 2.3522, 45.7640, 4.8357)
        assertEquals(391_500.0, d, 2_000.0)
        assertEquals(0.0, Geo.distance(45.0, 4.0, 45.0, 4.0), 1e-6)
    }

    @Test fun formats() {
        assertEquals("80 m", Geo.km(78.0))
        assertEquals("850 m", Geo.km(853.0))
        assertEquals("1,2 km", Geo.km(1_234.0))
        assertEquals("12 km", Geo.km(12_340.0))
        assertEquals("45 s", Geo.duration(45_000))
        assertEquals("12 min", Geo.duration(12 * 60_000L))
        assertEquals("1 h 05", Geo.duration(65 * 60_000L))
    }

    @Test fun statsSkipBadPointsPausesAndNoise() {
        val t0 = 1_000_000L
        val pts = listOf(
            Fix(t0, 45.0, 4.0, 200.0, 5f),
            Fix(t0 + 10_000, 45.001, 4.0, 203.0, 5f), // +3 m : bruit, pas compté
            Fix(t0 + 15_000, 46.0, 5.0, 203.0, 90f),  // imprécis : ignoré
            Fix(t0 + 20_000, 45.002, 4.0, 210.0, 5f), // +10 m depuis 200
            Fix(t0 + 30_000, 45.003, 4.0, 210.0, -5f), // reprise après pause : pas de distance
            Fix(t0 + 40_000, 45.004, 4.0, 202.0, 5f), // -8 m
        )
        val s = Geo.stats(pts)
        assertEquals(3 * 111.2, s.distance, 1.5)
        assertEquals(30_000L, s.movingMs)
        assertEquals(10.0, s.gain, 0.01)
        assertEquals(8.0, s.loss, 0.01)
    }

    @Test fun geoLinks() {
        val a = Geo.parseLink("geo:45.76,4.85?z=14")!!
        assertEquals(45.76, a.lat!!, 1e-9); assertEquals(4.85, a.lon!!, 1e-9); assertEquals(14.0, a.zoom!!, 1e-9)
        val b = Geo.parseLink("geo:0,0?q=12+rue+de+la+R%C3%A9publique%2C+Lyon")!!
        assertNull(b.lat); assertEquals("12 rue de la République, Lyon", b.query)
        val c = Geo.parseLink("geo:0,0?q=45.5,4.2(Chez%20moi)")!!
        assertEquals(45.5, c.lat!!, 1e-9); assertEquals("Chez moi", c.label); assertNull(c.query)
        val d = Geo.parseLink("https://www.openstreetmap.org/?mlat=45.75&mlon=4.84#map=17/45.75/4.84")!!
        assertEquals(45.75, d.lat!!, 1e-9); assertEquals(17.0, d.zoom!!, 1e-9)
        val e = Geo.parseLink("https://www.openstreetmap.org/#map=12/48.85/2.35")!!
        assertEquals(2.35, e.lon!!, 1e-9)
        assertNull(Geo.parseLink("geo:0,0"))
        assertNull(Geo.parseLink("geo:95,4"))
        // Aller-retour : le lien partagé se relit.
        val back = Geo.parseLink(Geo.shareUrl(45.123456, 4.5))!!
        assertEquals(45.123456, back.lat!!, 1e-9); assertEquals(4.5, back.lon!!, 1e-9)
    }

    @Test fun photonResults() {
        val json = """{"features":[
          {"geometry":{"coordinates":[4.8592,45.7599]},"properties":{"name":"Gare Lyon Part Dieu","street":"Place Charles Béraudier","city":"Lyon","postcode":"69003","countrycode":"FR","country":"France"}},
          {"geometry":{"coordinates":[4.83,45.76]},"properties":{"housenumber":"12","street":"Rue Mercière","city":"Lyon","postcode":"69002","countrycode":"FR"}},
          {"geometry":{"coordinates":[4.83,45.76]},"properties":{"housenumber":"12","street":"Rue Mercière","city":"Lyon","postcode":"69002","countrycode":"FR"}},
          {"geometry":{"coordinates":[7.44,46.95]},"properties":{"name":"Berne","countrycode":"CH","country":"Suisse"}}
        ]}"""
        val r = Online.parseFound(json)
        assertEquals(3, r.size)
        assertEquals("Gare Lyon Part Dieu", r[0].name)
        assertEquals("Place Charles Béraudier, 69003 Lyon", r[0].detail)
        assertEquals(45.7599, r[0].lat, 1e-9)
        assertEquals("12 Rue Mercière", r[1].name); assertEquals("69002 Lyon", r[1].detail)
        assertEquals("Suisse", r[2].detail)
    }

    @Test fun routeUrlsAndInstructions() {
        assertEquals(
            "https://routing.openstreetmap.de/routed-bike/route/v1/driving/4.8357,45.764;4.859,45.7605?overview=full&geometries=geojson&steps=true",
            Online.routeUrl(Online.OSRM, Mode.BIKE, listOf(45.764 to 4.8357, 45.7605 to 4.859)),
        )
        assertTrue(Online.routeUrl("https://osrm.example.fr/", Mode.CAR, listOf(1.0 to 2.0, 5.0 to 6.0, 3.0 to 4.0)).startsWith("https://osrm.example.fr/route/v1/car/2,1;6,5;4,3?"))
        assertEquals("Tourne à droite sur Rue Garibaldi", Online.instruction("turn", "right", "Rue Garibaldi", "", 0, ""))
        assertEquals("Prends la 2e sortie au rond-point sur D 906", Online.instruction("roundabout", "right", "", "D 906", 2, ""))
        assertEquals("Prends la 1re sortie au rond-point", Online.instruction("roundabout", "", "", "", 1, ""))
        assertEquals("Pars par Rue Henri Germain", Online.instruction("depart", "right", "Rue Henri Germain", "", 0, ""))
        assertEquals("Tu es arrivé (à droite)", Online.instruction("arrive", "right", "X", "", 0, ""))
        assertNull(Online.instruction("new name", "straight", "", "", 0, ""))
        assertNull(Online.instruction("exit roundabout", "", "X", "", 0, ""))
    }

    @Test fun osrmResponse() {
        val json = """{"code":"Ok","routes":[{"distance":3752.2,"duration":564,"geometry":{"coordinates":[[4.8357,45.764],[4.84,45.762],[4.859,45.7605]]},
          "legs":[{"steps":[
            {"distance":112.1,"name":"Rue Henri Germain","maneuver":{"type":"depart","modifier":"right","location":[4.835663,45.763837]}},
            {"distance":256.4,"name":"Rue Président Édouard Herriot","maneuver":{"type":"turn","modifier":"right","location":[4.834222,45.763814]}},
            {"distance":0,"name":"","maneuver":{"type":"exit roundabout","location":[4.84,45.762]}},
            {"distance":0,"name":"Tunnel","maneuver":{"type":"arrive","modifier":"right","location":[4.858201,45.760469]}}]}]}]}"""
        val r = Online.parseRoute(json, Mode.CAR)!!
        assertEquals(3, r.line.size)
        assertEquals(3, r.steps.size)
        assertEquals("Tourne à droite sur Rue Président Édouard Herriot", r.steps[1].text)
        assertEquals("9 min · 3,8 km", Online.summary(r))
        assertNull(Online.parseRoute("""{"code":"NoRoute","message":"Impossible"}""", Mode.FOOT))
    }

    @Test fun routeWithStops() {
        val json = """{"code":"Ok","routes":[{"distance":2000,"duration":600,"geometry":{"coordinates":[[1,1],[2,2],[3,3]]},"legs":[
          {"steps":[{"distance":500,"name":"Rue A","maneuver":{"type":"depart","location":[1,1]}},
                    {"distance":0,"name":"Rue A","maneuver":{"type":"arrive","location":[2,2]}}]},
          {"steps":[{"distance":500,"name":"Rue A","maneuver":{"type":"depart","location":[2,2]}},
                    {"distance":500,"name":"Rue B","maneuver":{"type":"turn","modifier":"left","location":[2.5,2.5]}},
                    {"distance":0,"name":"Rue B","maneuver":{"type":"arrive","location":[3,3]}}]}]}]}"""
        val r = Online.parseRoute(json, Mode.FOOT)!!
        assertEquals(listOf("Pars par Rue A", "Étape 1 atteinte", "Tourne à gauche sur Rue B", "Tu es arrivé"), r.steps.map { it.text })
        // Position le long du trajet, consignes tues comprises.
        assertEquals(listOf(0.0, 500.0, 1000.0, 1500.0), r.steps.map { it.at })
    }

    @Test fun guidance() {
        // Trajet plein est sur l'équateur : 0,01° ≈ 1113 m. Étape intermédiaire au milieu.
        val line = (0..10).map { doubleArrayOf(it * 0.002, 0.0) }
        val len = 0.02 * 111_195.0
        val steps = listOf(
            Step("Pars", 0.0, 0.0, 0.0, 0.0),
            Step("Étape 1 atteinte", 0.0, 0.0, 0.01, len / 2),
            Step("Tourne à gauche", 0.0, 0.0, 0.015, len * 0.75),
            Step("Tu es arrivé", 0.0, 0.0, 0.02, len),
        )
        val g = Guide(Route(Mode.FOOT, len, 1800.0, line, steps, listOf(len / 2, len / 2)))
        var st = g.update(0.0001, 0.001) // ~11 m au nord du tracé, à 111 m du départ
        assertEquals(111.0, st.along, 2.0)
        assertEquals(11.0, st.off, 1.0)
        assertEquals("Étape 1 atteinte", st.next!!.text)
        assertEquals(len / 2 - 111, st.toNext, 2.0)
        assertEquals(0, st.legsDone)
        assertFalse(Guide.isOff(st.off, 10f, Mode.FOOT))
        st = g.update(0.0, 0.0101)
        assertEquals(1, st.legsDone)
        assertEquals("Tourne à gauche", st.next!!.text)
        assertEquals(900.0, st.remainingSeconds, 20.0)
        st = g.update(0.001, 0.016) // 111 m à côté : hors du tracé
        assertTrue(Guide.isOff(st.off, 10f, Mode.FOOT))
        assertTrue(Guide.isOff(st.off, 10f, Mode.CAR))
        assertFalse(Guide.isOff(st.off, 200f, Mode.FOOT)) // GPS imprécis : on tolère davantage
        st = g.update(0.0, 0.0199)
        assertTrue(st.arrived)
        assertEquals("250 m", Guide.distance(257.0))
        assertEquals("1,5 km", Guide.distance(1520.0))
    }

    @Test fun plan() {
        val a = Stop("A", 1.0, 1.0); val b = Stop("B", 2.0, 2.0); val c = Stop("C", 3.0, 3.0)
        val p = Plan()
        assertFalse(p.active)
        p.start(Stop.mine(), null)
        assertFalse(p.complete)
        assertTrue(p.add(b)) // remplit l'arrivée vide
        assertTrue(p.complete)
        assertNull(p.points(null)) // ma position inconnue
        assertEquals(listOf(9.0 to 9.0, 2.0 to 2.0), p.points(9.0 to 9.0))
        assertTrue(p.add(c)) // étape avant l'arrivée
        assertEquals(listOf("Ma position", "C", "B"), p.stops.map { it!!.name })
        assertEquals(listOf("A", "1", "B"), (0..2).map { p.label(it) })
        assertEquals("l'étape 1", p.role(1))
        p.reverse()
        assertEquals(listOf("B", "C", "Ma position"), p.stops.map { it!!.name })
        p.move(0, 1)
        assertEquals(listOf("C", "B", "Ma position"), p.stops.map { it!!.name })
        p.move(2, 1) // hors limites : rien
        p.remove(1)
        assertEquals(2, p.size)
        p.remove(0) // deux points : l'emplacement est vidé
        assertEquals(listOf(null, Stop.mine()), p.stops)
        p.set(0, a)
        val copy = Plan().apply { restore(p.save()) }
        assertEquals(p.stops, copy.stops)
        repeat(20) { p.addVia() }
        assertEquals(Plan.MAX, p.size)
        assertEquals(-1, p.addVia())
        assertFalse(p.canAdd)
    }

    @Test fun fitMarginsLeaveRoom() {
        assertEquals(148 to 248, fr.carte.map.fitMargins(800, 100, 200, 48))
        // Peu de place : l'air autour du cadre diminue d'abord…
        assertEquals(115 to 485, fr.carte.map.fitMargins(800, 100, 470, 48))
        // … puis les marges elles-mêmes ; un quart de l'écran reste à cadrer.
        val (t, b) = fr.carte.map.fitMargins(800, 100, 700, 48)
        assertTrue(t + b <= 600)
        assertTrue(b > t)
    }

    @Test fun gpx() {
        val x = Gpx.write("Balade <du> dimanche", listOf(
            Fix(0, 45.0, 4.0, 200.0, 5f), Fix(1_000, 45.001, 4.0, Double.NaN, 5f), Fix(2_000, 45.002, 4.0, 201.0, -5f),
        ))
        assertTrue(x.contains("<name>Balade &lt;du&gt; dimanche</name>"))
        assertTrue(x.contains("""<trkpt lat="45" lon="4"><ele>200.0</ele><time>1970-01-01T00:00:00Z</time></trkpt>"""))
        assertEquals(2, Regex("<trkseg>").findAll(x).count()) // la reprise ouvre un segment
        assertEquals("Trajet - lundi.gpx", Gpx.fileName("Trajet / lundi"))
    }

    @Test fun offlineTileCount() {
        // Une tuile au zoom 0, 4 au zoom 1 pour le monde entier.
        assertEquals(1L + 4L, Geo.tileCount(85.0, -85.0, 179.9, -179.9, 0, 1))
        // Lyon (~ 16 × 13 km), zooms 3 à 14 : une tuile du zoom 14 couvre ~ 1,7 km, soit ~ 140 tuiles.
        val n = Geo.tileCount(45.82, 45.70, 4.95, 4.75, 3, 14)
        assertTrue("$n", n in 100..200)
        assertEquals(85.0511, Geo.tileLat(0, 0), 1e-3)
    }
}

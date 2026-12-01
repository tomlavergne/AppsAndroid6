package fr.spotmarine

import fr.spotmarine.util.Nav
import fr.spotmarine.util.WindRelation
import org.junit.Assert.assertEquals
import org.junit.Test

class NavTest {
    @Test fun cardinals() {
        assertEquals("N", Nav.cardinal(0.0))
        assertEquals("N", Nav.cardinal(359.0))
        assertEquals("OSO", Nav.cardinal(245.0))
        assertEquals("SO", Nav.cardinal(225.0))
        assertEquals("ENE", Nav.cardinal(-292.5))
        assertEquals(6, Nav.sector8(268.0))
        assertEquals(0, Nav.sector8(350.0))
    }

    @Test fun relationToBeachFacingWest() {
        val facing = 260 // La Torche
        assertEquals(WindRelation.ONSHORE, Nav.relation(270.0, facing))
        assertEquals(WindRelation.SIDE_ON, Nav.relation(215.0, facing))
        assertEquals(WindRelation.SIDE, Nav.relation(350.0, facing))
        assertEquals(WindRelation.SIDE_OFF, Nav.relation(40.0, facing))
        assertEquals(WindRelation.OFFSHORE, Nav.relation(80.0, facing))
    }

    @Test fun beaufort() {
        assertEquals(0, Nav.beaufort(0.5))
        assertEquals(4, Nav.beaufort(12.0))
        assertEquals(7, Nav.beaufort(30.0))
        assertEquals(8, Nav.beaufort(34.0))
        assertEquals(12, Nav.beaufort(70.0))
    }
}

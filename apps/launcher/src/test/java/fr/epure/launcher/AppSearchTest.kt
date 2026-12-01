package fr.epure.launcher

import fr.epure.launcher.data.AppSearch
import org.junit.Assert.assertEquals
import org.junit.Test

class AppSearchTest {
    private val apps = listOf("Appareil photo", "Paramètres", "Play Store", "Previ", "Météo France", "Réveil")

    private fun search(q: String) = AppSearch.filter(apps, q) { it }

    @Test fun emptyQueryKeepsList() = assertEquals(apps, search("  "))

    @Test fun accentsAndCaseIgnored() {
        assertEquals(listOf("Paramètres"), search("parametres"))
        assertEquals(listOf("Météo France"), search("METEO"))
        assertEquals(listOf("Réveil"), search("REVE"))
    }

    @Test fun startsWithBeforeWordStartBeforeContains() {
        // Trois noms commencent par « p » ; « Appareil photo » a seulement un mot qui commence par « p »
        assertEquals(listOf("Paramètres", "Play Store", "Previ", "Appareil photo"), search("p"))
        assertEquals(listOf("Appareil photo"), search("photo"))
        assertEquals(listOf("Appareil photo", "Paramètres"), search("ar")) // même pertinence : ordre d'origine
    }

    @Test fun matchesRenamedLabel() {
        val renamed = mapOf("Previ" to "Vent")
        assertEquals(listOf("Previ"), AppSearch.filter(apps, "vent") { renamed[it] ?: it })
    }

    @Test fun noMatch() = assertEquals(emptyList<String>(), search("zzz"))
}

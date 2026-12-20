package fr.reglages

import fr.reglages.data.Suite
import fr.reglages.data.SuiteApp
import fr.suite.core.ui.SuiteTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test
    fun suiteAppsAreUnique() {
        assertEquals(Suite.apps.size, Suite.apps.map { it.pkg }.toSet().size)
        assertEquals("Téléphone", Suite.name(Suite.PHONE))
        assertTrue(Suite.apps.any { it.pkg == Suite.SELF })
    }

    @Test
    fun defaultSummary() {
        val messages = SuiteApp(Suite.MESSAGES, "Messages")
        assertEquals("Messages ✓", Suite.defaultSummary(Suite.MESSAGES, "Messages", messages))
        assertEquals("Actuellement SMS/MMS : touche pour choisir Messages", Suite.defaultSummary("com.android.mms", "SMS/MMS", messages))
        assertEquals("Actuellement com.x : touche pour choisir Messages", Suite.defaultSummary("com.x", null, messages))
        assertEquals("Aucune : touche pour choisir Messages", Suite.defaultSummary(null, null, messages))
    }

    @Test
    fun themeValuesAreSanitized() {
        assertEquals(SuiteTheme.DEFAULT, SuiteTheme.sanitize(null, null))
        assertEquals(SuiteTheme.DEFAULT, SuiteTheme.sanitize(9, "fluo"))
        assertEquals(SuiteTheme.Values(1, "coral"), SuiteTheme.sanitize(1, "coral"))
        assertEquals(0, SuiteTheme.DEFAULT.mode)
        assertEquals("white", SuiteTheme.DEFAULT.accent)
    }

    @Test
    fun systemThemeIsParsed() {
        assertEquals(SuiteTheme.Values(0, "white"), SuiteTheme.fromSystem("sombre white"))
        assertEquals(SuiteTheme.Values(1, "cyan"), SuiteTheme.fromSystem(" clair  cyan\n"))
        assertEquals(null, SuiteTheme.fromSystem(null))
        assertEquals(null, SuiteTheme.fromSystem("null"))
        assertEquals(null, SuiteTheme.fromSystem("clair fluo"))
        assertEquals(null, SuiteTheme.fromSystem("auto white"))
    }

    @Test fun toggleGoesToTheOppositeOfWhatIsShown() {
        val dark = fr.suite.core.ui.ThemeMode.DARK.ordinal
        val light = fr.suite.core.ui.ThemeMode.LIGHT.ordinal
        val system = fr.suite.core.ui.ThemeMode.SYSTEM.ordinal
        assertEquals(light, fr.reglages.data.ThemeStore.toggled(dark, systemDark = true))
        assertEquals(dark, fr.reglages.data.ThemeStore.toggled(light, systemDark = true))
        // « Selon le système » : l'inverse de ce qu'Android montre.
        assertEquals(light, fr.reglages.data.ThemeStore.toggled(system, systemDark = true))
        assertEquals(dark, fr.reglages.data.ThemeStore.toggled(system, systemDark = false))
    }

    @Test
    fun systemThemeArgs() {
        // Les clés d'accent de la suite sont celles des surcouches d'Android épuré (accent-<clé>-<mode>.apk).
        assertEquals(listOf("sombre", "white"), fr.reglages.data.SystemTheme.args(dark = true, accent = "white"))
        assertEquals(listOf("clair", "cyan"), fr.reglages.data.SystemTheme.args(dark = false, accent = "cyan"))
        assertEquals(
            listOf("white", "coral", "blue", "green", "purple", "yellow", "pink", "cyan"),
            fr.suite.core.ui.Accent.all.map { it.key },
        )
    }
}

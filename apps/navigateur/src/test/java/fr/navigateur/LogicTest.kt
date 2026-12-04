package fr.navigateur

import fr.navigateur.data.Days
import fr.navigateur.data.Engines
import fr.navigateur.data.Errors
import fr.navigateur.data.Files
import fr.navigateur.data.Reader
import fr.navigateur.data.SavedTab
import fr.navigateur.data.Tabs
import fr.navigateur.data.Url
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class LogicTest {
    private val ddg = Engines.default

    @Test
    fun addressOrSearch() {
        assertEquals("https://exemple.fr", Url.fromInput("exemple.fr", ddg))
        assertEquals("https://www.lemonde.fr/sport/", Url.fromInput("  www.lemonde.fr/sport/ ", ddg))
        assertEquals("https://localhost:8080/a", Url.fromInput("localhost:8080/a", ddg))
        assertEquals("https://192.168.1.1", Url.fromInput("192.168.1.1", ddg))
        assertEquals("http://exemple.fr/x", Url.fromInput("http://exemple.fr/x", ddg))
        assertEquals("about:blank", Url.fromInput("about:blank", ddg))
        assertEquals("https://duckduckgo.com/?q=m%C3%A9t%C3%A9o+brest", Url.fromInput("météo brest", ddg))
        assertEquals("https://duckduckgo.com/?q=kotlin", Url.fromInput("kotlin", ddg))
        assertEquals("https://duckduckgo.com/?q=1%2B1", Url.fromInput("1+1", ddg))
        assertEquals("https://www.qwant.com/?q=a%26b", Url.fromInput("a&b", Engines.byId("qwant")))
        assertEquals("", Url.fromInput("   ", ddg))
        assertEquals(ddg, Engines.byId("inconnu"))
    }

    @Test
    fun display() {
        assertEquals("lemonde.fr", Url.display("https://www.lemonde.fr/"))
        assertEquals("exemple.fr/a?b=1", Url.display("http://exemple.fr/a?b=1"))
        assertEquals("", Url.display("about:blank"))
        assertEquals("lemonde.fr", Url.host("https://www.lemonde.fr/x"))
        assertEquals(null, Url.host("pas une adresse"))
        assertTrue(Url.isInternal("https://a.fr"))
        assertTrue(Url.isInternal("data:text/html,x"))
        assertFalse(Url.isInternal("tel:0612345678"))
        assertFalse(Url.isInternal("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(Url.isInternal("mailto:a@b.fr"))
    }

    @Test
    fun tabs() {
        val list = listOf(SavedTab("https://a.fr", "A"), SavedTab("", ""))
        assertEquals(list to 1, Tabs.read(Tabs.write(list, 1)))
        assertEquals(list to 1, Tabs.read(Tabs.write(list, 9))) // index ramené dans la liste
        assertEquals(emptyList<SavedTab>() to 0, Tabs.read("{"))
        assertEquals(emptyList<SavedTab>() to 0, Tabs.read(null))
    }

    @Test
    fun fileNames() {
        assertEquals("rapport.pdf", Files.name("attachment; filename=\"rapport.pdf\"", "https://a.fr/dl?id=3", "application/pdf"))
        assertEquals("été 2026.pdf", Files.name("attachment; filename*=UTF-8''%C3%A9t%C3%A9%202026.pdf", "https://a.fr/x", null))
        assertEquals("photo.jpg", Files.name(null, "https://a.fr/images/photo.jpg?w=200", "image/jpeg"))
        assertEquals("facture.pdf", Files.name(null, "https://a.fr/facture", "application/pdf; charset=binary"))
        assertEquals("telechargement", Files.name(null, "https://a.fr/", null))
        assertEquals("a_b.txt", Files.name("attachment; filename=\"a:b.txt\"", "https://a.fr/", null))
        assertEquals("evil.sh", Files.name("attachment; filename=\"../../evil.sh\"", "https://a.fr/", null))
        val taken = setOf("a.pdf", "a (1).pdf")
        assertEquals("a (2).pdf", Files.unique("a.pdf") { it in taken })
        assertEquals("b.pdf", Files.unique("b.pdf") { it in taken })
        assertEquals("notes (1)", Files.unique("notes") { it == "notes" })
        assertEquals(120, Files.clean("x".repeat(200) + ".pdf").length)
        assertTrue(Files.clean("x".repeat(200) + ".pdf").endsWith(".pdf"))
        assertEquals("820 ko", Files.size(820 * 1024))
        assertEquals("1,5 Mo", Files.size(1_572_864))
        assertEquals("12 octets", Files.size(12))
    }

    @Test
    fun historyDays() {
        val tz = TimeZone.getTimeZone("Europe/Paris")
        fun at(s: String) = LocalDateTime.parse(s).atZone(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli()
        val now = at("2026-12-04T10:00")
        assertEquals("Aujourd'hui", Days.label(at("2026-12-04T00:05"), now, tz))
        assertEquals("Hier", Days.label(at("2026-12-03T23:59"), now, tz))
        assertEquals("Mardi 1 décembre", Days.label(at("2026-12-01T12:00"), now, tz))
        assertEquals("3 décembre 2025", Days.label(at("2025-12-03T12:00"), now, tz))
        assertEquals(at("2026-12-04T00:00"), Days.startOfDay(now, tz))
    }

    @Test
    fun pages() {
        val e = Errors.page(3, 37, "https://<x>.fr", dark = true)
        assertTrue(e.contains("Site introuvable"))
        assertTrue(e.contains("https://&lt;x&gt;.fr"))
        assertFalse(e.contains("<x>"))
        assertEquals("Site dangereux", Errors.message(7, 39).first)
        assertEquals("Connexion non sécurisée", Errors.message(2, 50).first)
        val r = Reader.page("Titre <b>", "Auteur", "Le Site", "<p>Texte</p>", "https://a.fr/x", dark = false)
        assertTrue(r.contains("script-src 'none'"))
        assertTrue(r.contains("Titre &lt;b&gt;"))
        assertTrue(r.contains("<p>Texte</p>"))
        assertTrue(r.contains("Le Site · Auteur"))
    }
}

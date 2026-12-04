package fr.store

import fr.store.data.Catalog
import fr.store.data.Hash
import fr.store.data.Resolver
import fr.store.data.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {
    private val json = """
    { "schema": 1, "crashUrl": "https://exemple.fr/crash",
      "apps": [
        { "package": "fr.contacts", "name": "Contacts", "summary": "Carnet", "description": "…",
          "releases": [
            { "versionCode": 10, "versionName": "1.0", "channel": "stable", "minSdk": 23, "url": "https://x/10.apk", "size": 100, "sha256": "AA", "changes": ["Premier"] },
            { "versionCode": 12, "versionName": "1.1", "channel": "beta", "minSdk": 23, "url": "https://x/12.apk", "sha256": "bb" },
            { "versionCode": 11, "versionName": "1.0.1", "channel": "stable", "minSdk": 23, "url": "https://x/11.apk", "sha256": "cc", "withdrawn": true },
            { "versionCode": 13, "versionName": "2.0", "channel": "stable", "minSdk": 30, "url": "https://x/13.apk", "sha256": "dd" },
            { "versionCode": "abîmé" }
          ] },
        { "name": "Sans paquet" }
      ] }
    """.trimIndent()

    private val catalog = Catalog.parse(json)
    private val contacts = catalog.apps.single()

    @Test
    fun parse() {
        assertEquals("https://exemple.fr/crash", catalog.crashUrl)
        assertEquals(4, contacts.releases.size)
        assertEquals("aa", contacts.releases[0].sha256)
        assertEquals(listOf("Premier"), contacts.releases[0].changes)
        assertTrue(contacts.releases[2].withdrawn)
    }

    @Test(expected = IllegalArgumentException::class)
    fun newerSchemaRefused() {
        Catalog.parse("""{ "schema": 99, "apps": [] }""")
    }

    @Test
    fun sections() {
        fun e(name: String, cat: String) = Resolver.entry(contacts.copy(name = name, category = cat), Catalog.STABLE, 23, null)
        val list = listOf(e("Notes", "Organisation"), e("Zèbre", ""), e("Appels", "Communication"), e("Tâches", "Organisation"), e("Jeu", "Jeux"))
        val s = Resolver.sections(list, listOf("Communication", "Organisation"))
        assertEquals(listOf("Communication", "Organisation", "Jeux", "Autres"), s.map { it.first })
        assertEquals(listOf("Notes", "Tâches"), s[1].second.map { it.app.name })
        val parsed = Catalog.parse("""{ "categories": ["A", "B"], "apps": [ { "package": "p", "category": "B", "releases": [] } ] }""")
        assertEquals(listOf("A", "B"), parsed.categories)
        assertEquals("B", parsed.apps.single().category)
    }

    @Test
    fun channels() {
        assertEquals(10L, Resolver.best(contacts, Catalog.STABLE, 23)?.versionCode)
        assertEquals(12L, Resolver.best(contacts, Catalog.BETA, 23)?.versionCode)
        // minSdk : la 2.0 seulement à partir d'Android 11.
        assertEquals(13L, Resolver.best(contacts, Catalog.STABLE, 30)?.versionCode)
        assertNull(Resolver.best(contacts, Catalog.STABLE, 21))
    }

    @Test
    fun states() {
        assertEquals(State.NOT_INSTALLED, Resolver.entry(contacts, Catalog.STABLE, 23, null).state)
        assertEquals(State.UPDATE, Resolver.entry(contacts, Catalog.STABLE, 23, 1).state)
        assertEquals(State.UP_TO_DATE, Resolver.entry(contacts, Catalog.STABLE, 23, 10).state)
        // Version installée retirée, rien de plus récent en stable : on le signale.
        assertEquals(State.WITHDRAWN, Resolver.entry(contacts, Catalog.STABLE, 23, 11).state)
        // En bêta, la 12 corrige la 11 retirée.
        assertEquals(State.UPDATE, Resolver.entry(contacts, Catalog.BETA, 23, 11).state)
        // Une bêta installée reste « à jour » quand on revient en stable : pas de retour en arrière.
        assertEquals(State.UP_TO_DATE, Resolver.entry(contacts, Catalog.STABLE, 23, 12).state)
        assertEquals(State.UNAVAILABLE, Resolver.entry(contacts, Catalog.STABLE, 21, null).state)
    }

    @Test
    fun abiSplits() {
        val c = Catalog.parse(
            """{ "apps": [ { "package": "fr.spotmarine", "releases": [
                { "versionCode": 5, "abi": "armeabi-v7a", "url": "https://x/v7.apk", "sha256": "a" },
                { "versionCode": 5, "abi": "arm64-v8a", "url": "https://x/v8.apk", "sha256": "b" } ] } ] }""",
        ).apps.single()
        assertEquals("arm64-v8a", Resolver.best(c, Catalog.STABLE, 23, listOf("arm64-v8a", "armeabi-v7a", "armeabi"))?.abi)
        assertEquals("armeabi-v7a", Resolver.best(c, Catalog.STABLE, 23, listOf("armeabi-v7a", "armeabi"))?.abi)
        assertNull(Resolver.best(c, Catalog.STABLE, 23, listOf("x86_64")))
    }

    @Test
    fun hashes() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Hash.sha256("abc".toByteArray()))
        assertEquals("FB:C4:00", Hash.fingerprint("fbc400"))
        assertEquals("2 Ko", Hash.size(1500))
        assertEquals("4,2 Mo", Hash.size(4_400_000))
    }
}

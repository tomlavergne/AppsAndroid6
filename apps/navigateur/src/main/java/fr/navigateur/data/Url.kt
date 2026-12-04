package fr.navigateur.data

import java.net.URI

/** Adresses : ce qui est tapé dans la barre devient une adresse ou une recherche. Kotlin pur, testé sur JVM. */
object Url {
    private val SCHEMES = listOf("http://", "https://", "about:", "file://", "data:", "view-source:", "moz-extension://", "resource://")
    private val HOST = Regex("^(localhost|(\\d{1,3}\\.){3}\\d{1,3}|([a-z0-9]([a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,63})(:\\d{1,5})?([/?#].*)?$", RegexOption.IGNORE_CASE)

    /** « exemple.fr » → https://exemple.fr ; « météo brest » → recherche ; une adresse complète reste telle quelle. */
    fun fromInput(text: String, engine: Engine): String {
        val t = text.trim()
        if (t.isEmpty()) return ""
        if (SCHEMES.any { t.startsWith(it, ignoreCase = true) }) return t
        if (!t.contains(' ') && HOST.matches(t)) return "https://$t"
        return engine.search(t)
    }

    /** Affichage court dans la barre : sans « https:// », « www. » ni « / » final. */
    fun display(url: String): String {
        if (url.isEmpty() || url == "about:blank") return ""
        return url.removePrefix("https://").removePrefix("http://").removePrefix("www.").removeSuffix("/")
    }

    /** Nom du site (« lemonde.fr »), ou null. */
    fun host(url: String): String? = runCatching { URI(url).host }.getOrNull()?.removePrefix("www.")?.ifEmpty { null }

    fun isWeb(url: String) = url.startsWith("http://", true) || url.startsWith("https://", true)

    /**
     * Adresses que le navigateur ouvre lui-même ; les autres (tel:, mailto:, intent:, market:…) sont confiées
     * à l'app du téléphone qui sait les traiter.
     */
    fun isInternal(url: String): Boolean {
        val scheme = url.substringBefore(':', "").lowercase()
        return scheme in setOf("http", "https", "about", "data", "blob", "file", "moz-extension", "resource", "view-source", "javascript")
    }
}

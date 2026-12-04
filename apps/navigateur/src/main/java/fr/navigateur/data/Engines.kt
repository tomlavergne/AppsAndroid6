package fr.navigateur.data

import java.net.URLEncoder

/** Un moteur de recherche : [url] contient %s à la place des mots cherchés. */
data class Engine(val id: String, val name: String, val url: String) {
    fun search(query: String): String = url.replace("%s", URLEncoder.encode(query, "UTF-8"))
}

object Engines {
    val all = listOf(
        Engine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
        Engine("qwant", "Qwant", "https://www.qwant.com/?q=%s"),
        Engine("google", "Google", "https://www.google.fr/search?q=%s"),
        Engine("ecosia", "Ecosia", "https://www.ecosia.org/search?q=%s"),
        Engine("startpage", "Startpage", "https://www.startpage.com/do/search?query=%s"),
    )

    val default get() = all.first()

    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: default
}

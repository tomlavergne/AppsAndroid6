package fr.navigateur.data

import org.json.JSONArray
import org.json.JSONObject

/** Onglet gardé d'un lancement à l'autre (jamais les onglets privés). */
data class SavedTab(val url: String, val title: String)

object Tabs {
    fun write(tabs: List<SavedTab>, current: Int): String = JSONObject()
        .put("current", current)
        .put("tabs", JSONArray().apply { tabs.forEach { put(JSONObject().put("url", it.url).put("title", it.title)) } })
        .toString()

    /** Onglets et index de l'onglet courant (ramené dans la liste). */
    fun read(json: String?): Pair<List<SavedTab>, Int> = runCatching {
        val o = JSONObject(json ?: return emptyList<SavedTab>() to 0)
        val a = o.getJSONArray("tabs")
        val tabs = (0 until a.length()).map { a.getJSONObject(it).let { t -> SavedTab(t.optString("url"), t.optString("title")) } }
        tabs to o.optInt("current").coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    }.getOrDefault(emptyList<SavedTab>() to 0)
}

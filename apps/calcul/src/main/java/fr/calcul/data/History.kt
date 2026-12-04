package fr.calcul.data

import org.json.JSONArray
import org.json.JSONObject

/** Un calcul passé : l'expression, son résultat (forme reprise dans une expression) et sa date. */
data class Entry(val expr: String, val result: String, val time: Long)

/** Historique des calculs : le plus récent en premier, 100 au plus. Kotlin pur, testé sur JVM. */
object History {
    const val MAX = 100

    fun add(list: List<Entry>, e: Entry): List<Entry> {
        // Le même calcul refait aussitôt n'est pas répété.
        val rest = if (list.firstOrNull()?.let { it.expr == e.expr && it.result == e.result } == true) list.drop(1) else list
        return (listOf(e) + rest).take(MAX)
    }

    fun write(list: List<Entry>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("e", it.expr).put("r", it.result).put("t", it.time)) }
    }.toString()

    fun read(json: String?): List<Entry> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Entry(it.getString("e"), it.getString("r"), it.optLong("t")) } }
    }.getOrDefault(emptyList())
}

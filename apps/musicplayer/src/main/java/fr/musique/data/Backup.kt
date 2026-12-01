package fr.musique.data

import fr.musique.tags.PathMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * Sauvegarde des likés et playlists dans un fichier JSON. À l'import, chaque titre est retrouvé
 * par son chemin exact, sinon par son chemin relatif au stockage (carte SD ↔ mémoire interne,
 * autre téléphone), sinon par son nom de fichier s'il est unique.
 */
object Backup {
    class Data(val liked: List<String>, val playlists: List<Pair<String, List<String>>>)

    fun toJson(liked: List<String>, playlists: List<Playlist>, savedAt: Long): String = JSONObject().apply {
        put("format", "musique-backup")
        put("version", 1)
        put("savedAt", savedAt)
        put("liked", JSONArray(liked))
        put("playlists", JSONArray().apply {
            playlists.forEach { p -> put(JSONObject().put("name", p.name).put("tracks", JSONArray(p.paths))) }
        })
    }.toString(2)

    fun fromJson(json: String): Data {
        val o = JSONObject(json)
        require(o.optString("format") == "musique-backup") { "Ce fichier n'est pas une sauvegarde de Musique." }
        fun strings(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getString(it) }
        val playlists = o.optJSONArray("playlists")?.let { arr ->
            (0 until arr.length()).map { i ->
                val p = arr.getJSONObject(i)
                p.getString("name") to strings(p.optJSONArray("tracks"))
            }
        }.orEmpty()
        return Data(strings(o.optJSONArray("liked")), playlists)
    }

    /** Associe chaque chemin sauvegardé à un chemin de la bibliothèque actuelle (null si introuvable). */
    class Resolver(libraryPaths: Collection<String>) {
        private val exact = libraryPaths.toHashSet()
        private val byRelative = libraryPaths.groupBy { relative(it) }
        private val byName = libraryPaths.groupBy { it.substringAfterLast('/').lowercase() }

        fun resolve(saved: String): String? {
            if (saved in exact) return saved
            byRelative[relative(saved)]?.singleOrNull()?.let { return it }
            return byName[saved.substringAfterLast('/').lowercase()]?.singleOrNull()
        }

        private fun relative(path: String) = (PathMap.split(path)?.second ?: path).lowercase()
    }
}

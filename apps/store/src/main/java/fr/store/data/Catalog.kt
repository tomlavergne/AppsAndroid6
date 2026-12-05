package fr.store.data

import org.json.JSONArray
import org.json.JSONObject

/** Une version publiée d'une app (une release GitHub). */
data class Release(
    val versionCode: Long,
    val versionName: String,
    /** « stable » ou « beta ». */
    val channel: String,
    val minSdk: Int,
    val url: String,
    val size: Long,
    val sha256: String,
    val date: String,
    val changes: List<String>,
    val withdrawn: Boolean,
    /** Processeur visé (« arm64-v8a »…) quand l'app est publiée en un APK par architecture ; null = tous. */
    val abi: String? = null,
)

data class CatalogApp(
    val pkg: String,
    val name: String,
    val summary: String,
    val description: String,
    val releases: List<Release>,
    /** Catégorie du Store (« Communication »…) ; vide = « Autres ». */
    val category: String = "",
    /** false : app indispensable (Réglages, Store), qu'on ne peut pas désinstaller depuis le Store. */
    val removable: Boolean = true,
)

data class Catalog(
    val schema: Int,
    val crashUrl: String,
    val apps: List<CatalogApp>,
    /** Ordre d'affichage des catégories. */
    val categories: List<String> = emptyList(),
) {
    companion object {
        const val SCHEMA = 1
        const val STABLE = "stable"
        const val BETA = "beta"

        /** Lit `index.json` ; une entrée illisible est ignorée plutôt que de tout bloquer. */
        fun parse(text: String): Catalog {
            val root = JSONObject(text)
            val schema = root.optInt("schema", 1)
            require(schema <= SCHEMA) { "Catalogue trop récent (format $schema) : mets d'abord le Store à jour." }
            val apps = root.optJSONArray("apps").objects().mapNotNull { a ->
                runCatching {
                    CatalogApp(
                        pkg = a.getString("package"),
                        name = a.optString("name", a.getString("package")),
                        summary = a.optString("summary"),
                        description = a.optString("description"),
                        category = a.optString("category").trim(),
                        removable = a.optBoolean("removable", true),
                        releases = a.optJSONArray("releases").objects().mapNotNull { r ->
                            runCatching {
                                Release(
                                    versionCode = r.getLong("versionCode"),
                                    versionName = r.optString("versionName", r.getLong("versionCode").toString()),
                                    channel = r.optString("channel", STABLE),
                                    minSdk = r.optInt("minSdk", 1),
                                    url = r.getString("url"),
                                    size = r.optLong("size", 0),
                                    sha256 = r.getString("sha256").lowercase(),
                                    date = r.optString("date"),
                                    changes = r.optJSONArray("changes").strings(),
                                    withdrawn = r.optBoolean("withdrawn", false),
                                    abi = r.optString("abi").takeIf { it.isNotBlank() },
                                )
                            }.getOrNull()
                        },
                    )
                }.getOrNull()
            }
            return Catalog(schema, root.optString("crashUrl"), apps, root.optJSONArray("categories").strings())
        }

        private fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

        private fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
    }
}

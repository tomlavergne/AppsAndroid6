package fr.suite.core.map

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Adresses des tuiles de la suite et règles du stockage commun. Kotlin pur, testé.
 *
 * Une tuile raster est désignée par une clé stable (« EsriLightBase@2.00/12/2101/1460 ») : l'app Carte
 * reconstruit l'adresse elle-même, les autres apps ne peuvent pas lui faire télécharger n'importe quoi.
 * Les ressources vectorielles sont désignées par leur adresse, limitée au serveur OpenFreeMap.
 */
object TileUrls {
    const val OFM_HOST = "tiles.openfreemap.org"
    private const val ORIGIN = 20037508.342789244

    /** Fonds Esri « Canvas » : clair / sombre, fond / noms. */
    enum class Esri(val service: String, val format: String, val transparent: Boolean) {
        EsriLightBase("World_Light_Gray_Base", "jpg", false),
        EsriDarkBase("World_Dark_Gray_Base", "jpg", false),
        EsriLightLabels("World_Light_Gray_Reference", "png32", true),
        EsriDarkLabels("World_Dark_Gray_Reference", "png32", true),
    }

    /** Densité ramenée à ×1..×3, au centième : fait partie du nom (une résolution = un jeu de tuiles). */
    fun density(d: Float) = (d.coerceIn(1f, 3f) * 100).roundToInt() / 100f

    fun sourceName(e: Esri, density: Float) = "${e.name}@${"%.2f".format(Locale.US, density(density))}"

    fun tileSize(density: Float) = (256 * density(density)).roundToInt()

    /** Clé d'une tuile raster. */
    fun key(source: String, z: Int, x: Int, y: Int) = "$source/$z/$x/$y"

    /** Lit une clé de source (« EsriDarkBase@1.50 ») ; null si inconnue. */
    fun parseSource(name: String): Pair<Esri, Float>? {
        val e = Esri.entries.firstOrNull { name.startsWith(it.name + "@") } ?: return null
        val d = name.substringAfter('@').toFloatOrNull() ?: return null
        if (d < 1f || d > 3f || sourceName(e, d) != name) return null
        return e to d
    }

    /** Esri ne rend ses fonds « Canvas » à la demande que jusqu'au zoom 15 ; ses tuiles toutes prêtes vont au 16. */
    const val EXPORT_MAX = 15
    const val ESRI_MAX = 16

    /**
     * Adresse Esri d'une tuile : jusqu'au zoom 15, service « export » rendu à 256 × densité pixels (net) ;
     * au zoom 16, tuile toute prête de 256 pixels, agrandie à l'affichage. Null si la clé est invalide.
     */
    fun esriUrl(source: String, z: Int, x: Int, y: Int): String? {
        val (e, d) = parseSource(source) ?: return null
        if (z !in 0..ESRI_MAX) return null
        val n = 1 shl z
        if (x !in 0 until n || y !in 0 until n) return null
        if (z > EXPORT_MAX) return "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/${e.service}/MapServer/tile/$z/$y/$x"
        val res = 2 * ORIGIN / n
        val minX = -ORIGIN + x * res
        val maxY = ORIGIN - y * res
        val px = tileSize(d)
        val dpi = (96 * density(d)).roundToInt()
        return String.format(
            Locale.US,
            "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/%s/MapServer/export" +
                "?bbox=%.2f,%.2f,%.2f,%.2f&bboxSR=3857&imageSR=3857&size=%d,%d&dpi=%d&format=%s&transparent=%b&f=image",
            e.service, minX, maxY - res, minX + res, maxY, px, px, dpi, e.format, e.transparent,
        )
    }

    /** Seules les ressources d'OpenFreeMap passent par le stockage commun (https, sans détour). */
    fun sharedWeb(url: String): Boolean {
        val u = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        return u.scheme == "https" && u.host == OFM_HOST && u.port == -1 && u.userInfo == null
    }

    private val VERSIONED = Regex("""/planet/\d{8}_[^/]+/""")

    /**
     * Combien de temps une ressource reste fraîche (ms). Les tuiles OpenFreeMap ont une version dans
     * l'adresse : elles ne changent jamais. Les styles et la description des tuiles changent chaque semaine.
     */
    fun maxAge(keyOrUrl: String): Long = when {
        keyOrUrl.startsWith("Esri") -> 60 * DAY
        VERSIONED.containsMatchIn(keyOrUrl) -> 365 * DAY
        keyOrUrl.contains("/fonts/") || keyOrUrl.contains("/sprites/") -> 30 * DAY
        else -> DAY
    }

    const val DAY = 24 * 3600 * 1000L
}

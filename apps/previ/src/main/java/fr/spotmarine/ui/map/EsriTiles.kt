package fr.spotmarine.ui.map

import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Fonds Esri « Dark / Light Gray Canvas » (gratuits, sans clé, certificat reconnu par Android 6), rendus à la
 * densité exacte de l'écran : chaque tuile est demandée au service « export » à 256 × densité pixels et
 * 96 × densité dpi, puis affichée pixel pour pixel. Côtes et textes restent nets, sans agrandissement.
 */
class EsriTiles private constructor(
    name: String,
    private val service: String,
    private val format: String,
    private val transparent: Boolean,
    private val density: Float,
) : OnlineTileSourceBase(
    // La densité fait partie du nom : chaque résolution a son propre cache disque.
    "$name@${"%.2f".format(Locale.US, density)}",
    3, 13, tileSize(density), if (format == "jpg") ".jpg" else ".png",
    arrayOf("https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/$service/MapServer/export"),
    "Esri, HERE, Garmin, © OpenStreetMap",
) {
    override fun getTileURLString(index: Long): String {
        val z = MapTileIndex.getZoom(index)
        val x = MapTileIndex.getX(index)
        val y = MapTileIndex.getY(index)
        // Emprise de la tuile en Web Mercator (EPSG:3857)
        val res = 2 * ORIGIN / (1 shl z)
        val minX = -ORIGIN + x * res
        val maxY = ORIGIN - y * res
        val px = tileSizePixels
        val dpi = (96 * density).roundToInt()
        return String.format(
            Locale.US,
            "%s?bbox=%.2f,%.2f,%.2f,%.2f&bboxSR=3857&imageSR=3857&size=%d,%d&dpi=%d&format=%s&transparent=%b&f=image",
            baseUrl, minX, maxY - res, minX + res, maxY, px, px, dpi, format, transparent,
        )
    }

    companion object {
        private const val ORIGIN = 20037508.342789244

        /** Taille de tuile en pixels physiques : 256 px « standard » × densité, bornée à ×1..×3. */
        private fun tileSize(density: Float) = (256 * density.coerceIn(1f, 3f)).roundToInt()

        fun darkBase(density: Float) = EsriTiles("EsriDarkBase", "World_Dark_Gray_Base", "jpg", false, density.coerceIn(1f, 3f))
        fun lightBase(density: Float) = EsriTiles("EsriLightBase", "World_Light_Gray_Base", "jpg", false, density.coerceIn(1f, 3f))
        fun lightLabels(density: Float) = EsriTiles("EsriLightLabels", "World_Light_Gray_Reference", "png32", true, density.coerceIn(1f, 3f))
        fun darkLabels(density: Float) = EsriTiles("EsriDarkLabels", "World_Dark_Gray_Reference", "png32", true, density.coerceIn(1f, 3f))
    }
}

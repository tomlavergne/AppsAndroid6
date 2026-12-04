package fr.suite.core.map

import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex

/**
 * Fonds Esri « Dark / Light Gray Canvas » (sans clé, certificat reconnu par Android 6), rendus à la
 * densité exacte de l'écran : chaque tuile est demandée à 256 × densité pixels puis affichée pixel pour
 * pixel. Côtes et textes restent nets. Même nom de source dans toutes les apps : tuiles partagées.
 */
class EsriTiles(val kind: TileUrls.Esri, density: Float, minZoom: Int, maxZoom: Int) : OnlineTileSourceBase(
    TileUrls.sourceName(kind, density),
    minZoom, maxZoom, TileUrls.tileSize(density), if (kind.format == "jpg") ".jpg" else ".png",
    arrayOf("https://server.arcgisonline.com/"),
    "Esri, HERE, Garmin, © OpenStreetMap",
) {
    override fun getTileURLString(index: Long): String =
        TileUrls.esriUrl(name(), MapTileIndex.getZoom(index), MapTileIndex.getX(index), MapTileIndex.getY(index)).orEmpty()

    companion object {
        fun base(dark: Boolean, density: Float, minZoom: Int, maxZoom: Int) =
            EsriTiles(if (dark) TileUrls.Esri.EsriDarkBase else TileUrls.Esri.EsriLightBase, density, minZoom, maxZoom)

        fun labels(dark: Boolean, density: Float, minZoom: Int, maxZoom: Int) =
            EsriTiles(if (dark) TileUrls.Esri.EsriDarkLabels else TileUrls.Esri.EsriLightLabels, density, minZoom, maxZoom)
    }
}

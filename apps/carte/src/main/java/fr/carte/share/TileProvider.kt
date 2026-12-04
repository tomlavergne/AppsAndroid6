package fr.carte.share

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import fr.carte.App
import fr.suite.core.map.TileUrls
import java.io.FileNotFoundException

/**
 * Sert le stockage de carte aux apps de la suite (lecture seule, permission signature
 * fr.suite.permission.SUITE) :
 * - `content://fr.carte.tiles/tile/<source>/<z>/<x>/<y>` : une tuile raster Esri ;
 * - `content://fr.carte.tiles/web?url=…` : une ressource OpenFreeMap (style, tuile vectorielle, police…).
 * Les adresses sont reconstruites ou vérifiées ici : rien d'autre ne peut être téléchargé.
 */
class TileProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Lecture seule")
        val store = App.instance.tiles
        val p = uri.pathSegments
        val file = when {
            p.size == 5 && p[0] == "tile" -> {
                val (z, x, y) = Triple(p[2].toIntOrNull(), p[3].toIntOrNull(), p[4].toIntOrNull())
                if (z == null || x == null || y == null) null
                else TileUrls.esriUrl(p[1], z, x, y)?.let { store.get(TileUrls.key(p[1], z, x, y), it) }
            }
            p.size == 1 && p[0] == "web" -> uri.getQueryParameter("url")
                ?.takeIf { TileUrls.sharedWeb(it) }
                ?.let { store.get(TileStore.WEB + it, it) }
            else -> null
        } ?: throw FileNotFoundException(uri.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
}

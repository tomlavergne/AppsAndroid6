package fr.suite.core.map

import android.content.Context
import android.graphics.drawable.Drawable
import android.net.Uri
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.osmdroid.tileprovider.MapTileProviderArray
import org.osmdroid.tileprovider.MapTileProviderBase
import org.osmdroid.tileprovider.MapTileProviderBasic
import org.osmdroid.tileprovider.modules.MapTileModuleProviderBase
import org.osmdroid.tileprovider.tilesource.BitmapTileSourceBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.util.MapTileIndex

/**
 * Stockage de carte commun à la suite, tenu par l'app Carte : les tuiles (raster Esri, vectorielles
 * OpenFreeMap) n'y sont enregistrées qu'une fois, quelle que soit l'app qui les affiche. Sans Carte,
 * chaque app retombe sur son propre petit cache.
 */
object SharedTiles {
    const val AUTHORITY = "fr.carte.tiles"
    private const val PACKAGE = "fr.carte"

    fun tileUri(source: String, z: Int, x: Int, y: Int): Uri =
        Uri.parse("content://$AUTHORITY/tile/$source/$z/$x/$y")

    fun webUri(url: String): Uri =
        Uri.Builder().scheme("content").authority(AUTHORITY).appendPath("web").appendQueryParameter("url", url).build()

    /** Carte est là et nous laisse lire son stockage (même signature que la suite). */
    fun available(ctx: Context): Boolean = runCatching {
        ctx.packageManager.resolveContentProvider(AUTHORITY, 0)?.packageName == PACKAGE
    }.getOrDefault(false)

    /** Tuiles raster : par le stockage commun si possible, sinon téléchargées et gardées par l'app. */
    fun rasterProvider(ctx: Context, source: ITileSource): MapTileProviderBase {
        val app = ctx.applicationContext
        if (!available(app)) return MapTileProviderBasic(app, source)
        return MapTileProviderArray(source, null, arrayOf(Module(app, source)))
    }

    private class Module(private val ctx: Context, private var source: ITileSource) : MapTileModuleProviderBase(4, 40) {
        override fun getName() = "Stockage commun (Carte)"
        override fun getThreadGroupName() = "sharedtiles"
        override fun getUsesDataConnection() = true
        override fun getMinimumZoomLevel() = source.minimumZoomLevel
        override fun getMaximumZoomLevel() = source.maximumZoomLevel
        override fun setTileSource(s: ITileSource) { source = s }

        override fun getTileLoader(): TileLoader = object : TileLoader() {
            override fun loadTile(index: Long): Drawable? {
                val uri = tileUri(source.name(), MapTileIndex.getZoom(index), MapTileIndex.getX(index), MapTileIndex.getY(index))
                return runCatching {
                    ctx.contentResolver.openInputStream(uri)?.use { (source as BitmapTileSourceBase).getDrawable(it) }
                }.getOrNull()
            }
        }
    }

    /**
     * Pour MapLibre (client OkHttp) : les ressources OpenFreeMap passent par le stockage commun.
     * En cas d'échec (Carte absente ou ancienne), la requête part normalement.
     */
    fun interceptor(ctx: Context): Interceptor {
        val app = ctx.applicationContext
        var shared: Boolean? = null
        return Interceptor { chain ->
            val req = chain.request()
            val url = req.url.toString()
            val use = shared ?: available(app).also { shared = it }
            if (req.method != "GET" || !use || !TileUrls.sharedWeb(url)) return@Interceptor chain.proceed(req)
            val bytes = runCatching { app.contentResolver.openInputStream(webUri(url))?.use { it.readBytes() } }.getOrNull()
                ?: return@Interceptor chain.proceed(req)
            val type = when {
                url.endsWith(".pbf") -> "application/x-protobuf"
                url.endsWith(".png") -> "image/png"
                else -> "application/json"
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .header("Cache-Control", "no-store")
                .body(bytes.toResponseBody(type.toMediaTypeOrNull()))
                .build()
        }
    }
}

package fr.messages.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import fr.messages.data.Part
import fr.messages.data.Threads
import java.io.File
import kotlin.math.max

/** Vignettes des photos (MMS ou pièces jointes en attente) et ouverture d'un média dans une autre app. */
object Media {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun cached(uri: Uri): Bitmap? = cache.get(uri.toString())

    /** Image réduite à environ [maxPx] de côté. Bloquant. */
    fun thumbnail(ctx: Context, uri: Uri, maxPx: Int = 720): Bitmap? {
        cache.get(uri.toString())?.let { return it }
        return runCatching {
            val cr = ctx.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
            cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }.getOrNull()?.also { cache.put(uri.toString(), it) }
    }

    /**
     * Ouvre une partie de MMS dans l'app adaptée (galerie, lecteur) : elle est copiée dans le cache
     * puis partagée par FileProvider, les autres apps n'ayant pas accès à la base des messages.
     */
    fun open(ctx: Context, part: Part): Boolean {
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(part.type) ?: "bin"
        val dir = File(ctx.cacheDir, "view").apply { mkdirs() }
        val f = File(dir, "part-${part.id}.$ext")
        return runCatching {
            if (!f.exists()) ctx.contentResolver.openInputStream(Threads.partUri(part.id))!!.use { input -> f.outputStream().use { input.copyTo(it) } }
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, part.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
            true
        }.getOrDefault(false)
    }

    /** Fichier pour une photo prise avec l'appareil photo. */
    fun cameraUri(ctx: Context): Uri {
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val f = File(dir, "photo-${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    }
}

package fr.galerie.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.InputStream

/** Décodage des images à la taille utile, dans le bon sens. */
object Bitmaps {
    /** Plus grande puissance de 2 qui garde l'image au moins aussi grande que [max] sur son grand côté. */
    fun sampleSize(width: Int, height: Int, max: Int): Int {
        var s = 1
        val side = maxOf(width, height)
        while (side / (s * 2) >= max) s *= 2
        return s
    }

    /** Rotation EXIF (0, 90, 180, 270) ; 0 si illisible. */
    fun rotation(open: () -> InputStream?): Int =
        runCatching { open()?.use { ExifInterface(it).rotationDegrees } }.getOrNull() ?: 0

    /** Image de [uri] dont le grand côté est proche de [max] (jamais plus de 2×), tournée selon l'EXIF. */
    fun decode(ctx: Context, uri: Uri, max: Int): Bitmap? = decode({ ctx.contentResolver.openInputStream(uri) }, max)

    fun decode(open: () -> InputStream?, max: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, max) }
        val bmp = open()?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        rotate(bmp, rotation(open))
    }.getOrNull()

    fun rotate(bmp: Bitmap, degrees: Int): Bitmap {
        if (degrees % 360 == 0) return bmp
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (out != bmp) bmp.recycle()
        return out
    }

    /** Grand côté maximal d'une image affichée en entier : assez pour zoomer, sans saturer la mémoire. */
    fun viewerMax(ctx: Context): Int {
        val dm = ctx.resources.displayMetrics
        val screen = maxOf(dm.widthPixels, dm.heightPixels)
        val byMemory = if (Runtime.getRuntime().maxMemory() < 256L * 1024 * 1024) 2048 else 3072
        return minOf(screen * 3 / 2, byMemory)
    }
}

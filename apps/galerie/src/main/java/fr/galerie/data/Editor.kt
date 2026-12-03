package fr.galerie.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File

/** Photo d'origine d'une retouche : [path], [relPath] et [date] servent à ranger la copie à côté d'elle. */
data class EditSource(val uri: Uri, val name: String, val date: Long, val path: String?, val relPath: String?)

/** Recadrage et rotation, enregistrés dans une copie JPEG : l'original n'est jamais modifié. */
object Editor {
    private val KEEP = arrayOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
    )

    /** Dossier de la copie (Android 10+) : celui de l'original s'il est dans DCIM ou Pictures, sinon Pictures/Galerie. */
    fun relativeDir(relPath: String?): String =
        relPath?.takeIf { it.startsWith("DCIM/", true) || it.startsWith("Pictures/", true) } ?: "Pictures/Galerie/"

    /**
     * Zone à garder, en pixels de l'image tournée de [rotation] degrés, à partir d'un cadre en fractions (0-1)
     * de cette même image : gauche, haut, droite, bas. Toujours au moins 1 pixel, et dans l'image.
     */
    fun cropRect(width: Int, height: Int, left: Float, top: Float, right: Float, bottom: Float): IntArray {
        val l = (left.coerceIn(0f, 1f) * width).toInt().coerceIn(0, width - 1)
        val t = (top.coerceIn(0f, 1f) * height).toInt().coerceIn(0, height - 1)
        val r = (right.coerceIn(0f, 1f) * width).toInt().coerceIn(l + 1, width)
        val b = (bottom.coerceIn(0f, 1f) * height).toInt().coerceIn(t + 1, height)
        return intArrayOf(l, t, r, b)
    }

    /** Enregistre [bitmap] comme copie de [src]. Bloquant. Renvoie le nom du fichier créé, ou null. */
    fun save(ctx: Context, bitmap: Bitmap, src: EditSource): String? = runCatching {
        val tmp = File(ctx.cacheDir, "retouche.jpg")
        tmp.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) error("compress") }
        copyExif(ctx, src.uri, tmp)
        try {
            if (Build.VERSION.SDK_INT >= 29) saveStore(ctx, tmp, src) else saveFile(ctx, tmp, src)
        } finally {
            tmp.delete()
        }
    }.getOrNull()

    private fun copyExif(ctx: Context, from: Uri, to: File) = runCatching {
        val old = ctx.contentResolver.openInputStream(from)?.use { ExifInterface(it) } ?: return@runCatching
        val out = ExifInterface(to.path)
        KEEP.forEach { tag -> old.getAttribute(tag)?.let { out.setAttribute(tag, it) } }
        out.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        out.saveAttributes()
    }

    private fun saveStore(ctx: Context, tmp: File, src: EditSource): String {
        val name = Grouping.editedName(src.name) { false } // Android ajoute « (1) » si le nom est pris.
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir(src.relPath))
            if (src.date > 0) put(MediaStore.Images.ImageColumns.DATE_TAKEN, src.date)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values) ?: error("insert")
        try {
            r.openOutputStream(uri)!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            r.delete(uri, null, null)
            throw e
        }
        return name
    }

    @Suppress("DEPRECATION") // Avant Android 10, les photos s'écrivent directement dans les dossiers partagés.
    private fun saveFile(ctx: Context, tmp: File, src: EditSource): String {
        val dir = src.path?.let { File(it).parentFile }?.takeIf { it.isDirectory && it.canWrite() }
            ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Galerie").apply { mkdirs() }
        val name = Grouping.editedName(src.name) { File(dir, it).exists() }
        val out = File(dir, name)
        tmp.inputStream().use { i -> out.outputStream().use { i.copyTo(it) } }
        MediaScannerConnection.scanFile(ctx, arrayOf(out.path), arrayOf("image/jpeg"), null)
        return name
    }
}

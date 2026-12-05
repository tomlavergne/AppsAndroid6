package fr.photo.cam

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Size
import androidx.camera.core.ImageCapture
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.OutputOptions
import androidx.exifinterface.media.ExifInterface
import fr.photo.data.Fmt
import java.io.File

/**
 * Où vont les photos et vidéos : DCIM/Camera, comme l'appareil photo d'origine.
 * Android 10+ : MediaStore (sans autorisation) ; avant : fichier, puis indexation dans la médiathèque.
 */
object Media {
    private const val DIR = "DCIM/Camera"

    /** Android 9 et moins : il faut l'autorisation d'écrire dans le stockage. */
    val needsStoragePermission get() = Build.VERSION.SDK_INT < 29

    @Suppress("DEPRECATION") // getExternalStoragePublicDirectory : seule voie avant Android 10
    private fun legacyDir(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Camera").apply { mkdirs() }

    /** Fichier d'une photo (Android 9 et moins) ; null à partir d'Android 10. */
    fun photoFile(now: Long): File? = if (Build.VERSION.SDK_INT >= 29) null else File(legacyDir(), Fmt.name("IMG", now, "jpg"))

    fun photoOutput(ctx: Context, now: Long, file: File?): ImageCapture.OutputFileOptions {
        if (file != null) return ImageCapture.OutputFileOptions.Builder(file).build()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, Fmt.name("IMG", now, "jpg"))
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, DIR)
        }
        return ImageCapture.OutputFileOptions.Builder(ctx.contentResolver, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values).build()
    }

    fun videoFile(now: Long): File? = if (Build.VERSION.SDK_INT >= 29) null else File(legacyDir(), Fmt.name("VID", now, "mp4"))

    fun videoOutput(ctx: Context, now: Long, file: File?): OutputOptions {
        if (file != null) return FileOutputOptions.Builder(file).build()
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, Fmt.name("VID", now, "mp4"))
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, DIR)
        }
        return MediaStoreOutputOptions.Builder(ctx.contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values).build()
    }

    /** Fichier écrit (Android 9 et moins) : l'indexer pour qu'il apparaisse dans la Galerie ; [done] reçoit son adresse. */
    fun scan(ctx: Context, file: File, mime: String, done: (Uri?) -> Unit) {
        MediaScannerConnection.scanFile(ctx.applicationContext, arrayOf(file.absolutePath), arrayOf(mime)) { _, uri -> done(uri) }
    }

    /** Vignette carrée d'une photo ou d'une vidéo ; null si elle n'existe plus. */
    fun thumbnail(ctx: Context, uri: Uri, video: Boolean, px: Int): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 29) return@runCatching ctx.contentResolver.loadThumbnail(uri, Size(px, px), null)
        if (video) {
            MediaMetadataRetriever().run {
                try { setDataSource(ctx, uri); getFrameAtTime(0) } finally { release() }
            }?.let { scale(it, px) }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
            val bmp = ctx.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@runCatching null
            val rot = ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
            rotate(bmp, rot)
        }
    }.getOrNull()

    /** Première image d'une vidéo enregistrée dans un fichier. */
    fun frame(file: File): Bitmap? = runCatching {
        MediaMetadataRetriever().run { try { setDataSource(file.path); getFrameAtTime(0) } finally { release() } }
    }.getOrNull()

    fun scale(b: Bitmap, px: Int): Bitmap {
        val k = px.toFloat() / minOf(b.width, b.height)
        return if (k >= 1f) b else Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
    }

    fun rotate(b: Bitmap, deg: Int): Bitmap {
        if (deg % 360 == 0) return b
        val m = android.graphics.Matrix().apply { postRotate(deg.toFloat()) }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    /** La photo ou vidéo existe encore (elle a pu être supprimée dans la Galerie). */
    fun exists(ctx: Context, uri: Uri): Boolean =
        runCatching { ctx.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count > 0 } ?: false }
            .getOrDefault(false)

    const val GALLERY = "fr.galerie"

    /** Ouvre la photo dans la Galerie de la suite (ou l'app de photos par défaut). */
    fun open(ctx: Context, uri: Uri, video: Boolean) {
        val mime = if (video) "video/*" else "image/*"
        val review = Intent("com.android.camera.action.REVIEW").setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val suite = Intent(review).setPackage(GALLERY)
        val any = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        for (i in listOf(suite, review, any)) {
            if (runCatching { ctx.startActivity(i) }.isSuccess) return
        }
    }
}

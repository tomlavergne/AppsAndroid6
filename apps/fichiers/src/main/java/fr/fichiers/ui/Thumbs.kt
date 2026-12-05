package fr.fichiers.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ThumbnailUtils
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import androidx.exifinterface.media.ExifInterface
import fr.fichiers.R
import fr.fichiers.data.Entry
import fr.fichiers.data.Kind
import java.io.File
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Vignettes des images et vidéos, en cache mémoire, chargées en tâche de fond (les plus récentes demandes d'abord). */
object Thumbs {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val pool = ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, object : LinkedBlockingDeque<Runnable>() {
        override fun offer(e: Runnable) = offerFirst(e)
    }).apply { allowCoreThreadTimeOut(true) }
    private val main = Handler(Looper.getMainLooper())

    fun has(e: Entry) = e.kind == Kind.IMAGE || e.kind == Kind.VIDEO

    /** Pose la vignette de [e] sur [view] ; [fallback] pendant le chargement ou si elle échoue. */
    fun load(view: ImageView, e: Entry, size: Int, fallback: () -> Unit) {
        (view.getTag(R.id.thumb_task) as? Future<*>)?.cancel(false)
        val key = "${e.path}@${e.modified}@$size"
        view.setTag(R.id.thumb_key, key)
        cache.get(key)?.let { view.scaleType = ImageView.ScaleType.CENTER_CROP; view.setImageBitmap(it); return }
        fallback()
        view.setTag(R.id.thumb_task, pool.submit(Runnable {
            if (view.getTag(R.id.thumb_key) != key) return@Runnable
            val bmp = runCatching { make(e, size) }.getOrNull() ?: return@Runnable
            cache.put(key, bmp)
            main.post {
                if (view.getTag(R.id.thumb_key) == key) { view.scaleType = ImageView.ScaleType.CENTER_CROP; view.setImageBitmap(bmp) }
            }
        }))
    }

    fun forget(view: ImageView) {
        (view.getTag(R.id.thumb_task) as? Future<*>)?.cancel(false)
        view.setTag(R.id.thumb_key, null)
    }

    @Suppress("DEPRECATION")
    private fun make(e: Entry, size: Int): Bitmap? {
        if (e.kind == Kind.VIDEO) {
            return if (Build.VERSION.SDK_INT >= 29) ThumbnailUtils.createVideoThumbnail(File(e.path), Size(size, size), null)
            else ThumbnailUtils.createVideoThumbnail(e.path, MediaStore.Video.Thumbnails.MINI_KIND)
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(e.path, bounds)
        if (bounds.outWidth <= 0) return null
        var s = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (s * 2) >= size) s *= 2
        val bmp = BitmapFactory.decodeFile(e.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val deg = runCatching { ExifInterface(e.path).rotationDegrees }.getOrDefault(0)
        if (deg == 0) return bmp
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg.toFloat()) }, true)
        if (out != bmp) bmp.recycle()
        return out
    }
}

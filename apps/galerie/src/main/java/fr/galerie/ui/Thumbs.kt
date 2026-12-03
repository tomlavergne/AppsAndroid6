package fr.galerie.ui

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import fr.galerie.R
import fr.galerie.data.Bitmaps
import fr.galerie.data.Media
import fr.galerie.data.MediaRepo
import fr.galerie.data.TrashItem
import java.io.File
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Ce qu'il faut afficher : un média du MediaStore, un fichier de la corbeille ou une adresse quelconque. */
sealed class Thumb(val key: String) {
    class Store(val media: Media) : Thumb(media.key)
    class FileSrc(val path: String, val video: Boolean) : Thumb("f$path")
    class UriSrc(val uri: Uri) : Thumb("u$uri")

    companion object {
        fun of(t: TrashItem): Thumb = if (t.file != null) FileSrc(t.file, t.video) else Store(
            Media(t.storeId, t.video, t.mime, t.name, 0, "", 0, 0, 0, 0),
        )
    }
}

/** Vignettes en cache mémoire, chargées en tâche de fond (les plus récemment demandées d'abord). */
object Thumbs {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** Pile plutôt que file : en faisant défiler vite, les vignettes visibles passent avant celles déjà sorties de l'écran. */
    private val pool = ThreadPoolExecutor(3, 3, 30, TimeUnit.SECONDS, object : LinkedBlockingDeque<Runnable>() {
        override fun offer(e: Runnable) = offerFirst(e)
    }).apply { allowCoreThreadTimeOut(true) }

    private val main = Handler(Looper.getMainLooper())

    fun clear() = cache.evictAll()

    /** Oublie la vignette d'une vue recyclée (elle ne sera plus posée dessus). */
    fun forget(view: ImageView) {
        (view.getTag(R.id.thumb_task) as? Future<*>)?.cancel(false)
        view.setTag(R.id.thumb_key, null)
    }

    fun load(view: ImageView, thumb: Thumb, size: Int) {
        (view.getTag(R.id.thumb_task) as? Future<*>)?.cancel(false)
        val key = "${thumb.key}@$size"
        view.setTag(R.id.thumb_key, key)
        cache.get(key)?.let { view.setImageBitmap(it); return }
        view.setImageDrawable(null)
        val ctx = view.context.applicationContext
        view.setTag(R.id.thumb_task, pool.submit(Runnable {
            if (view.getTag(R.id.thumb_key) != key) return@Runnable
            val bmp = runCatching { make(ctx, thumb, size) }.getOrNull() ?: return@Runnable
            cache.put(key, bmp)
            main.post { if (view.getTag(R.id.thumb_key) == key) view.setImageBitmap(bmp) }
        }))
    }

    @Suppress("DEPRECATION") // Avant Android 10 : vignettes déjà calculées par le système (MINI_KIND).
    private fun make(ctx: Context, t: Thumb, size: Int): Bitmap? = when (t) {
        is Thumb.Store -> {
            val m = t.media
            val uri = MediaRepo.uri(m)
            if (Build.VERSION.SDK_INT >= 29) {
                ctx.contentResolver.loadThumbnail(uri, Size(size, size), null)
            } else if (m.video) {
                MediaStore.Video.Thumbnails.getThumbnail(ctx.contentResolver, m.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
            } else {
                MediaStore.Images.Thumbnails.getThumbnail(ctx.contentResolver, m.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
                    ?.let { Bitmaps.rotate(it, m.orientation) }
                    ?: Bitmaps.decode(ctx, uri, size)
            }
        }
        is Thumb.FileSrc -> if (t.video) {
            if (Build.VERSION.SDK_INT >= 29) ThumbnailUtils.createVideoThumbnail(File(t.path), Size(size, size), null)
            else ThumbnailUtils.createVideoThumbnail(t.path, MediaStore.Video.Thumbnails.MINI_KIND)
        } else {
            Bitmaps.decode({ File(t.path).inputStream() }, size)
        }
        is Thumb.UriSrc -> Bitmaps.decode(ctx, t.uri, size)
    }
}

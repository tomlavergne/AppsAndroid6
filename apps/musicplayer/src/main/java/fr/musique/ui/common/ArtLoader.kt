package fr.musique.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.util.LruCache
import android.widget.ImageView
import fr.musique.R
import fr.musique.data.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections

/**
 * Pochettes lues dans le tag du MP3 (la source de vérité, à jour après édition), réduites à la taille
 * d'affichage et gardées dans un cache mémoire. Deux décodages en parallèle au plus : reste fluide sur
 * les petits processeurs.
 */
class ArtLoader(ctx: Context) {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).toInt().coerceAtMost(48 * 1024 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val missing: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val io = Dispatchers.IO.limitedParallelism(2)
    private val density = ctx.resources.displayMetrics.density

    /** Taille arrondie au palier supérieur pour partager le cache entre vues voisines. */
    private fun bucket(px: Int) = when {
        px <= 96 -> 96
        px <= 192 -> 192
        px <= 384 -> 384
        else -> 720
    }

    fun load(iv: ImageView, track: Track?, sizeDp: Int, placeholder: Int = R.drawable.art_placeholder) {
        (iv.getTag(R.id.art_job) as? Job)?.cancel()
        if (track == null) {
            iv.setTag(R.id.art_key, null)
            iv.setImageResource(placeholder)
            return
        }
        val size = bucket((sizeDp * density).toInt())
        val key = "${track.artKey}#$size"
        iv.setTag(R.id.art_key, key)
        cache.get(key)?.let { iv.setImageBitmap(it); return }
        iv.setImageResource(placeholder)
        if (key in missing) return
        iv.setTag(R.id.art_job, scope.launch {
            val bmp = bitmap(track, size)
            if (bmp != null && iv.getTag(R.id.art_key) == key) {
                iv.alpha = 0f
                iv.setImageBitmap(bmp)
                iv.animate().alpha(1f).setDuration(150).start()
            }
        })
    }

    /** Mosaïque 2 × 2 des pochettes (playlists), ou pochette unique s'il n'y en a qu'une. */
    fun loadMosaic(iv: ImageView, tracks: List<Track>, sizeDp: Int, placeholder: Int = R.drawable.art_placeholder) {
        (iv.getTag(R.id.art_job) as? Job)?.cancel()
        val distinct = tracks.distinctBy { it.albumKey }.take(4)
        if (distinct.size < 4) return load(iv, distinct.firstOrNull(), sizeDp, placeholder)
        val size = bucket((sizeDp * density).toInt())
        val key = "mosaic:" + distinct.joinToString("|") { it.artKey } + "#$size"
        iv.setTag(R.id.art_key, key)
        cache.get(key)?.let { iv.setImageBitmap(it); return }
        iv.setImageResource(placeholder)
        iv.setTag(R.id.art_job, scope.launch {
            val parts = distinct.map { bitmap(it, size / 2) }
            if (parts.all { it == null }) return@launch
            val out = withContext(io) {
                Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565).also { b ->
                    val c = Canvas(b)
                    c.drawColor(0xFF2A2F37.toInt())
                    val half = size / 2
                    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                    parts.forEachIndexed { i, p ->
                        p ?: return@forEachIndexed
                        val x = (i % 2) * half
                        val y = (i / 2) * half
                        c.drawBitmap(p, null, Rect(x, y, x + half, y + half), paint)
                    }
                }
            }
            cache.put(key, out)
            if (iv.getTag(R.id.art_key) == key) iv.setImageBitmap(out)
        })
    }

    /** Pochette décodée à [sizePx] (palier), ou null si le fichier n'en contient pas. */
    suspend fun bitmap(track: Track, sizePx: Int): Bitmap? {
        val size = bucket(sizePx)
        val key = "${track.artKey}#$size"
        cache.get(key)?.let { return it }
        if (key in missing) return null
        val bmp = withContext(io) { decode(track.path, size) }
        if (bmp == null) missing += key else cache.put(key, bmp)
        return bmp
    }

    private fun decode(path: String, size: Int): Bitmap? {
        val bytes = embedded(path) ?: return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) return null
        var sample = 1
        while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= size) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }) ?: return null
        val side = minOf(decoded.width, decoded.height)
        if (side <= size && decoded.width == decoded.height) return decoded
        val target = minOf(size, side)
        val out = Bitmap.createBitmap(target, target, Bitmap.Config.RGB_565)
        val crop = Rect((decoded.width - side) / 2, (decoded.height - side) / 2,
            (decoded.width + side) / 2, (decoded.height + side) / 2)
        Canvas(out).drawBitmap(decoded, crop, Rect(0, 0, target, target), Paint(Paint.FILTER_BITMAP_FLAG))
        decoded.recycle()
        return out
    }

    private fun embedded(path: String): ByteArray? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(path)
            r.embeddedPicture
        } catch (e: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    /** Après une édition : oublie les pochettes « absentes » pour retenter. */
    fun forgetMissing() = missing.clear()
}

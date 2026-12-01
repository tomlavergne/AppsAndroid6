package fr.lecture.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.LruCache
import android.widget.FrameLayout
import android.widget.ImageView
import fr.lecture.data.Library
import java.util.concurrent.Executors

/** Cadre au format d'une couverture (2:3). */
class CoverFrame @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(w * 3 / 2, MeasureSpec.EXACTLY))
    }
}

/** Couvertures réduites (filesDir/covers), lues en tâche de fond, gardées en mémoire. */
class CoverLoader(private val library: Library) {
    private val cache = object : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 1024) / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val missing = HashSet<String>()
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    /** Affiche la couverture du livre [key] ; [shown] dit si une image a été trouvée. */
    fun load(view: ImageView, key: String, shown: (Boolean) -> Unit) {
        view.tag = key
        cache.get(key)?.let { view.setImageBitmap(it); shown(true); return }
        view.setImageDrawable(null)
        shown(false)
        if (synchronized(missing) { key in missing }) return
        pool.execute {
            val f = library.coverFile(key)
            val bmp = if (f.exists()) runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull() else null
            if (bmp != null) cache.put(key, bmp) else synchronized(missing) { missing += key }
            main.post {
                if (view.tag == key && bmp != null) { view.setImageBitmap(bmp); shown(true) }
            }
        }
    }

    /** Après un scan : de nouvelles couvertures ont pu être extraites. */
    fun forgetMissing() = synchronized(missing) { missing.clear() }
}

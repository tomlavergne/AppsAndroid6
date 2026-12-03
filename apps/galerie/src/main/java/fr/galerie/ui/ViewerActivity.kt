package fr.galerie.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import fr.galerie.data.Bitmaps
import fr.galerie.data.EditSource
import fr.galerie.data.Media
import fr.galerie.data.MediaRepo
import fr.galerie.databinding.ActivityViewerBinding
import fr.galerie.databinding.ItemPageBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Visionneuse plein écran : on passe d'une photo à l'autre en glissant.
 * Depuis la Galerie : toutes les photos ou un album. Depuis une autre app (« Ouvrir avec ») : l'image reçue seule.
 */
class ViewerActivity : BaseActivity() {
    /** Une page : un média de la bibliothèque, ou une image venue d'ailleurs ([media] null). */
    private data class Page(val key: String, val uri: Uri, val mime: String, val video: Boolean, val thumb: Thumb, val media: Media?)

    private lateinit var b: ActivityViewerBinding
    private val adapter = Pages()
    private var pages: List<Page> = emptyList()
    private var startKey: String? = null
    private var chrome = true
    private val external get() = intent.action == Intent.ACTION_VIEW || intent.action == ACTION_REVIEW
    private var externalName: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        b = ActivityViewerBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            b.top.setPadding(s.left + dp(4), s.top, s.right + dp(4), 0)
            b.bottom.setPadding(s.left, dp(24), s.right, s.bottom + dp(8))
            insets
        }
        b.pager.adapter = adapter
        b.pager.offscreenPageLimit = 1
        b.pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = showInfo()
        })
        b.back.setOnClickListener { finish() }
        b.share.setOnClickListener { current()?.let { Actions.shareUris(this, listOf(it.uri), it.mime) } }
        b.edit.setOnClickListener { current()?.let { edit(it) } }
        b.delete.setOnClickListener { current()?.media?.let { Actions.trash(this, listOf(it)) } }
        b.more.setOnClickListener { menu(it) }

        startKey = savedInstanceState?.getString("key") ?: intent.getStringExtra(EXTRA_KEY)
        if (external) openExternal() else follow()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        current()?.let { outState.putString("key", it.key) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun current(): Page? = pages.getOrNull(b.pager.currentItem)

    // --- Contenu ---

    private fun follow() {
        val bucket = intent.getLongExtra(EXTRA_BUCKET, GridFragment.ALL)
        if (app.library.value == null) app.reload()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.library.collect { all ->
                    all ?: return@collect
                    val items = if (bucket == GridFragment.ALL) all else all.filter { it.bucketId == bucket }
                    show(items.map { Page(it.key, MediaRepo.uri(it), it.mime, it.video, Thumb.Store(it), it) })
                }
            }
        }
    }

    private fun openExternal() {
        val uri = intent.data ?: return finish()
        val mime = intent.type ?: contentResolver.getType(uri) ?: "image/*"
        lifecycleScope.launch {
            externalName = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment
            }
            show(listOf(Page("x", uri, mime, mime.startsWith("video/"), Thumb.UriSrc(uri), null)))
        }
    }

    /** Nouvelle liste : on reste sur la même photo, ou sur sa voisine si elle a disparu. */
    private fun show(list: List<Page>) {
        if (list.isEmpty()) return finish()
        val key = startKey ?: current()?.key
        val old = b.pager.currentItem
        pages = list
        adapter.notifyDataSetChangedCompat()
        val i = list.indexOfFirst { it.key == key }.takeIf { it >= 0 } ?: old.coerceAtMost(list.size - 1)
        startKey = null
        b.pager.setCurrentItem(i, false)
        showInfo()
    }

    private fun showInfo() {
        val p = current() ?: return
        val m = p.media
        if (m != null) {
            val d = Date(m.date)
            b.title.text = SimpleDateFormat("d MMMM yyyy", Locale.FRANCE).format(d)
            b.subtitle.text = SimpleDateFormat("HH:mm", Locale.FRANCE).format(d) + "  ·  " + m.name
        } else {
            b.title.text = externalName ?: "Image"
            b.subtitle.text = ""
        }
        b.edit.visibility = if (p.video) View.GONE else View.VISIBLE
        b.delete.visibility = if (m != null) View.VISIBLE else View.GONE
        b.more.visibility = if (p.video) View.GONE else View.VISIBLE
    }

    // --- Actions ---

    private fun edit(p: Page) {
        val m = p.media
        val src = EditSource(p.uri, m?.name ?: externalName ?: "image.jpg", m?.date ?: 0, m?.path, m?.relPath)
        startActivity(EditActivity.intent(this, src))
    }

    private fun menu(anchor: View) {
        val p = current() ?: return
        PopupMenu(this, anchor).apply {
            menu.add("Utiliser comme…")
            setOnMenuItemClickListener { Actions.useAs(this@ViewerActivity, p.uri, p.mime); true }
        }.show()
    }

    /** Toucher l'image : masque ou affiche les barres. */
    private fun toggleChrome() {
        chrome = !chrome
        val ctl = WindowInsetsControllerCompat(window, b.root)
        ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chrome) ctl.show(WindowInsetsCompat.Type.systemBars()) else ctl.hide(WindowInsetsCompat.Type.systemBars())
        listOf(b.top, b.bottom).forEach { v ->
            v.animate().alpha(if (chrome) 1f else 0f).setDuration(150).withEndAction { v.visibility = if (chrome) View.VISIBLE else View.INVISIBLE }.start()
            if (chrome) v.visibility = View.VISIBLE
        }
    }

    // --- Pages ---

    private inner class Pages : RecyclerView.Adapter<PageHolder>() {
        @android.annotation.SuppressLint("NotifyDataSetChanged")
        fun notifyDataSetChangedCompat() = notifyDataSetChanged()

        override fun getItemCount() = pages.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            PageHolder(ItemPageBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(h: PageHolder, position: Int) = h.bind(pages[position])
        override fun onViewRecycled(h: PageHolder) = h.unbind()
    }

    private inner class PageHolder(val b: ItemPageBinding) : RecyclerView.ViewHolder(b.root) {
        private var job: Job? = null

        fun bind(p: Page) {
            unbind()
            b.image.onTap = { toggleChrome() }
            b.play.visibility = if (p.video) View.VISIBLE else View.GONE
            b.play.setOnClickListener { startActivity(VideoActivity.intent(this@ViewerActivity, p.uri)) }
            Thumbs.load(b.image, p.thumb, 384)
            if (p.video) return
            val ctx = applicationContext
            val max = Bitmaps.viewerMax(ctx)
            job = lifecycleScope.launch {
                val full = withContext(Dispatchers.IO) { Bitmaps.decode(ctx, p.uri, max) }
                if (full != null) {
                    Thumbs.forget(b.image)
                    b.image.setImageBitmap(full)
                } else if (p.media == null) {
                    snack("Image illisible")
                }
            }
        }

        fun unbind() {
            job?.cancel()
            Thumbs.forget(b.image)
            b.image.setImageDrawable(null)
        }
    }

    companion object {
        private const val EXTRA_BUCKET = "bucket"
        private const val EXTRA_KEY = "key"
        /** Aperçu demandé par une app d'appareil photo. */
        const val ACTION_REVIEW = "com.android.camera.action.REVIEW"

        fun intent(ctx: Context, bucket: Long, key: String) =
            Intent(ctx, ViewerActivity::class.java).putExtra(EXTRA_BUCKET, bucket).putExtra(EXTRA_KEY, key)
    }
}

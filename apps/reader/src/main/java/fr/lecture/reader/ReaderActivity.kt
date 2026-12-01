package fr.lecture.reader

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.ActionMode
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.google.android.material.snackbar.Snackbar
import fr.lecture.App
import fr.lecture.BuildConfig
import fr.lecture.R
import fr.suite.core.ui.R as CoreR
import fr.lecture.data.Book
import fr.lecture.data.Bookmark
import fr.lecture.data.Highlight
import fr.lecture.databinding.ActivityReaderBinding
import fr.lecture.epub.EpubBook
import fr.lecture.epub.Markup
import fr.lecture.epub.Search
import fr.suite.core.ui.Accent
import fr.suite.core.ui.Theme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Lecteur plein écran. Un chapitre à la fois dans le WebView (reader.js le met en pages) ;
 * l'app garde la position (chapitre + décalage dans son texte), les marque-pages et les notes.
 */
class ReaderActivity : AppCompatActivity(), Bridge.Host {
    private lateinit var b: ActivityReaderBinding
    private val app get() = App.instance
    private val prefs get() = app.prefs

    var book: EpubBook? = null
        private set
    private var server: BookServer? = null
    var key: String = ""
        private set

    /** Chapitre affiché et état de la page, tels que reader.js les a rapportés. */
    var spine = 0
        private set
    private var gen = 0
    private var page = 0
    private var pages = 1
    var pageStart = 0
        private set
    private var pageEnd = 0
    private var percent = 0.0
    private var ready = false

    var bookmarks: List<Bookmark> = emptyList()
        private set
    var highlights: List<Highlight> = emptyList()
        private set

    /** Positions où revenir après avoir suivi un lien (note de bas de page, sommaire…). */
    private val returnStack = ArrayList<Pair<Int, Int>>()
    private var barsShown = false
    private var lastColor = 0

    /** Dernière recherche, gardée quand on ferme puis rouvre l'écran de recherche. */
    var lastQuery = ""
    var lastHits: List<Search.Hit> = emptyList()

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) openFromIntent() else fail("Android refuse l'accès à ce fichier.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityReaderBinding.inflate(layoutInflater)
        setContentView(b.root)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { _, insets ->
            // Encarts « stables » : les barres du lecteur ne s'affichent qu'avec celles du système,
            // et Android 6 ne renvoie pas toujours les encarts quand celles-ci réapparaissent.
            val s = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
            b.topBar.setPadding(b.topBar.paddingLeft, s.top, b.topBar.paddingRight, 0)
            b.bottomBar.setPadding(0, b.bottomBar.paddingTop, 0, s.bottom)
            b.overlay.setPadding(s.left, s.top, s.right, s.bottom)
            insets
        }
        if (prefs.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setupWebView()
        bindBars()
        onBackPressedDispatcher.addCallback(this, back)
        // Sommaire ou recherche ouverts : fond plein et barres du système visibles (clavier, heure).
        supportFragmentManager.addOnBackStackChangedListener {
            val open = supportFragmentManager.backStackEntryCount > 0
            b.overlay.setBackgroundColor(if (open) ContextCompat.getColor(this, CoreR.color.bg) else Color.TRANSPARENT)
            if (open) controller().show(WindowInsetsCompat.Type.systemBars()) else hideBars()
        }
        hideBars()

        savedInstanceState?.let {
            key = it.getString("key", "")
            restored = it.getInt("spine") to it.getInt("pos")
        }
        if (key.isEmpty()) key = intent.getStringExtra(EXTRA_KEY).orEmpty()
        if (savedInstanceState == null && intent.hasExtra(EXTRA_SPINE)) {
            passage = intent.getIntExtra(EXTRA_SPINE, 0) to intent.getIntExtra(EXTRA_POS, 0)
        }
        if (key.isNotEmpty()) openBook() else openFromIntent()
    }

    private var restored: Pair<Int, Int>? = null

    /** Passage demandé (onglet Notes) : atteint après la position enregistrée, pour que Retour y ramène. */
    private var passage: Pair<Int, Int>? = null

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("key", key)
        outState.putInt("spine", spine)
        outState.putInt("pos", pageStart)
    }

    override fun onDestroy() {
        super.onDestroy()
        b.web.destroy()
        val bk = book
        book = null
        app.scope.launch { bk?.close() }
    }

    // ---------------------------------------------------------------- ouverture

    /** Livre reçu d'une autre app (gestionnaire de fichiers…) : ajouté à la bibliothèque puis ouvert. */
    private fun openFromIntent() {
        val uri = intent.data ?: return fail("Aucun livre à ouvrir.")
        if (uri.scheme == "file" && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            return
        }
        if (uri.scheme == "content" && intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        b.loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            runCatching { app.library.registerOpened(uri) }
                .onSuccess { key = it; openBook() }
                .onFailure { fail(it.message ?: "Ce fichier n'est pas un EPUB lisible.") }
        }
    }

    private fun openBook() {
        b.loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val row = app.userData.book(key) ?: error("Ce livre n'est plus dans la bibliothèque.")
                    val uri = row.uri ?: error("Le fichier de ce livre est introuvable.")
                    val opened = try {
                        app.library.open(Uri.parse(uri))
                    } catch (e: SecurityException) {
                        error("Lecture n'a plus accès à ce fichier. Ajoute son dossier dans les réglages, ou rouvre-le depuis ton gestionnaire de fichiers.")
                    } catch (e: java.io.FileNotFoundException) {
                        error("Le fichier de ce livre a été déplacé ou supprimé.")
                    }
                    Triple(row, opened, app.userData.bookmarks(key) to app.userData.highlights(key))
                }
            }
            result.onFailure { return@launch fail(it.message ?: "Impossible d'ouvrir ce livre.") }
            val (row, epub, notes) = result.getOrThrow()
            if (epub.isProtected) {
                epub.close()
                return@launch fail("Ce livre est protégé par un DRM : son texte est chiffré et ne peut pas être lu ici.")
            }
            book = epub
            server = BookServer(this@ReaderActivity, epub)
            bookmarks = notes.first
            highlights = notes.second
            b.bookTitle.text = row.title
            val (s, pos) = restored ?: (row.spine to row.pos)
            val start = s.coerceIn(0, epub.spine.size - 1)
            loadChapter(start, if (pos > 0) target("off", pos) else target("start"))
        }
    }

    private fun fail(message: String) {
        b.loading.visibility = View.GONE
        MaterialAlertDialogBuilder(this)
            .setTitle("Impossible d'ouvrir le livre")
            .setMessage(message)
            .setPositiveButton("OK", null)
            .setOnDismissListener { finish() }
            .show()
    }

    // ---------------------------------------------------------------- WebView

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        val w = b.web
        w.setBackgroundColor(ContextCompat.getColor(this, CoreR.color.bg))
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.isHorizontalScrollBarEnabled = false
        w.isVerticalScrollBarEnabled = !prefs.paged
        w.isHapticFeedbackEnabled = true
        with(w.settings) {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            textZoom = prefs.textZoom
            defaultTextEncodingName = "utf-8"
        }
        w.addJavascriptInterface(Bridge(this), "Native")
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                server?.respond(request)

            // Les liens sont gérés par reader.js : aucune navigation dans le WebView.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (BuildConfig.DEBUG) Log.d("reader.js", "${m.message()} (${m.lineNumber()})")
                return true
            }
        }
        w.selectionActions = listOf(
            ReaderWebView.Action("Surligner") { mode -> withSelection(mode) { s -> addHighlight(s, "") } },
            ReaderWebView.Action("Note") { mode ->
                withSelection(mode) { s -> Dialogs.editNote(this, "") { note -> addHighlight(s, note) } }
            },
        )
    }

    private fun js(code: String) = b.web.evaluateJavascript(code, null)

    private fun target(type: String, o: Int = 0) = JSONObject().put("t", type).put("o", o)

    /** Configuration du chapitre pour reader.js (window.LEC). */
    private fun config(t: JSONObject, i: Int): String = JSONObject().apply {
        put("gen", gen)
        put("origin", BookServer.ORIGIN)
        put("lang", book?.opf?.language ?: "fr")
        put("style", style())
        put("target", t)
        put("highlights", JSONArray().apply { highlights.filter { it.spine == i }.forEach { put(it.json()) } })
    }.toString()

    private fun Highlight.json() = JSONObject().put("id", id).put("start", start).put("end", end).put("color", color).put("note", note.isNotEmpty())

    private fun style(): JSONObject {
        val dark = Theme.isDark(this)
        val alpha = if (dark) 0.42 else 0.5
        return JSONObject().apply {
            put("paged", prefs.paged)
            put("margin", prefs.margin)
            put("lineHeight", prefs.lineHeight / 10.0)
            put("font", Fonts.css(prefs.font) ?: JSONObject.NULL)
            put("justify", prefs.justify)
            put("bg", css(ContextCompat.getColor(this@ReaderActivity, CoreR.color.bg)))
            put("fg", css(ContextCompat.getColor(this@ReaderActivity, CoreR.color.on_bg)))
            put("link", css(Accent.primary(this@ReaderActivity)))
            put("hit", rgba(Accent.primary(this@ReaderActivity), 0.35))
            put("hl", JSONArray(Highlights.colors.map { rgba(ContextCompat.getColor(this@ReaderActivity, it), alpha) }))
        }
    }

    private fun css(c: Int) = String.format("#%06X", c and 0xFFFFFF)
    private fun rgba(c: Int, a: Double) = "rgba(${Color.red(c)},${Color.green(c)},${Color.blue(c)},$a)"

    /** Charge le chapitre [i] et s'y place selon [t] (start, end, off, frac, anchor, hit). */
    fun loadChapter(i: Int, t: JSONObject) {
        val srv = server ?: return
        val bk = book ?: return
        gen++
        val g = gen
        ready = false
        spine = i
        b.loading.visibility = View.VISIBLE
        lifecycleScope.launch {
            val html = withContext(Dispatchers.IO) {
                runCatching { srv.chapterHtml(i, config(t, i)) }.getOrElse {
                    Log.w("Reader", "Chapitre illisible", it)
                    "<html><body><p>Ce chapitre est illisible.</p></body></html>"
                }
            }
            if (g != gen) return@launch
            b.web.alpha = 0f
            b.web.loadDataWithBaseURL(srv.urlOf(bk.spine[i].path), html, "text/html", "utf-8", null)
        }
    }

    // ---------------------------------------------------------------- messages de reader.js

    override fun onReady(gen: Int) {
        if (gen != this.gen) return
        ready = true
        b.loading.visibility = View.GONE
        b.web.animate().alpha(1f).setDuration(90).start()
        passage?.let { (s, pos) ->
            passage = null
            if (s in 0 until (book?.spine?.size ?: 0)) goToOffset(s, pos)
        }
    }

    override fun onPage(json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (o.optInt("gen") != gen) return
        val bk = book ?: return
        page = o.optInt("page")
        pages = o.optInt("pages", 1).coerceAtLeast(1)
        pageStart = o.optInt("start")
        pageEnd = o.optInt("end")
        percent = bk.percentOf(spine, o.optDouble("frac", 0.0))
        renderPosition()
        val k = key
        val s = spine
        val p = pageStart
        val pc = percent
        val ch = bk.chapterTitle(spine).orEmpty()
        app.scope.launch { app.userData.saveProgress(k, s, p, pc, ch) }
    }

    override fun onBoundary(dir: Int, gen: Int) {
        if (gen != this.gen) return
        val bk = book ?: return
        if (dir > 0) {
            if (spine < bk.spine.size - 1) loadChapter(spine + 1, target("start"))
            else snack("Fin du livre")
        } else if (spine > 0) {
            loadChapter(spine - 1, target("end"))
        }
    }

    override fun onTap(zone: Int) {
        if (barsShown) { hideBars(); return }
        when (zone) {
            -1 -> turn(-1)
            1 -> turn(1)
            else -> showBars()
        }
    }

    override fun onSwipe(dir: Int) {
        if (barsShown) hideBars()
        turn(dir)
    }

    override fun onLink(url: String) {
        val srv = server ?: return
        val bk = book ?: return
        val path = srv.pathOf(url) ?: return
        val i = bk.spineIndex(path)
        if (i < 0) return
        val anchor = Uri.parse(url).fragment
        jumpTo(i, if (anchor.isNullOrEmpty()) target("start") else JSONObject().put("t", "anchor").put("id", anchor))
    }

    override fun onExternal(url: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Ouvrir ce lien ?")
            .setMessage(url)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Ouvrir") { _, _ -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
            .show()
    }

    override fun onHighlightTap(id: String) {
        val h = highlights.firstOrNull { it.id.toString() == id } ?: return
        Dialogs.highlight(this, h,
            onColor = { c -> updateHighlight(h, c, h.note) },
            onNote = { Dialogs.editNote(this, h.note) { note -> updateHighlight(h, h.color, note) } },
            onDelete = { deleteHighlight(h) },
        )
    }

    // ---------------------------------------------------------------- navigation

    fun turn(dir: Int) {
        if (!ready) return
        // On lit plus loin : le bouton s'efface, la touche Retour ramène toujours au point de départ.
        b.linkBack.visibility = View.GONE
        js(if (dir > 0) "R.next()" else "R.prev()")
    }

    /** Saut vers un autre endroit du livre, en retenant où l'on était (bouton « Revenir »). */
    fun jumpTo(i: Int, t: JSONObject) {
        if (ready) {
            returnStack += spine to pageStart
            b.linkBack.visibility = View.VISIBLE
        }
        goTo(i, t)
    }

    private fun goTo(i: Int, t: JSONObject) {
        if (i == spine && ready) js("R.go($t)") else loadChapter(i, t)
    }

    private fun goBack() {
        val (s, pos) = returnStack.removeAt(returnStack.size - 1)
        if (returnStack.isEmpty()) b.linkBack.visibility = View.GONE
        js("R.clearHit()")
        goTo(s, target("off", pos))
    }

    fun goToHit(h: Search.Hit) = jumpTo(h.spine, JSONObject().put("t", "hit").put("o", h.start).put("e", h.end))

    fun goToOffset(i: Int, pos: Int) = jumpTo(i, target("off", pos))

    fun goToToc(path: String, anchor: String?) {
        val i = book?.spineIndex(path) ?: return
        if (i < 0) return
        jumpTo(i, if (anchor == null) target("start") else JSONObject().put("t", "anchor").put("id", anchor))
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
                supportFragmentManager.backStackEntryCount > 0 -> supportFragmentManager.popBackStack()
                barsShown -> hideBars()
                returnStack.isNotEmpty() -> goBack()
                else -> finish()
            }
        }
    }

    // ---------------------------------------------------------------- touches physiques

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (supportFragmentManager.backStackEntryCount == 0) {
            val dir = Keys.direction(prefs, event.keyCode)
            if (dir != 0) {
                if (event.action == KeyEvent.ACTION_DOWN) turn(dir)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------------------------------------------------------------- barres

    private fun bindBars() {
        listOf(b.close, b.search, b.toc, b.bookmark, b.prevChapter, b.nextChapter).forEach { TooltipCompat.setTooltipText(it, it.contentDescription) }
        b.close.setOnClickListener { finish() }
        b.search.setOnClickListener { hideBars(); openOverlay(SearchFragment()) }
        b.toc.setOnClickListener { hideBars(); openOverlay(NavFragment()) }
        b.bookmark.setOnClickListener { toggleBookmark() }
        b.style.setOnClickListener { hideBars(); StyleSheet().show(supportFragmentManager, "style") }
        b.linkBack.setOnClickListener { if (returnStack.isNotEmpty()) goBack() }
        b.prevChapter.setOnClickListener {
            if (page > 0) goTo(spine, target("start")) else if (spine > 0) loadChapter(spine - 1, target("start"))
        }
        b.nextChapter.setOnClickListener {
            val bk = book ?: return@setOnClickListener
            if (spine < bk.spine.size - 1) loadChapter(spine + 1, target("start"))
        }
        b.slider.addOnChangeListener { _, v, fromUser ->
            val bk = book ?: return@addOnChangeListener
            if (fromUser) {
                val (i, _) = bk.locate(v / 1000.0)
                b.progressLabel.text = "${(v / 10).roundToInt()} % · ${bk.chapterTitle(i) ?: "Chapitre ${i + 1}"}"
            }
        }
        b.slider.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) {}
            override fun onStopTrackingTouch(slider: Slider) {
                val bk = book ?: return
                val (i, f) = bk.locate(slider.value / 1000.0)
                jumpTo(i, JSONObject().put("t", "frac").put("f", f))
            }
        })
    }

    private fun showBars() {
        if (barsShown) return
        barsShown = true
        renderPosition()
        controller().show(WindowInsetsCompat.Type.systemBars())
        b.topBar.visibility = View.VISIBLE
        b.bottomBar.visibility = View.VISIBLE
        b.topBar.translationY = -b.topBar.height.toFloat()
        b.bottomBar.translationY = b.bottomBar.height.toFloat()
        b.topBar.animate().translationY(0f).setDuration(160).start()
        b.bottomBar.animate().translationY(0f).setDuration(160).start()
    }

    private fun hideBars() {
        barsShown = false
        controller().apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        if (b.topBar.visibility == View.VISIBLE) {
            b.topBar.animate().translationY(-b.topBar.height.toFloat()).setDuration(140)
                .withEndAction { if (!barsShown) b.topBar.visibility = View.GONE }.start()
            b.bottomBar.animate().translationY(b.bottomBar.height.toFloat()).setDuration(140)
                .withEndAction { if (!barsShown) b.bottomBar.visibility = View.GONE }.start()
        }
    }

    private fun controller() = WindowCompat.getInsetsController(window, window.decorView)

    /** Un dialogue fait réapparaître les barres du système : on revient au plein écran à sa fermeture. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !barsShown && supportFragmentManager.backStackEntryCount == 0) {
            controller().hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun renderPosition() {
        val bk = book ?: return
        val chapter = bk.chapterTitle(spine) ?: bk.title
        val pct = (percent * 100).roundToInt()
        b.footChapter.text = chapter
        b.footPage.text = "${page + 1}/$pages · $pct %"
        b.chapterTitle.text = chapter
        b.progressLabel.text = "$pct % · chapitre ${spine + 1} sur ${bk.spine.size}"
        b.slider.value = (percent * 1000).roundToInt().toFloat().coerceIn(0f, 1000f)
        val marked = currentBookmarks().isNotEmpty()
        b.bookmark.setIconResource(if (marked) R.drawable.ic_bookmark else R.drawable.ic_bookmark_outline)
        b.bookmark.iconTint = android.content.res.ColorStateList.valueOf(
            if (marked) Accent.primary(this) else ContextCompat.getColor(this, CoreR.color.on_bg)
        )
    }

    private fun openOverlay(f: Fragment) {
        supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out, android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(R.id.overlay, f)
            .addToBackStack(null)
            .commit()
    }

    fun closeOverlay() = supportFragmentManager.popBackStack()

    fun snack(text: String) = Snackbar.make(b.root, text, Snackbar.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- marque-pages

    private fun currentBookmarks() = bookmarks.filter { it.spine == spine && it.pos >= pageStart && it.pos < maxOf(pageEnd, pageStart + 1) }

    private fun toggleBookmark() {
        val bk = book ?: return
        val here = currentBookmarks()
        val k = key
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (here.isNotEmpty()) here.forEach { app.userData.deleteBookmark(it.id) }
                else {
                    val text = bk.text(spine)
                    val raw = Markup.collapse(text.substring(pageStart.coerceAtMost(text.length), (pageStart + 160).coerceAtMost(text.length)))
                    // Coupé sur un mot entier
                    val snippet = if (raw.length < 150) raw else raw.substring(0, raw.lastIndexOf(' ', 140).takeIf { it > 80 } ?: 140) + "…"
                    app.userData.addBookmark(k, spine, pageStart, snippet.ifEmpty { bk.chapterTitle(spine) ?: "Page ${page + 1}" })
                }
                bookmarks = app.userData.bookmarks(k)
            }
            renderPosition()
            snack(if (here.isNotEmpty()) "Marque-page retiré" else "Marque-page ajouté")
        }
    }

    fun deleteBookmark(m: Bookmark, done: () -> Unit) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                app.userData.deleteBookmark(m.id)
                bookmarks = app.userData.bookmarks(key)
            }
            renderPosition()
            done()
        }
    }

    // ---------------------------------------------------------------- surlignages et notes

    private class Selection(val start: Int, val end: Int, val text: String)

    /** Lit la sélection dans la page, ferme le menu de sélection puis appelle [block]. */
    private fun withSelection(mode: ActionMode, block: (Selection) -> Unit) {
        b.web.evaluateJavascript("R.selection()") { res ->
            mode.finish()
            js("R.clearSelection()")
            val o = runCatching { JSONObject(res) }.getOrNull() ?: return@evaluateJavascript
            block(Selection(o.getInt("start"), o.getInt("end"), Markup.collapse(o.optString("text"))))
        }
    }

    private fun addHighlight(s: Selection, note: String) {
        val i = spine
        val color = lastColor
        lifecycleScope.launch {
            val id = withContext(Dispatchers.IO) {
                app.userData.addHighlight(key, i, s.start, s.end, color, s.text, note).also { highlights = app.userData.highlights(key) }
            }
            highlights.firstOrNull { it.id == id }?.let { if (i == spine) js("R.addHighlight(${it.json()})") }
        }
    }

    fun updateHighlight(h: Highlight, color: Int, note: String) {
        lastColor = color
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                app.userData.updateHighlight(h.id, color, note)
                highlights = app.userData.highlights(key)
            }
            highlights.firstOrNull { it.id == h.id }?.let { if (it.spine == spine) js("R.updateHighlight(${it.json()})") }
        }
    }

    fun deleteHighlight(h: Highlight, done: () -> Unit = {}) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                app.userData.deleteHighlight(h.id)
                highlights = app.userData.highlights(key)
            }
            if (h.spine == spine) js("R.removeHighlight(${h.id})")
            done()
        }
    }

    // ---------------------------------------------------------------- réglages d'affichage

    /** Applique les réglages d'affichage modifiés dans le panneau, sans perdre la page. */
    fun restyle() {
        b.web.settings.textZoom = prefs.textZoom
        b.web.isVerticalScrollBarEnabled = !prefs.paged
        if (ready) js("R.restyle(${style()})")
    }

    companion object {
        const val EXTRA_KEY = "key"
        private const val EXTRA_SPINE = "spine"
        private const val EXTRA_POS = "pos"

        fun open(ctx: Context, b: Book) = open(ctx, b.key)

        fun open(ctx: Context, key: String) {
            ctx.startActivity(Intent(ctx, ReaderActivity::class.java).putExtra(EXTRA_KEY, key))
        }

        /** Ouvre le livre directement à un passage (marque-page, note). */
        fun openAt(ctx: Context, key: String, spine: Int, pos: Int) {
            ctx.startActivity(
                Intent(ctx, ReaderActivity::class.java).putExtra(EXTRA_KEY, key).putExtra(EXTRA_SPINE, spine).putExtra(EXTRA_POS, pos)
            )
        }
    }
}

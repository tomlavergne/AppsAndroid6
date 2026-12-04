package fr.navigateur.ui

import android.Manifest
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.navigateur.App
import fr.navigateur.R
import fr.navigateur.browser.Browser
import fr.navigateur.browser.Downloader
import fr.navigateur.browser.Tab
import fr.navigateur.data.Files
import fr.navigateur.data.Page
import fr.navigateur.data.Reader
import fr.navigateur.data.Url
import fr.navigateur.databinding.ActivityBrowserBinding
import fr.navigateur.databinding.ItemPageBinding
import fr.navigateur.databinding.ItemTileBinding
import fr.navigateur.databinding.SheetMenuBinding
import fr.suite.core.ui.Accent
import fr.suite.core.ui.R as UiR
import org.json.JSONObject
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoWebExecutor
import org.mozilla.geckoview.WebRequest
import org.mozilla.geckoview.WebResponse

/** L'écran du navigateur : la page, la barre d'adresse en bas, le menu. */
class BrowserActivity : AppCompatActivity(), Browser.Host {
    private lateinit var b: ActivityBrowserBinding
    private val app get() = App.instance
    private val browser get() = app.browser
    private val tab get() = browser.current
    private var fullScreen = false

    // --- Sélecteur de fichiers pour les pages (envoi de fichiers) ---
    private var filesDone: ((List<Uri>) -> Unit)? = null
    private val pickOne = registerForActivityResult(ActivityResultContracts.GetContent()) { u -> filesDone?.invoke(listOfNotNull(u)); filesDone = null }
    private val pickMany = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { u -> filesDone?.invoke(u); filesDone = null }

    override val prompts: GeckoSession.PromptDelegate by lazy {
        Prompts(this) { mime, multiple, done ->
            filesDone?.invoke(emptyList())
            filesDone = done
            runCatching { if (multiple) pickMany.launch(mime) else pickOne.launch(mime) }.onFailure { filesDone = null; done(emptyList()) }
        }
    }

    /** Téléchargement en attente de la réponse à la demande d'accès au stockage (Android 6-9). */
    private var pendingDownload: (() -> Unit)? = null
    private val askStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { pendingDownload?.invoke(); pendingDownload = null }
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private val home = HomeAdapter()
    private val suggestions = SuggestionAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityBrowserBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            if (fullScreen) v.setPadding(0, 0, 0, 0) else v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        Downloader.channel(this)

        b.home.layoutManager = GridLayoutManager(this, 4).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int) = if (home.isTile(position)) 1 else 4
            }
        }
        b.home.adapter = home
        b.suggestions.layoutManager = LinearLayoutManager(this)
        b.suggestions.adapter = suggestions

        setupUrlBar()
        setupFind()
        b.tabsButton.setOnClickListener { startActivity(Intent(this, TabsActivity::class.java)) }
        b.menu.setOnClickListener { showMenu() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = back()
        })

        browser.attachHost(this)
        browser.restore()
        browser.startExtensions()
        if (savedInstanceState == null) handle(intent)
        show()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        browser.attachHost(this)
        browser.applySettings()
        // Retour des onglets, des favoris ou des réglages : l'onglet a pu changer.
        show()
    }

    override fun onStart() {
        super.onStart()
        tab?.session?.setActive(true)
    }

    override fun onStop() {
        browser.save()
        // En arrière-plan, la page ne travaille plus (vidéo exceptée, gérée par le moteur).
        tab?.session?.setActive(false)
        super.onStop()
    }

    override fun onDestroy() {
        b.gecko.releaseSession()
        browser.detachHost(this)
        super.onDestroy()
    }

    /** Lien ouvert depuis une autre app, ou recherche. */
    private fun handle(i: Intent?) {
        val url = when (i?.action) {
            Intent.ACTION_VIEW -> i.dataString?.takeIf { Url.isWeb(it) }
            Intent.ACTION_WEB_SEARCH, Intent.ACTION_SEARCH -> i.getStringExtra(SearchManager.QUERY)?.let { Url.fromInput(it, app.prefs.engine) }
            else -> null
        } ?: return
        val t = tab
        val opened = if (t != null && t.isHome && !t.private) t.also { browser.load(it, url) } else browser.newTab(url)
        opened.fromApp = i?.action == Intent.ACTION_VIEW
        show()
    }

    // --- Affichage ---

    /** Affiche l'onglet courant : sa page, ou la page d'accueil. */
    private fun show() {
        val t = tab ?: return
        val s = t.session
        if (s != null && b.gecko.session != s) {
            b.gecko.releaseSession()
            b.gecko.setSession(s)
        }
        b.home.visibility = if (t.isHome) View.VISIBLE else View.GONE
        if (t.isHome) home.load(t.private)
        render(t)
    }

    private fun render(t: Tab) {
        val count = browser.tabs.count { it.private == t.private }
        b.tabsCount.text = if (count > 99) ":D" else count.toString()
        val onBar = ContextCompat.getColor(this, if (t.private) R.color.private_on else UiR.color.on_bg)
        b.urlBox.backgroundTintList = if (t.private) ColorStateList.valueOf(ContextCompat.getColor(this, R.color.private_bar)) else null
        b.url.setTextColor(onBar)
        b.urlIcon.setImageResource(
            when {
                t.private -> R.drawable.ic_private
                t.reader -> R.drawable.ic_reader
                !t.isHome && t.secure -> R.drawable.ic_lock
                else -> R.drawable.ic_search
            },
        )
        if (!b.url.hasFocus()) {
            b.url.setText(if (t.reader) "Lecture · " + (Url.host(t.url) ?: "") else Url.display(t.url))
        }
        b.progress.visibility = if (t.progress in 1..99 && !t.isHome) View.VISIBLE else View.INVISIBLE
        b.progress.setProgressCompat(t.progress, true)
    }

    override fun onTabChanged(tab: Tab) {
        if (tab != this.tab) return
        val wasHome = b.home.visibility == View.VISIBLE
        if (wasHome != tab.isHome) show() else render(tab)
    }

    override fun onTabsChanged() = show()

    // --- Barre d'adresse ---

    private fun setupUrlBar() {
        b.url.setOnFocusChangeListener { _, focused ->
            val t = tab
            if (focused) {
                b.url.setText(if (t == null || t.isHome) "" else t.url)
                b.url.selectAll()
                b.urlIcon.setImageResource(R.drawable.ic_search)
                suggest("")
            } else {
                b.suggestions.visibility = View.GONE
                b.urlClear.visibility = View.GONE
                t?.let { render(it) }
            }
        }
        b.url.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!b.url.hasFocus()) return
                b.urlClear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                suggest(s?.toString().orEmpty())
            }
        })
        b.url.setOnEditorActionListener { _, action, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (action == EditorInfo.IME_ACTION_GO || enter) { go(b.url.text.toString()); true } else false
        }
        b.urlClear.setOnClickListener { b.url.setText("") }
    }

    private fun suggest(text: String) {
        suggestions.query = text.trim()
        suggestions.items = if (text.isBlank()) emptyList() else app.db.suggest(text.trim())
        suggestions.notifyDataSetChanged()
        b.suggestions.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
    }

    private fun go(text: String) {
        val url = Url.fromInput(text, app.prefs.engine)
        hideKeyboard()
        if (url.isEmpty()) return
        val t = tab ?: browser.newTab()
        browser.load(t, url)
        show()
    }

    private fun hideKeyboard() {
        b.url.clearFocus()
        b.findText.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(b.root.windowToken, 0)
    }

    private fun back() {
        val t = tab
        when {
            fullScreen -> t?.session?.exitFullScreen()
            b.url.hasFocus() -> hideKeyboard()
            b.findBar.visibility == View.VISIBLE -> closeFind()
            t != null && t.canBack -> t.session?.goBack()
            // Onglet ouvert par un lien d'une autre app : on le ferme et on revient à cette app.
            t != null && t.fromApp -> { browser.close(t); moveTaskToBack(true) }
            else -> moveTaskToBack(true)
        }
    }

    // --- Menu ---

    private fun showMenu() {
        val t = tab ?: return
        val d = BottomSheetDialog(this)
        val m = SheetMenuBinding.inflate(layoutInflater)
        d.setContentView(m.root)
        val web = !t.isHome && Url.isWeb(t.url)
        val starred = web && app.db.isBookmarked(t.url)
        m.mBack.isEnabled = t.canBack
        m.mForward.isEnabled = t.canForward
        val loading = t.progress in 1..99
        m.mReload.setIconResource(if (loading) R.drawable.ic_close else R.drawable.ic_reload)
        m.mReload.isEnabled = !t.isHome
        m.mStar.setIconResource(if (starred) R.drawable.ic_star else R.drawable.ic_star_border)
        m.mStar.isEnabled = web
        m.mShare.isEnabled = web
        m.mBack.setOnClickListener { t.session?.goBack(); d.dismiss() }
        m.mForward.setOnClickListener { t.session?.goForward(); d.dismiss() }
        m.mReload.setOnClickListener { if (loading) t.session?.stop() else t.session?.reload(); d.dismiss() }
        m.mStar.setOnClickListener {
            if (starred) { app.db.removeBookmark(t.url); toast("Retiré des favoris") } else { app.db.addBookmark(t.url, t.title); toast("Ajouté aux favoris") }
            d.dismiss()
        }
        m.mShare.setOnClickListener { share(t.url, t.title); d.dismiss() }

        fun row(icon: Int, label: String, checked: Boolean? = null, action: () -> Unit) {
            val v = layoutInflater.inflate(R.layout.item_menu, m.rows, false) as TextView
            v.text = if (checked == null) label else (if (checked) "✓  " else "") + label
            v.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
            v.setOnClickListener { d.dismiss(); action() }
            m.rows.addView(v)
        }
        row(R.drawable.ic_add, "Nouvel onglet") { browser.newTab(); show(); b.url.requestFocus(); showKeyboard() }
        row(R.drawable.ic_private, "Nouvel onglet privé") { browser.newTab(private = true); show() }
        row(R.drawable.ic_bookmarks, "Favoris") { openPages(PagesActivity.BOOKMARKS) }
        row(R.drawable.ic_history, "Historique") { openPages(PagesActivity.HISTORY) }
        row(R.drawable.ic_download_menu, "Téléchargements") { startActivity(Intent(this, DownloadsActivity::class.java)) }
        if (web) {
            row(R.drawable.ic_search, "Rechercher dans la page") { openFind() }
            row(R.drawable.ic_reader, "Mode lecture") { reader(t) }
            row(R.drawable.ic_desktop, "Version ordinateur", t.desktop) { browser.setDesktop(t, !t.desktop) }
            if (app.prefs.blocker) {
                val off = browser.trackingException(t)
                row(R.drawable.ic_shield, if (off) "Protection désactivée sur ce site" else "Protection active sur ce site") {
                    browser.setTrackingException(t, !off)
                    toast(if (off) "Protection réactivée" else "Protection contre le pistage désactivée sur ${Url.host(t.url)}")
                }
            }
        }
        row(R.drawable.ic_settings, "Réglages") { startActivity(Intent(this, SettingsActivity::class.java)) }
        d.show()
    }

    private fun showKeyboard() {
        b.url.post { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(b.url, InputMethodManager.SHOW_IMPLICIT) }
    }

    private val openPage = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val url = r.data?.getStringExtra(PagesActivity.EXTRA_URL) ?: return@registerForActivityResult
        val t = tab
        if (r.data?.getBooleanExtra(PagesActivity.EXTRA_NEW_TAB, false) == true || t == null) browser.newTab(url) else browser.load(t, url)
        show()
    }

    private fun openPages(mode: String) = openPage.launch(Intent(this, PagesActivity::class.java).putExtra(PagesActivity.EXTRA_MODE, mode))

    private fun share(url: String, title: String) {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
        if (title.isNotBlank()) i.putExtra(Intent.EXTRA_SUBJECT, title)
        runCatching { startActivity(Intent.createChooser(i, "Partager")) }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // --- Recherche dans la page ---

    private fun setupFind() {
        b.findText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty()
                if (q.isEmpty()) { tab?.session?.finder?.clear(); b.findCount.text = ""; return }
                find(q, 0)
            }
        })
        b.findText.setOnEditorActionListener { _, _, _ -> find(null, 0); true }
        b.findNext.setOnClickListener { find(null, 0) }
        b.findPrev.setOnClickListener { find(null, GeckoSession.FINDER_FIND_BACKWARDS) }
        b.findClose.setOnClickListener { closeFind() }
    }

    private fun find(q: String?, flags: Int) {
        val f = tab?.session?.finder ?: return
        f.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
        f.find(q, flags).accept { r ->
            if (r == null) return@accept
            runOnUiThread { b.findCount.text = if (r.found) "${r.current}/${r.total}" else "0/0" }
        }
    }

    private fun openFind() {
        b.findBar.visibility = View.VISIBLE
        b.findText.setText("")
        b.findText.requestFocus()
        b.findText.post { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(b.findText, InputMethodManager.SHOW_IMPLICIT) }
    }

    private fun closeFind() {
        tab?.session?.finder?.clear()
        b.findBar.visibility = View.GONE
        hideKeyboard()
    }

    // --- Mode lecture ---

    private fun reader(t: Tab) {
        if (!browser.extractArticle(t)) toast("Mode lecture indisponible sur cette page")
    }

    override fun onReader(tab: Tab, article: JSONObject?) {
        if (article == null) { toast("Aucun article à lire sur cette page"); return }
        val dark = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        val html = Reader.page(
            article.optString("title"), article.optString("byline"), article.optString("site"),
            article.optString("content"), tab.url, dark,
        )
        tab.reader = true
        // En octets : le moteur encode la page en base64 (en texte, le premier « # » couperait la page).
        tab.session?.load(GeckoSession.Loader().data(html.toByteArray(), "text/html;charset=utf-8"))
        render(tab)
    }

    // --- Téléchargements ---

    /** Confirmation de téléchargement affichée, et son adresse : un second appui sur le même lien ne l'empile pas. */
    private var downloadDialog: Pair<String, androidx.appcompat.app.AlertDialog>? = null

    override fun onDownload(tab: Tab, response: WebResponse) {
        downloadDialog?.let { (uri, d) ->
            if (d.isShowing && uri == response.uri) { runCatching { response.body?.close() }; return }
        }
        val h = response.headers
        fun header(n: String) = h.entries.firstOrNull { it.key.equals(n, true) }?.value
        val type = header("Content-Type")
        val name = Files.name(header("Content-Disposition"), response.uri, type)
        val length = header("Content-Length")?.toLongOrNull() ?: -1L
        val body = response.body
        if (body == null) { toast("Fichier vide"); return }
        val size = if (length > 0) " (${Files.size(length)})" else ""
        val d = MaterialAlertDialogBuilder(this)
            .setTitle("Télécharger ?")
            .setMessage("$name$size")
            .setNegativeButton("Annuler") { _, _ -> runCatching { body.close() } }
            .setOnCancelListener { runCatching { body.close() } }
            .setPositiveButton("Télécharger") { _, _ -> startDownload { Downloader.save(this, body, name, type, length, ::downloaded) } }
            .show()
        downloadDialog = response.uri to d
    }

    /** Avant Android 10 : l'accès au stockage permet d'écrire dans Téléchargements ; refusé, le fichier va dans le dossier de l'app. */
    private fun startDownload(go: () -> Unit) {
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = go
            askStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            go()
        }
    }

    private fun downloaded(ok: Boolean, name: String) {
        if (isFinishing) return
        toast(if (ok) "Téléchargé : $name" else "Échec du téléchargement de $name")
    }

    /** Image d'une page : téléchargée par le moteur (avec les cookies du site). */
    private fun downloadImage(url: String, private: Boolean) {
        val req = WebRequest.Builder(url).build()
        val flags = if (private) GeckoWebExecutor.FETCH_FLAGS_PRIVATE else GeckoWebExecutor.FETCH_FLAGS_NONE
        GeckoWebExecutor(browser.runtime).fetch(req, flags).accept({ r ->
            runOnUiThread { tab?.let { if (r != null) onDownload(it, r) } }
        }, { runOnUiThread { toast("Image inaccessible") } })
    }

    // --- Appui long sur un lien ou une image ---

    override fun onContextMenu(tab: Tab, element: GeckoSession.ContentDelegate.ContextElement) {
        val link = element.linkUri
        val image = element.srcUri.takeIf { element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE }
        val items = mutableListOf<Pair<String, () -> Unit>>()
        if (link != null) {
            items += "Ouvrir dans un nouvel onglet" to { browser.newTab(link, tab.private, select = false, after = tab); toast("Ouvert dans un nouvel onglet") }
            if (!tab.private) items += "Ouvrir dans un onglet privé" to { browser.newTab(link, private = true); show() }
            items += "Copier le lien" to { copy(link) }
            items += "Partager le lien" to { share(link, element.title.orEmpty()) }
        }
        if (image != null) {
            items += "Ouvrir l'image" to { browser.newTab(image, tab.private, after = tab); show() }
            items += "Télécharger l'image" to { startDownload { downloadImage(image, tab.private) } }
            items += "Copier l'adresse de l'image" to { copy(image) }
        }
        if (items.isEmpty()) return
        runOnUiThread {
            MaterialAlertDialogBuilder(this)
                .setTitle(link ?: image)
                .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
                .show()
        }
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Lien", text))
        if (Build.VERSION.SDK_INT < 33) toast("Copié")
    }

    // --- Plein écran (vidéos) ---

    override fun onFullScreen(tab: Tab, full: Boolean) {
        fullScreen = full
        b.bar.visibility = if (full) View.GONE else View.VISIBLE
        b.progress.visibility = if (full) View.GONE else View.INVISIBLE
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (full) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(b.root)
    }

    // --- Liens vers d'autres apps (tel:, mailto:, intent:…) ---

    override fun openExternal(uri: String): Boolean {
        val i = runCatching {
            if (uri.startsWith("intent:")) {
                Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                    // Par sécurité, jamais de composant imposé par la page.
                    component = null
                    selector = null
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
            }
        }.getOrNull() ?: return false
        val ok = runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        if (!ok) {
            val fallback = i.getStringExtra("browser_fallback_url")
            val t = tab
            if (fallback != null && Url.isWeb(fallback) && t != null) browser.load(t, fallback) else toast("Aucune app pour ouvrir ce lien")
        }
        return ok
    }

    // --- Page d'accueil ---

    private inner class HomeAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var rows = listOf<Any>()
        private var private = false

        fun isTile(pos: Int) = rows.getOrNull(pos) is Tile

        private inner class Tile(val page: Page)

        fun load(priv: Boolean) {
            private = priv
            rows = if (priv) {
                listOf(
                    "TEXT:Navigation privée\n\nLes pages ouvertes dans un onglet privé ne restent pas dans l'historique. " +
                        "Leurs cookies et données sont effacés à la fermeture du dernier onglet privé.",
                )
            } else {
                val favs = app.db.bookmarks().take(12)
                val recent = app.db.history(limit = 8)
                buildList {
                    if (favs.isNotEmpty()) { add("HEADER:Favoris"); favs.forEach { add(Tile(it)) } }
                    if (recent.isNotEmpty()) { add("HEADER:Récents"); addAll(recent) }
                    if (isEmpty()) add("TEXT:Tape une adresse ou des mots à chercher dans la barre en bas.\n\nAstuce : ajoute tes sites préférés aux favoris avec ☆ dans le menu.")
                }
            }
            notifyDataSetChanged()
        }

        override fun getItemCount() = rows.size

        override fun getItemViewType(position: Int) = when (val r = rows[position]) {
            is Tile -> 1
            is Page -> 2
            is String -> if (r.startsWith("HEADER:")) 3 else 4
            else -> 4
        }

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return when (type) {
                1 -> object : RecyclerView.ViewHolder(ItemTileBinding.inflate(inf, parent, false).root) {}
                2 -> object : RecyclerView.ViewHolder(ItemPageBinding.inflate(inf, parent, false).root) {}
                3 -> object : RecyclerView.ViewHolder(inf.inflate(R.layout.item_header, parent, false)) {}
                else -> object : RecyclerView.ViewHolder(inf.inflate(R.layout.item_text, parent, false)) {}
            }
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            when (val r = rows[position]) {
                is Tile -> {
                    val v = ItemTileBinding.bind(h.itemView)
                    val name = r.page.title.ifBlank { Url.host(r.page.url) ?: r.page.url }
                    v.label.text = name
                    v.letter.text = (Url.host(r.page.url) ?: name).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
                    v.root.setOnClickListener { open(r.page.url) }
                }
                is Page -> {
                    val v = ItemPageBinding.bind(h.itemView)
                    v.title.text = r.title.ifBlank { Url.display(r.url) }
                    v.sub.text = Url.display(r.url)
                    v.icon.setImageResource(R.drawable.ic_history)
                    v.root.setOnClickListener { open(r.url) }
                }
                is String -> (h.itemView as TextView).text = r.substringAfter(':')
            }
        }

        private fun open(url: String) {
            val t = tab ?: return
            browser.load(t, url)
            show()
        }
    }

    // --- Suggestions ---

    private inner class SuggestionAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var query = ""
        var items = listOf<Page>()

        override fun getItemCount() = if (query.isEmpty()) 0 else items.size + 1

        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            object : RecyclerView.ViewHolder(ItemPageBinding.inflate(LayoutInflater.from(parent.context), parent, false).root) {}

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val v = ItemPageBinding.bind(h.itemView)
            if (position == 0) {
                // Première ligne : la saisie telle quelle (adresse ou recherche).
                val url = Url.fromInput(query, app.prefs.engine)
                val search = url != query && !url.startsWith("https://$query")
                v.icon.setImageResource(if (search) R.drawable.ic_search else R.drawable.ic_globe)
                v.title.text = query
                v.sub.text = if (search) "Rechercher avec ${app.prefs.engine.name}" else "Ouvrir l'adresse"
                v.root.setOnClickListener { go(query) }
                return
            }
            val p = items[position - 1]
            v.icon.setImageResource(if (app.db.isBookmarked(p.url)) R.drawable.ic_star else R.drawable.ic_history)
            v.title.text = p.title.ifBlank { Url.display(p.url) }
            v.sub.text = Url.display(p.url)
            v.root.setOnClickListener { go(p.url) }
        }
    }
}

package fr.fichiers.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import fr.fichiers.App
import fr.fichiers.R
import fr.fichiers.data.Entry
import fr.fichiers.data.Fmt
import fr.fichiers.data.Names
import fr.fichiers.data.Sort
import fr.fichiers.databinding.ActivityMainBinding
import fr.fichiers.databinding.ItemHomeBinding
import fr.fichiers.fs.Category
import fr.fichiers.fs.Conflict
import fr.fichiers.fs.Fs
import fr.fichiers.fs.Index
import fr.fichiers.fs.Job
import fr.fichiers.fs.Ops
import fr.fichiers.fs.Outcome
import fr.fichiers.fs.Volume
import fr.fichiers.fs.Walk
import fr.suite.core.ui.Accent
import java.io.File
import kotlin.concurrent.thread

/** Ce que montre la liste. */
sealed class Loc {
    data class Folder(val path: String) : Loc()
    data class Cat(val category: Category) : Loc()
    data class Search(val query: String, val roots: List<String>, val label: String) : Loc()
    data object Recent : Loc()
}

/**
 * Accueil (stockages, catégories, outils), Parcourir (dossiers) et Récents.
 * Ouverte par une autre app pour choisir un fichier (ACTION_GET_CONTENT), elle renvoie le ou les fichiers touchés.
 */
open class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val prefs get() = App.instance.prefs
    private val trash get() = App.instance.trash
    private val main = Handler(Looper.getMainLooper())

    private var tab = 0
    /** Pile de chaque onglet à liste (Parcourir, Récents). */
    private val stacks = arrayOf(ArrayList<Loc>(), ArrayList<Loc>(), ArrayList<Loc>())
    private val loc: Loc? get() = stacks[tab].lastOrNull()
    private val adapter = FileAdapter(::clicked, ::longClicked)
    private var generation = 0
    private var searchJob: Job? = null

    /** Copier / déplacer en attente du dossier de destination. */
    private var clip: List<File> = emptyList()
    private var clipMove = false

    // Choix d'un fichier pour une autre app
    private var picking = false
    private var pickMultiple = false
    private var pickTypes: List<String> = emptyList()

    private val storagePerm = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refreshAccess() }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        picking = intent?.action == Intent.ACTION_GET_CONTENT || intent?.action == Intent.ACTION_PICK
        if (picking) {
            pickMultiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
            pickTypes = (intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOfNotNull(intent.type))
                .filter { it.isNotBlank() && it != "*/*" }
        }
        stacks[1] += Loc.Folder(Fs.internal)
        stacks[2] += Loc.Recent
        savedInstanceState?.let { restore(it) }

        b.list.adapter = adapter
        b.back.setOnClickListener { goBack() }
        b.search.setOnClickListener { openSearch() }
        b.menu.setOnClickListener { menu(it) }
        b.selClose.setOnClickListener { clearSelection() }
        b.selCopy.setOnClickListener { toClip(move = false) }
        b.selMove.setOnClickListener { toClip(move = true) }
        b.selShare.setOnClickListener { Opener.share(this, selectedFiles()) }
        b.selDelete.setOnClickListener { confirmDelete(selectedFiles()) }
        b.selMore.setOnClickListener { selectionMenu(it) }
        b.selPick.setOnClickListener { returnPicked(selectedFiles()) }
        b.searchClose.setOnClickListener { closeSearch() }
        b.queryClear.setOnClickListener { b.query.setText("") }
        b.query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                main.removeCallbacks(runSearch)
                main.postDelayed(runSearch, 350)
            }
        })
        b.query.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { main.removeCallbacks(runSearch); runSearch.run(); hideKeyboard(); true } else false
        }
        b.newFolder.setOnClickListener { newFolder() }
        b.clipCancel.setOnClickListener { clip = emptyList(); renderChrome() }
        b.clipPaste.setOnClickListener { paste() }
        b.permAllow.setOnClickListener { askAccess() }
        b.bottomNav.setOnItemSelectedListener { item ->
            val t = when (item.itemId) { R.id.nav_browse -> 1; R.id.nav_recent -> 2; else -> 0 }
            if (t != tab) showTab(t)
            true
        }
        b.bottomNav.setOnItemReselectedListener {
            // Toucher l'onglet déjà affiché : retour à sa racine.
            if (stacks[tab].size > 1) { stacks[tab].subList(1, stacks[tab].size).clear(); clearSelection(); load() }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!goBack()) { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })
        if (picking) {
            b.title.text = if (pickMultiple) "Choisir des fichiers" else "Choisir un fichier"
        }
        tab = savedInstanceState?.getInt("tab") ?: if (picking) 0 else prefs.tab
        b.bottomNav.selectedItemId = listOf(R.id.nav_home, R.id.nav_browse, R.id.nav_recent)[tab]
        showTab(tab)
        if (savedInstanceState == null) openPath(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openPath(intent)
    }

    /** Ouverte sur un dossier (depuis « Faire de la place ») : on l'affiche dans Parcourir. */
    private fun openPath(i: Intent?) {
        val path = i?.getStringExtra(EXTRA_PATH) ?: return
        i.removeExtra(EXTRA_PATH)
        stacks[1].clear()
        stacks[1] += Loc.Folder(path)
        if (tab == 1) load() else b.bottomNav.selectedItemId = R.id.nav_browse
    }

    override fun onResume() {
        super.onResume()
        refreshAccess()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tab)
        out.putStringArrayList("browse", ArrayList(stacks[1].mapNotNull { (it as? Loc.Folder)?.path }))
        out.putStringArrayList("clip", ArrayList(clip.map { it.path }))
        out.putBoolean("clipMove", clipMove)
    }

    private fun restore(s: Bundle) {
        s.getStringArrayList("browse")?.takeIf { it.isNotEmpty() }?.let { l -> stacks[1].clear(); l.forEach { stacks[1] += Loc.Folder(it) } }
        clip = s.getStringArrayList("clip").orEmpty().map { File(it) }
        clipMove = s.getBoolean("clipMove")
    }

    // ------------------------------------------------------------------ accès

    private fun refreshAccess() {
        val ok = Fs.granted(this)
        b.permPanel.isVisible = !ok
        b.search.isVisible = ok
        b.menu.isVisible = ok
        if (ok) { if (tab == 0) buildHome() else load() }
    }

    private fun askAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            val i = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", packageName, null))
            runCatching { startActivity(i) }.onFailure { runCatching { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } }
            return
        }
        val perms = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        // Refusée pour de bon : seuls les réglages d'Android peuvent encore l'accorder.
        if (prefs.askedStorage && perms.none { shouldShowRequestPermissionRationale(it) }) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            return
        }
        prefs.askedStorage = true
        storagePerm.launch(perms)
    }

    // ------------------------------------------------------------------ onglets et navigation

    private fun showTab(t: Int) {
        clearSelection()
        if (b.searchBar.isVisible) closeSearch(reload = false)
        tab = t
        if (!picking) prefs.tab = t
        b.home.isVisible = t == 0
        b.listBox.isVisible = t != 0
        if (t == 0) buildHome() else load()
        renderChrome()
    }

    private fun push(l: Loc, onTab: Int = 1) {
        clearSelection()
        if (onTab != tab) {
            stacks[onTab].add(l)
            b.bottomNav.selectedItemId = listOf(R.id.nav_home, R.id.nav_browse, R.id.nav_recent)[onTab]
        } else {
            stacks[tab].add(l)
            load()
        }
    }

    /** Retour : sélection, recherche, dossier parent ou pile de l'onglet. Faux s'il n'y a plus rien à défaire. */
    private fun goBack(): Boolean {
        if (adapter.selected.isNotEmpty()) { clearSelection(); return true }
        if (b.searchBar.isVisible) { closeSearch(); return true }
        val s = stacks[tab]
        if (tab != 0 && s.size > 1) { s.removeAt(s.lastIndex); load(); return true }
        // Dossier racine d'un parcours ouvert depuis l'accueil : remonter au parent.
        val l = loc
        if (l is Loc.Folder && tab == 1 && !isVolumeRoot(l.path)) { s[s.lastIndex] = Loc.Folder(Names.parent(l.path)); load(); return true }
        if (tab != 0) { b.bottomNav.selectedItemId = R.id.nav_home; return true }
        return false
    }

    private fun isVolumeRoot(path: String) = Fs.volumes(this).any { it.path == path.trimEnd('/') }

    /** En-tête, chemin, bouton nouveau dossier, barre Coller. */
    private fun renderChrome() {
        val sel = adapter.selected.size
        b.selectBar.isVisible = sel > 0
        b.normalBar.isVisible = sel == 0 && !b.searchBar.isVisible
        b.selCount.text = if (sel == 1) "1 sélectionné" else "$sel sélectionnés"
        listOf(b.selCopy, b.selMove, b.selDelete, b.selMore).forEach { it.isVisible = !picking }
        b.selShare.isVisible = !picking
        b.selPick.isVisible = picking
        val l = loc
        b.title.text = when {
            tab == 0 -> if (picking) b.title.text else "Fichiers"
            l is Loc.Folder -> File(l.path).name.takeIf { !isVolumeRoot(l.path) } ?: Fs.volumeOf(this, l.path)?.name ?: l.path
            l is Loc.Cat -> l.category.label
            l is Loc.Search -> "« ${l.query} »"
            l is Loc.Recent -> "Récents"
            else -> ""
        }
        if (tab == 0 && picking) b.title.text = if (pickMultiple) "Choisir des fichiers" else "Choisir un fichier"
        b.back.isVisible = tab != 0 && (stacks[tab].size > 1 || (l is Loc.Folder && !isVolumeRoot(l.path)))
        b.title.setPadding(if (b.back.isVisible) 0 else (8 * resources.displayMetrics.density).toInt(), 0, 0, 0)
        b.newFolder.isVisible = !picking && tab != 0 && l is Loc.Folder && sel == 0 && Fs.granted(this)
        b.crumbsScroll.isVisible = tab != 0 && l is Loc.Folder
        if (l is Loc.Folder && tab != 0) crumbs(l.path)
        b.clipBar.isVisible = clip.isNotEmpty() && !picking
        if (clip.isNotEmpty()) {
            val what = if (clip.size == 1) "« ${clip[0].name} »" else "${clip.size} éléments"
            val canPaste = tab != 0 && l is Loc.Folder
            b.clipText.text = if (canPaste) "${if (clipMove) "Déplacer" else "Copier"} $what ici ?" else "Ouvre le dossier où ${if (clipMove) "déplacer" else "copier"} $what"
            b.clipPaste.isEnabled = canPaste
        }
    }

    /** Chemin cliquable : stockage › dossier › sous-dossier. */
    private fun crumbs(path: String) {
        val vol = Fs.volumeOf(this, path)
        val root = vol?.path ?: "/"
        val parts = ArrayList<Pair<String, String>>()
        parts += (vol?.name ?: "/") to root
        var acc = root.trimEnd('/')
        path.removePrefix(root).trim('/').split('/').filter { it.isNotEmpty() }.forEach { acc += "/$it"; parts += it to acc }
        b.crumbs.removeAllViews()
        val dp = resources.displayMetrics.density
        parts.forEachIndexed { i, (label, p) ->
            if (i > 0) b.crumbs.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron)
                alpha = 0.6f
                layoutParams = android.widget.LinearLayout.LayoutParams((18 * dp).toInt(), (18 * dp).toInt())
            })
            b.crumbs.addView(TextView(this).apply {
                text = label
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_LabelLarge)
                setTextColor(if (i == parts.lastIndex) Accent.primary(context) else getColor(fr.suite.core.ui.R.color.muted))
                setPadding((8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt())
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener {
                    if (i == 0) volumesMenu(this) else if (p != path) goTo(p)
                }
            })
        }
        b.crumbsScroll.post { b.crumbsScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun goTo(path: String) {
        clearSelection()
        val s = stacks[1]
        s[s.lastIndex] = Loc.Folder(path)
        load()
    }

    private fun volumesMenu(anchor: View) {
        val vols = Fs.volumes(this)
        val m = PopupMenu(this, anchor)
        vols.forEachIndexed { i, v -> m.menu.add(0, i, i, v.name) }
        m.setOnMenuItemClickListener { goTo(vols[it.itemId].path); true }
        m.show()
    }

    // ------------------------------------------------------------------ accueil

    private fun buildHome() {
        if (!Fs.granted(this)) return
        val c = b.homeContent
        c.removeAllViews()
        header("Stockage")
        for (v in Fs.volumes(this)) {
            val row = homeRow(
                when (v.kind) { Volume.Kind.INTERNAL -> R.drawable.ic_phone; Volume.Kind.SD -> R.drawable.ic_sd; Volume.Kind.USB -> R.drawable.ic_usb },
                v.name, "",
            ) { stacks[1].clear(); stacks[1] += Loc.Folder(v.path); b.bottomNav.selectedItemId = R.id.nav_browse }
            val total = v.total
            val free = v.free
            row.sub.text = if (total > 0) "${Fmt.size(free)} libres sur ${Fmt.size(total)}" else "Illisible"
            if (total > 0) { row.bar.isVisible = true; row.bar.progress = ((total - free) * 1000 / total).toInt() }
        }
        header("Catégories")
        val rows = Category.entries.associateWith { cat ->
            homeRow(
                when (cat) {
                    Category.IMAGES -> R.drawable.ic_image; Category.VIDEOS -> R.drawable.ic_video; Category.AUDIO -> R.drawable.ic_audio
                    Category.DOCS -> R.drawable.ic_doc; Category.DOWNLOADS -> R.drawable.ic_download; Category.APK -> R.drawable.ic_apk
                },
                cat.label, "…",
            ) {
                if (cat == Category.DOWNLOADS) { stacks[1].clear(); stacks[1] += Loc.Folder(Index.downloads()); b.bottomNav.selectedItemId = R.id.nav_browse }
                else push(Loc.Cat(cat))
            }
        }
        if (!picking) {
            header("Outils")
            homeRow(R.drawable.ic_space, "Faire de la place", "Gros fichiers, gros dossiers et doublons") {
                startActivity(Intent(this, AnalyzeActivity::class.java))
            }
            val trashRow = homeRow(R.drawable.ic_delete, "Corbeille", "…") { startActivity(Intent(this, TrashActivity::class.java)) }
            thread {
                val list = runCatching { trash.list() }.getOrDefault(emptyList())
                runOnUiThread {
                    trashRow.sub.text = if (list.isEmpty()) "Vide" else "${Fmt.count(list.size, "élément", "éléments")} · ${Fmt.size(list.sumOf { it.size })}"
                }
            }
        }
        thread {
            val sum = runCatching { Index.summary(this) }.getOrDefault(emptyMap())
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                rows.forEach { (cat, row) ->
                    val (n, size) = sum[cat] ?: (0 to 0L)
                    row.sub.text = if (n == 0) "Aucun fichier" else "${Fmt.count(n, "fichier", "fichiers")} · ${Fmt.size(size)}"
                }
            }
        }
    }

    private fun header(text: String) {
        val v = LayoutInflater.from(this).inflate(R.layout.item_header, b.homeContent, false) as TextView
        v.text = text
        b.homeContent.addView(v)
    }

    private fun homeRow(icon: Int, name: String, sub: String, onClick: () -> Unit): ItemHomeBinding {
        val r = ItemHomeBinding.inflate(layoutInflater, b.homeContent, false)
        r.icon.setImageResource(icon)
        r.name.text = name
        r.sub.text = sub
        r.root.setOnClickListener { onClick() }
        b.homeContent.addView(r.root)
        return r
    }

    // ------------------------------------------------------------------ liste

    private fun layout() {
        val grid = prefs.grid
        adapter.grid = grid
        val lm = b.list.layoutManager
        if (grid) {
            val span = maxOf(3, (resources.displayMetrics.widthPixels / resources.displayMetrics.density / 110).toInt())
            if (lm !is GridLayoutManager || lm.spanCount != span) b.list.layoutManager = GridLayoutManager(this, span)
        } else if (lm == null || lm is GridLayoutManager) b.list.layoutManager = LinearLayoutManager(this)
    }

    private fun load() {
        renderChrome()
        if (tab == 0 || !Fs.granted(this)) return
        val l = loc ?: return
        layout()
        adapter.showFolder = l !is Loc.Folder
        searchJob?.cancelled = true
        val gen = ++generation
        b.loading.isVisible = true
        b.empty.isVisible = false
        if (l is Loc.Search) { search(l, gen); return }
        thread {
            val list: List<Entry>? = runCatching {
                when (l) {
                    is Loc.Folder -> Fs.list(l.path)
                    is Loc.Cat -> Index.category(this, l.category)
                    is Loc.Recent -> Index.recent(this)
                    else -> emptyList()
                }
            }.getOrNull()
            val shown = list?.let { filtered(it).let { f -> if (l is Loc.Recent) f else f.sortedWith(prefs.sort.comparator(prefs.desc)) } }
            runOnUiThread {
                if (gen != generation || isDestroyed) return@runOnUiThread
                b.loading.isVisible = false
                adapter.submit(shown.orEmpty())
                b.empty.isVisible = shown.isNullOrEmpty()
                b.empty.text = when {
                    shown == null -> "Ce dossier ne peut pas être lu."
                    l is Loc.Folder -> "Dossier vide"
                    l is Loc.Recent -> "Aucun fichier modifié ces 30 derniers jours."
                    else -> "Aucun fichier"
                }
                renderChrome()
            }
        }
    }

    /** En choix de fichier : seulement les types demandés (les dossiers restent pour naviguer). */
    private fun filtered(list: List<Entry>): List<Entry> {
        if (!picking || pickTypes.isEmpty()) return list
        return list.filter { e -> e.dir || pickTypes.any { t -> mimeMatches(t, Opener.mime(e.name)) } }
    }

    private fun mimeMatches(pattern: String, mime: String): Boolean {
        val (pt, ps) = pattern.lowercase().split('/').let { it[0] to it.getOrElse(1) { "*" } }
        val (mt, ms) = mime.lowercase().split('/').let { it[0] to it.getOrElse(1) { "" } }
        return (pt == "*" || pt == mt) && (ps == "*" || ps == ms)
    }

    private fun clicked(e: Entry) {
        if (adapter.selected.isNotEmpty()) { toggle(e); return }
        if (e.dir) {
            if (loc is Loc.Folder && tab == 1) { stacks[1].add(Loc.Folder(e.path)); clearSelection(); load() }
            else push(Loc.Folder(e.path), onTab = 1)
            return
        }
        if (picking) { returnPicked(listOf(File(e.path))); return }
        Opener.open(this, File(e.path))
    }

    private fun longClicked(e: Entry) {
        if (picking && (!pickMultiple || e.dir)) return
        toggle(e)
    }

    private fun toggle(e: Entry) {
        if (picking && e.dir) return
        if (!adapter.selected.remove(e.path)) adapter.selected.add(e.path)
        adapter.refreshSelection()
        renderChrome()
    }

    private fun clearSelection() {
        if (adapter.selected.isEmpty()) return
        adapter.selected.clear()
        adapter.refreshSelection()
        renderChrome()
    }

    private fun selectedFiles() = adapter.selected.map { File(it) }

    // ------------------------------------------------------------------ recherche

    private fun openSearch() {
        clearSelection()
        b.searchBar.isVisible = true
        b.normalBar.isVisible = false
        val l = loc
        b.query.hint = if (tab != 0 && l is Loc.Folder && !isVolumeRoot(l.path)) "Rechercher dans « ${File(l.path).name} »" else "Rechercher un fichier"
        b.query.setText("")
        b.query.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(b.query, 0)
    }

    private fun closeSearch(reload: Boolean = true) {
        searchJob?.cancelled = true
        main.removeCallbacks(runSearch)
        hideKeyboard()
        b.searchBar.isVisible = false
        val s = stacks[tab]
        if (s.lastOrNull() is Loc.Search) { s.removeAt(s.lastIndex); if (reload) load() }
        renderChrome()
    }

    private fun hideKeyboard() =
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(b.query.windowToken, 0)

    private val runSearch = Runnable {
        if (!b.searchBar.isVisible) return@Runnable
        val q = b.query.text.toString().trim()
        val s = stacks[tab]
        if (q.isEmpty()) {
            if (s.lastOrNull() is Loc.Search) { s.removeAt(s.lastIndex); load() }
            return@Runnable
        }
        val prev = (s.lastOrNull() as? Loc.Search)
        val base = if (prev != null) s.getOrNull(s.size - 2) else s.lastOrNull()
        val roots = if (tab != 0 && base is Loc.Folder && !isVolumeRoot(base.path)) listOf(base.path) else Fs.volumes(this).map { it.path }
        val l = Loc.Search(q, roots, q)
        if (tab == 0) {
            // Depuis l'accueil, les résultats s'affichent dans Parcourir.
            stacks[1].add(l)
            tab = 1
            b.home.isVisible = false
            b.listBox.isVisible = true
            b.bottomNav.menu.findItem(R.id.nav_browse).isChecked = true
            load()
            return@Runnable
        }
        if (prev != null) s[s.lastIndex] = l else s.add(l)
        load()
    }

    private fun search(l: Loc.Search, gen: Int) {
        val job = Job()
        searchJob = job
        val found = ArrayList<Entry>()
        adapter.submit(emptyList())
        thread {
            Walk.search(l.roots, l.query, job) { batch ->
                runOnUiThread {
                    if (gen != generation || job.cancelled) return@runOnUiThread
                    found += filtered(batch)
                    adapter.submit(found.sortedWith(prefs.sort.comparator(prefs.desc)))
                }
            }
            runOnUiThread {
                if (gen != generation) return@runOnUiThread
                b.loading.isVisible = false
                b.empty.isVisible = found.isEmpty()
                b.empty.text = "Aucun fichier ne correspond à « ${l.query} »."
            }
        }
    }

    // ------------------------------------------------------------------ menus

    private fun menu(anchor: View) {
        val m = PopupMenu(this, anchor)
        if (tab != 0) {
            m.menu.add(0, 1, 0, "Trier par…")
            m.menu.add(0, 2, 1, if (prefs.grid) "Affichage en liste" else "Affichage en grille")
            if (adapter.items.isNotEmpty() && (!picking || pickMultiple)) m.menu.add(0, 3, 2, "Tout sélectionner")
        }
        if (!picking) {
            if (tab != 0 && loc is Loc.Folder) m.menu.add(0, 4, 3, "Nouveau dossier")
            m.menu.add(0, 5, 4, "Faire de la place")
            m.menu.add(0, 6, 5, "Corbeille")
        }
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> sortDialog()
                2 -> { prefs.grid = !prefs.grid; load() }
                3 -> selectAll()
                4 -> newFolder()
                5 -> startActivity(Intent(this, AnalyzeActivity::class.java))
                6 -> startActivity(Intent(this, TrashActivity::class.java))
            }
            true
        }
        m.show()
    }

    private fun selectAll() {
        adapter.items.filter { !picking || !it.dir }.forEach { adapter.selected.add(it.path) }
        adapter.refreshSelection()
        renderChrome()
    }

    private fun sortDialog() {
        val sorts = Sort.entries
        var pick = prefs.sort
        var desc = prefs.desc
        MaterialAlertDialogBuilder(this)
            .setTitle("Trier par")
            .setSingleChoiceItems(sorts.map { it.label }.toTypedArray(), sorts.indexOf(prefs.sort)) { _, i -> pick = sorts[i] }
            .setNeutralButton(if (desc) "Ordre croissant" else "Ordre décroissant") { _, _ ->
                desc = !desc; prefs.sort = pick; prefs.desc = desc; load()
            }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Trier") { _, _ -> prefs.sort = pick; prefs.desc = desc; load() }
            .show()
    }

    private fun selectionMenu(anchor: View) {
        val files = selectedFiles()
        val m = PopupMenu(this, anchor)
        if (files.size == 1) {
            m.menu.add(0, 1, 0, "Renommer")
            if (files[0].isFile) m.menu.add(0, 2, 1, "Ouvrir avec…")
            if (loc !is Loc.Folder) m.menu.add(0, 3, 2, "Afficher dans le dossier")
        }
        m.menu.add(0, 4, 3, "Propriétés")
        if (adapter.selected.size < adapter.items.size) m.menu.add(0, 5, 4, "Tout sélectionner")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> rename(files[0])
                2 -> { clearSelection(); Opener.openWith(this, files[0]) }
                3 -> { clearSelection(); push(Loc.Folder(files[0].parent ?: Fs.internal), onTab = 1) }
                4 -> properties(files)
                5 -> selectAll()
            }
            true
        }
        m.show()
    }

    // ------------------------------------------------------------------ actions

    private fun returnPicked(files: List<File>) {
        val list = files.filter { it.isFile }
        if (list.isEmpty()) return
        val uris = list.map { Opener.uri(this, it) }
        val data = Intent().setData(uris[0]).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.size > 1 || pickMultiple) {
            data.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        }
        setResult(Activity.RESULT_OK, data)
        finish()
    }

    private fun toClip(move: Boolean) {
        clip = selectedFiles()
        clipMove = move
        clearSelection()
        renderChrome()
    }

    private fun paste() {
        val l = loc as? Loc.Folder ?: return
        val dest = File(l.path)
        val files = clip.filter { it.exists() }
        if (files.isEmpty()) { clip = emptyList(); renderChrome(); return }
        if (Ops.intoItself(files, dest)) {
            Toast.makeText(this, "Impossible de mettre un dossier dans lui-même", Toast.LENGTH_SHORT).show()
            return
        }
        val conflicts = Ops.conflicts(files, dest)
        if (conflicts.isEmpty()) { transfer(files, dest, Conflict.KEEP_BOTH); return }
        val what = if (conflicts.size == 1) "« ${conflicts[0]} » existe déjà ici." else "${conflicts.size} éléments existent déjà ici."
        val choices = arrayOf("Garder les deux (renommer)", "Remplacer", "Ignorer ceux-là")
        var pick = 0
        MaterialAlertDialogBuilder(this)
            .setTitle(what)
            .setSingleChoiceItems(choices, 0) { _, i -> pick = i }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Continuer") { _, _ ->
                transfer(files, dest, listOf(Conflict.KEEP_BOTH, Conflict.REPLACE, Conflict.SKIP)[pick])
            }
            .show()
    }

    private fun transfer(files: List<File>, dest: File, policy: Conflict) {
        val move = clipMove
        runJob(if (move) "Déplacement" else "Copie", { job -> Ops.transfer(this, files, dest, move, policy, job) }) { r ->
            clip = emptyList()
            val verb = if (move) "déplacé" else "copié"
            val msg = when {
                r.cancelled -> "Arrêté : ${Fmt.count(r.count, "élément $verb", "éléments ${verb}s")}"
                r.failed.isNotEmpty() -> "${r.failed.size} élément${if (r.failed.size > 1) "s" else ""} non ${verb}${if (r.failed.size > 1) "s" else ""} : ${r.failed.take(3).joinToString(", ")}"
                else -> "${Fmt.count(r.count, "élément $verb", "éléments ${verb}s")}"
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            load()
        }
    }

    /** Opération longue avec une fenêtre de progression et « Arrêter ». */
    private fun runJob(title: String, work: (Job) -> Outcome, done: (Outcome) -> Unit) {
        val job = Job()
        val bar = LinearProgressIndicator(this).apply { max = 1000; isIndeterminate = true }
        val text = TextView(this).apply { setTextColor(getColor(fr.suite.core.ui.R.color.muted)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }
        val dp = resources.displayMetrics.density
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
            addView(bar); addView(text)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Arrêter") { _, _ -> job.cancelled = true }
            .show()
        val tick = object : Runnable {
            override fun run() {
                if (job.total > 0) { bar.isIndeterminate = false; bar.progress = (job.done * 1000 / job.total).toInt().coerceIn(0, 1000) }
                text.text = if (job.total > 0) "${job.current} · ${Fmt.size(job.done)} sur ${Fmt.size(job.total)}" else job.current
                main.postDelayed(this, 200)
            }
        }
        main.post(tick)
        thread {
            val r = runCatching { work(job) }.getOrElse { Outcome(0, listOf(it.message ?: "erreur")) }
            runOnUiThread {
                main.removeCallbacks(tick)
                runCatching { dialog.dismiss() }
                if (!isDestroyed) done(r)
            }
        }
    }

    private fun confirmDelete(files: List<File>) {
        if (files.isEmpty()) return
        val what = if (files.size == 1) "« ${files[0].name} »" else "ces ${files.size} éléments"
        MaterialAlertDialogBuilder(this)
            .setTitle("Mettre $what à la corbeille ?")
            .setMessage("Tu pourras les restaurer pendant 30 jours.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Corbeille") { _, _ -> toTrash(files) }
            .show()
    }

    private fun toTrash(files: List<File>) {
        clearSelection()
        thread {
            val r = runCatching { trash.put(files) }.getOrNull()
            runOnUiThread {
                load()
                if (r == null) { Toast.makeText(this, "Suppression impossible", Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                if (r.ids.isNotEmpty()) {
                    Snackbar.make(b.root, "${Fmt.count(r.ids.size, "élément mis", "éléments mis")} à la corbeille", Snackbar.LENGTH_LONG)
                        .setAnchorView(b.bottomNav)
                        .setAction("Annuler") { thread { trash.restore(r.ids); runOnUiThread { load() } } }
                        .show()
                }
                if (r.failed.isNotEmpty()) deleteForever(r.failed)
            }
        }
    }

    /** Stockage sans corbeille possible (lecture seule, carte SD…) : supprimer pour de bon, après confirmation. */
    private fun deleteForever(files: List<File>) {
        val what = if (files.size == 1) "« ${files[0].name} » ne peut pas aller" else "${files.size} éléments ne peuvent pas aller"
        MaterialAlertDialogBuilder(this)
            .setTitle("$what à la corbeille")
            .setMessage("Les supprimer définitivement ?")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                thread {
                    val before = files.map { it.path }
                    val failed = files.filter { !it.deleteRecursively() }
                    Fs.scan(this, before)
                    runOnUiThread {
                        load()
                        if (failed.isNotEmpty()) Toast.makeText(this, "Suppression impossible : ce stockage est en lecture seule", Toast.LENGTH_LONG).show()
                    }
                }
            }
            .show()
    }

    private fun newFolder() {
        val l = loc as? Loc.Folder ?: return
        val parent = File(l.path)
        textDialog("Nouveau dossier", Names.unique("Nouveau dossier", true) { File(parent, it).exists() }, "Créer", selectAll = true) { name ->
            Ops.mkdir(parent, name)?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show(); return@textDialog }
            load()
        }
    }

    private fun rename(f: File) {
        textDialog("Renommer", f.name, "Renommer", selectAll = false, stemOnly = f.isFile) { name ->
            clearSelection()
            thread {
                val err = Ops.rename(this, f, name.trim())
                runOnUiThread { if (err != null) Toast.makeText(this, err, Toast.LENGTH_SHORT).show(); load() }
            }
        }
    }

    private fun textDialog(title: String, value: String, ok: String, selectAll: Boolean, stemOnly: Boolean = false, done: (String) -> Unit) {
        val dp = resources.displayMetrics.density
        val field = android.widget.EditText(this).apply {
            setText(value)
            setSingleLine()
            val ext = Names.ext(value)
            if (selectAll) selectAll() else setSelection(0, if (stemOnly && ext.isNotEmpty()) value.length - ext.length - 1 else value.length)
        }
        val box = android.widget.FrameLayout(this).apply {
            setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0)
            addView(field)
        }
        val d = MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton(ok) { _, _ -> done(field.text.toString()) }
            .create()
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
        field.requestFocus()
    }

    private fun properties(files: List<File>) {
        val now = System.currentTimeMillis()
        val lines = ArrayList<String>()
        if (files.size == 1) {
            val f = files[0]
            lines += "Nom : ${f.name}"
            lines += "Emplacement : ${f.parent}"
            lines += "Type : ${if (f.isDirectory) "Dossier" else Opener.mime(f.name)}"
            lines += "Modifié : ${Fmt.date(f.lastModified(), now)}"
        } else {
            lines += "${files.size} éléments"
        }
        val sizeLine = TextView(this)
        val text = TextView(this).apply {
            this.text = lines.joinToString("\n")
            setTextIsSelectable(true)
            setTextColor(getColor(fr.suite.core.ui.R.color.on_bg))
        }
        sizeLine.text = "Taille : calcul…"
        sizeLine.setTextColor(getColor(fr.suite.core.ui.R.color.on_bg))
        val dp = resources.displayMetrics.density
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
            addView(text); addView(sizeLine)
        }
        val job = Job()
        MaterialAlertDialogBuilder(this)
            .setTitle("Propriétés")
            .setView(box)
            .setPositiveButton("Fermer", null)
            .setOnDismissListener { job.cancelled = true }
            .show()
        thread {
            val (size, count) = Fs.measure(files) { job.cancelled }
            runOnUiThread {
                val dirs = files.any { it.isDirectory }
                sizeLine.text = "Taille : ${Fmt.size(size)}" + if (dirs) " (${Fmt.count(count, "fichier", "fichiers")})" else ""
            }
        }
    }

    companion object {
        const val EXTRA_PATH = "path"
    }
}

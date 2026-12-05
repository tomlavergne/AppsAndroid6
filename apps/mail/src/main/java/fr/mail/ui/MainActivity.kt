package fr.mail.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.PopupMenu
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.mail.App
import fr.mail.R
import fr.mail.data.Account
import fr.mail.data.Folder
import fr.mail.data.Msg
import fr.mail.data.OutState
import fr.mail.data.Role
import fr.mail.databinding.ActivityMainBinding
import fr.mail.net.MailException
import fr.mail.sync.Notifier
import fr.mail.sync.Ops
import fr.mail.sync.Sync
import fr.mail.sync.Work
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Liste des fils d'un dossier (ou de toutes les boîtes de réception), recherche, sélection, balayage. */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val app get() = App.instance
    private val db get() = app.db
    private lateinit var adapter: ThreadAdapter

    private var place: Place = Place.Inboxes
    private var accounts: List<Account> = emptyList()
    private var folders: Map<Long, List<Folder>> = emptyMap()
    private var query = ""
    /** Messages trouvés sur le serveur pour la recherche en cours. */
    private var serverHits: Set<Long> = emptySet()
    private var selection = linkedSetOf<Long>()
    private var refreshJob: Job? = null
    private var lastRefresh = 0L
    private var problem: String? = null
    private var limit = 200

    private val compose = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ComposeActivity.sentSnackbar(this, b.root, r.data)
    }
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.accent(this)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        Ui.insets(b.root)
        place = Place.of(intent.getLongExtra(EXTRA_PLACE, app.prefs.lastFolder))

        adapter = ThreadAdapter(::click, ::longClick)
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                // Plus de lignes en bas de la liste
                if (lm.findLastVisibleItemPosition() > adapter.itemCount - 10 && adapter.itemCount >= limit) { limit += 200; load() }
            }
        })
        swipe()
        b.refresh.setColorSchemeColors(MaterialColors.getColor(b.root, androidx.appcompat.R.attr.colorPrimary))
        b.refresh.setProgressBackgroundColorSchemeColor(getColor(fr.suite.core.ui.R.color.surface_high))
        b.refresh.setOnRefreshListener { refresh() }
        b.fab.setOnClickListener { compose.launch(ComposeActivity.new(this, accountForCompose())) }
        b.folderButton.setOnClickListener { pickFolder() }
        b.settings.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        b.searchOpen.setOnClickListener { openSearch() }
        b.searchClose.setOnClickListener { closeSearch() }
        b.search.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { hideKeyboard(); true } else false
        }
        b.search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString().orEmpty()
                if (q != query) { query = q; serverHits = emptySet(); load() }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
        })
        b.selClose.setOnClickListener { clearSelection() }
        b.selRead.setOnClickListener { withSelected { msgs -> Ops.setSeen(msgs, msgs.any { !it.seen }) }; clearSelection() }
        b.selArchive.setOnClickListener { archive(selection.toList()) }
        b.selDelete.setOnClickListener { trash(selection.toList()) }
        b.selMore.setOnClickListener { selectionMenu(it) }
        b.banner.setOnClickListener { bannerClick() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    selection.isNotEmpty() -> clearSelection()
                    b.searchBar.visibility == View.VISIBLE -> closeSearch()
                    else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
                }
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { app.changes.collect { load() } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasExtra(EXTRA_PLACE)) go(Place.of(intent.getLongExtra(EXTRA_PLACE, -1)))
    }

    override fun onResume() {
        super.onResume()
        Notifier.cancelAll(this)
        app.lastUndo?.let { (text, undo, at) ->
            app.lastUndo = null
            if (System.currentTimeMillis() - at < Ops.UNDO_MS) undoBar(text, undo)
        }
        lifecycleScope.launch {
            val acc = withContext(Dispatchers.IO) { db.accounts() }
            if (acc.isEmpty()) { startActivity(Intent(this@MainActivity, AccountActivity::class.java)); finish(); return@launch }
            if (Build.VERSION.SDK_INT >= 33 && !app.prefs.askedNotif &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) { app.prefs.askedNotif = true; notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) }
            if (System.currentTimeMillis() - lastRefresh > 120_000) refresh()
        }
    }

    // ——— Données ———

    private fun folderIds(): List<Long> = when (val p = place) {
        Place.Inboxes -> folders.values.flatten().filter { it.role == Role.INBOX }.map { it.id }
        Place.Flagged -> folders.values.flatten().filter { it.role != Role.TRASH && it.role != Role.JUNK }.map { it.id }
        Place.Outbox -> emptyList()
        is Place.In -> listOf(p.folderId)
    }

    private var loadJob: Job? = null

    private fun load() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                val acc = db.accounts()
                val fl = acc.associate { it.id to db.folders(it.id) }
                accounts = acc
                folders = fl
                val p = place
                if (p is Place.In && fl.values.flatten().none { it.id == p.folderId }) place = Place.Inboxes
                val items = ArrayList<Item>()
                val outbox = db.outbox()
                when (val pl = place) {
                    Place.Outbox -> outbox.forEach { items += Item.O(it) }
                    else -> {
                        if (pl is Place.In && fl.values.flatten().firstOrNull { it.id == pl.folderId }?.role == Role.DRAFTS && query.isBlank()) {
                            db.localDrafts(listOf(fl.values.flatten().first { it.id == pl.folderId }.accountId)).forEach { items += Item.D(it) }
                        }
                        db.threads(folderIds(), limit, query.takeIf { it.isNotBlank() }, flaggedOnly = pl == Place.Flagged, bodyHits = serverHits)
                            .forEach { items += Item.T(it) }
                        if (query.isNotBlank() && pl !is Place.Flagged) items += Item.Footer("Chercher « ${query.trim()} » sur le serveur")
                    }
                }
                items to outbox
            }
            val (items, outbox) = data
            adapter.submitList(items)
            selection.retainAll(items.filterIsInstance<Item.T>().map { it.row.thread }.toSet())
            showSelection()
            title()
            b.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            b.empty.text = when {
                query.isNotBlank() -> "Aucun message trouvé"
                place == Place.Flagged -> "Aucun message suivi.\nTouche l'étoile d'un message pour le retrouver ici."
                place == Place.Outbox -> "Boîte d'envoi vide"
                refreshJob?.isActive == true -> "Relève en cours…"
                else -> "Aucun message"
            }
            val failed = outbox.count { it.state == OutState.FAILED }
            val waiting = outbox.count { it.state != OutState.FAILED && it.sendAt <= System.currentTimeMillis() + 60_000 }
            val text = when {
                problem != null -> problem
                failed > 0 && place != Place.Outbox -> "$failed message${if (failed > 1) "s" else ""} non envoyé${if (failed > 1) "s" else ""} — touche pour voir"
                waiting > 0 && place != Place.Outbox -> "$waiting message${if (waiting > 1) "s" else ""} en attente d'envoi"
                else -> null
            }
            b.banner.text = text
            b.banner.visibility = if (text == null) View.GONE else View.VISIBLE
        }
    }

    private fun title() {
        val p = place
        val all = folders.values.flatten()
        b.title.text = when (p) {
            Place.Inboxes -> if (accounts.size > 1) "Toutes les boîtes" else "Boîte de réception"
            Place.Flagged -> "Suivis"
            Place.Outbox -> "Boîte d'envoi"
            is Place.In -> all.firstOrNull { it.id == p.folderId }?.label ?: ""
        }
        val sub = when (p) {
            is Place.In -> if (accounts.size > 1) accounts.firstOrNull { a -> all.firstOrNull { it.id == p.folderId }?.accountId == a.id }?.email else null
            Place.Inboxes -> if (accounts.size == 1) accounts[0].email else null
            else -> null
        }
        b.subtitle.text = sub
        b.subtitle.visibility = if (sub == null) View.GONE else View.VISIBLE
    }

    private fun go(p: Place) {
        place = p
        app.prefs.lastFolder = p.code
        limit = 200
        clearSelection()
        if (b.searchBar.visibility == View.VISIBLE) closeSearch()
        load()
        b.list.scrollToPosition(0)
        // Dossier jamais relevé : on le relève.
        if (p is Place.In && folders.values.flatten().firstOrNull { it.id == p.folderId }?.syncedAt == 0L) refresh()
    }

    private fun pickFolder() {
        lifecycleScope.launch {
            val out = withContext(Dispatchers.IO) { db.outbox().size }
            FolderSheet.show(this@MainActivity, accounts, folders, out, place, ::go) {
                startActivity(Intent(this@MainActivity, AccountActivity::class.java))
            }
        }
    }

    /** Relève les comptes concernés par ce qui est affiché. */
    private fun refresh() {
        if (refreshJob?.isActive == true) return
        b.refresh.isRefreshing = true
        refreshJob = lifecycleScope.launch {
            val errors = ArrayList<String>()
            withContext(Dispatchers.IO) {
                val p = place
                val acc = db.accounts()
                for (a in acc) {
                    val folder = (p as? Place.In)?.let { pl -> db.folder(pl.folderId) }
                    if (folder != null && folder.accountId != a.id) continue
                    try {
                        val roles = if (folder != null) setOf(Role.INBOX) else Sync.AUTO
                        Sync.account(a, roles, listOfNotNull(folder?.id))
                        Notifier.clearAuth(app, a.id)
                    } catch (e: MailException) {
                        errors += if (e.auth) "${a.email} : connexion refusée — touche pour corriger" else "${a.email} : ${Ui.error(e)}"
                    } catch (e: Exception) {
                        errors += "${a.email} : ${Ui.error(e)}"
                    }
                }
                // Envois restés en attente
                for (o in db.outbox()) if (o.state == OutState.QUEUED && o.sendAt <= System.currentTimeMillis()) Work.send(o.id, 0)
            }
            if (errors.isEmpty()) lastRefresh = System.currentTimeMillis()
            problem = errors.firstOrNull()
            b.refresh.isRefreshing = false
            load()
        }
    }

    private fun bannerClick() {
        val p = problem
        if (p != null && p.contains("connexion refusée")) {
            accounts.firstOrNull { p.startsWith(it.email) }?.let { startActivity(AccountActivity.edit(this, it.id)); return }
        }
        if (p != null) { refresh(); return }
        go(Place.Outbox)
    }

    // ——— Lignes ———

    private fun click(item: Item) {
        if (selection.isNotEmpty() && item is Item.T) { toggle(item.row.thread); return }
        when (item) {
            is Item.T -> {
                val p = place
                // Dossier Brouillons : on reprend la rédaction.
                val f = folders.values.flatten().firstOrNull { it.id == item.row.folderId }
                if (f?.role == Role.DRAFTS) { compose.launch(ComposeActivity.fromServerDraft(this, item.row.latestId)); return }
                startActivity(ThreadActivity.intent(this, item.row.thread, if (p is Place.In) p.folderId else item.row.folderId, p !is Place.In))
            }
            is Item.D -> compose.launch(ComposeActivity.draft(this, item.draft.id))
            is Item.O -> outboxClick(item)
            is Item.Footer -> searchServer()
        }
    }

    private fun outboxClick(item: Item.O) {
        val o = item.out
        val options = arrayOf("Modifier (annule l'envoi)", "Envoyer maintenant", "Supprimer")
        MaterialAlertDialogBuilder(this).setTitle(o.subject.ifBlank { "(sans objet)" })
            .setItems(options) { _, which ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        when (which) {
                            0 -> { Work.cancelSend(o.id); db.unqueue(o.id) }
                            1 -> { db.queue(o.draftId, o.accountId, System.currentTimeMillis()); db.outboxForDraft(o.draftId)?.let { Work.send(it.id, 0) } }
                            2 -> { Work.cancelSend(o.id); db.unqueue(o.id); db.deleteDraft(o.draftId) }
                        }
                    }
                    app.touch()
                    if (which == 0) compose.launch(ComposeActivity.draft(this@MainActivity, o.draftId))
                }
            }.show()
    }

    private fun longClick(item: Item) { if (item is Item.T) toggle(item.row.thread) }

    private fun toggle(thread: Long) {
        if (!selection.remove(thread)) selection += thread
        showSelection()
    }

    private fun clearSelection() { selection.clear(); showSelection() }

    private fun showSelection() {
        adapter.selected = selection.toSet()
        val on = selection.isNotEmpty()
        b.selectionBar.visibility = if (on) View.VISIBLE else View.GONE
        b.selCount.text = "${selection.size}"
        b.fab.visibility = if (on) View.GONE else View.VISIBLE
    }

    /** Messages des fils sélectionnés, dans le(s) dossier(s) affiché(s). */
    private fun messagesOf(threads: Collection<Long>): List<Msg> {
        val ids = folderIds()
        return threads.flatMap { t -> if (place == Place.Flagged) db.threadIn(t, ids).filter { it.flagged } else db.threadIn(t, ids) }
    }

    private fun withSelected(f: (List<Msg>) -> Unit) {
        val threads = selection.toList()
        lifecycleScope.launch(Dispatchers.IO) { f(messagesOf(threads)) }
    }

    private fun selectionMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Marquer comme non lu")
        m.menu.add(0, 2, 0, "Suivre")
        m.menu.add(0, 3, 0, "Ne plus suivre")
        m.menu.add(0, 4, 0, "Déplacer…")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> { withSelected { msgs -> Ops.setSeen(msgs, false) }; clearSelection() }
                2 -> { withSelected { msgs -> msgs.maxByOrNull { m -> m.date }?.let { last -> Ops.setFlagged(listOf(last), true) } }; clearSelection() }
                3 -> { withSelected { msgs -> Ops.setFlagged(msgs, false) }; clearSelection() }
                4 -> move(selection.toList())
            }
            true
        }
        m.show()
    }

    private fun archive(threads: List<Long>) {
        clearSelection()
        lifecycleScope.launch {
            val undo = withContext(Dispatchers.IO) {
                val msgs = messagesOf(threads)
                val byAcc = msgs.groupBy { it.accountId }
                val undos = byAcc.mapNotNull { (acc, list) ->
                    val dest = Ops.archiveFolder(acc) ?: return@mapNotNull null
                    Ops.move(list, dest)
                }
                if (undos.isEmpty()) null else Ops.Undo(undos.flatMap { it.ops }, undos.flatMap { it.restore })
            }
            if (undo == null) { Snackbar.make(b.root, "Ce compte n'a pas de dossier Archives", Snackbar.LENGTH_LONG).show(); load(); return@launch }
            undoBar(if (threads.size > 1) "${threads.size} fils archivés" else "Archivé", undo)
        }
    }

    private fun trash(threads: List<Long>) {
        clearSelection()
        lifecycleScope.launch {
            val undo = withContext(Dispatchers.IO) { Ops.trash(messagesOf(threads)) }
            undoBar(if (threads.size > 1) "${threads.size} fils supprimés" else "Supprimé", undo)
        }
    }

    private fun move(threads: List<Long>) {
        val accIds = folders.values.flatten().filter { it.id in folderIds() }.map { it.accountId }.toSet()
        if (accIds.size != 1) { Snackbar.make(b.root, "Choisis des messages d'un seul compte", Snackbar.LENGTH_SHORT).show(); return }
        val targets = folders[accIds.first()].orEmpty().filter { (place as? Place.In)?.folderId != it.id }
        MaterialAlertDialogBuilder(this).setTitle("Déplacer vers")
            .setItems(targets.map { if (it.role == Role.OTHER) it.name else it.label }.toTypedArray()) { _, i ->
                clearSelection()
                lifecycleScope.launch {
                    val undo = withContext(Dispatchers.IO) { Ops.move(messagesOf(threads), targets[i]) }
                    undoBar("Déplacé vers « ${targets[i].label} »", undo)
                }
            }.show()
    }

    private fun undoBar(text: String, undo: Ops.Undo) {
        Snackbar.make(b.root, text, Snackbar.LENGTH_LONG)
            .setAction("Annuler") { lifecycleScope.launch(Dispatchers.IO) { Ops.undo(undo) } }
            .show()
    }

    /** Balayer vers la droite : archiver ; vers la gauche : supprimer. */
    private fun swipe() {
        val dp = resources.displayMetrics.density
        val bg = ColorDrawable(getColor(fr.suite.core.ui.R.color.surface_high))
        val archive = ContextCompat.getDrawable(this, R.drawable.ic_archive)!!.mutate().apply { setTint(getColor(fr.suite.core.ui.R.color.on_bg)) }
        val delete = ContextCompat.getDrawable(this, R.drawable.ic_delete)!!.mutate().apply { setTint(getColor(fr.suite.core.ui.R.color.on_bg)) }
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
            override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                val pos = vh.bindingAdapterPosition
                if (pos < 0 || selection.isNotEmpty() || adapter.currentList.getOrNull(pos) !is Item.T) return 0
                return super.getSwipeDirs(rv, vh)
            }
            override fun onMove(rv: RecyclerView, a: RecyclerView.ViewHolder, t: RecyclerView.ViewHolder) = false
            override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) {
                val item = adapter.currentList.getOrNull(vh.bindingAdapterPosition) as? Item.T ?: return
                if (dir == ItemTouchHelper.RIGHT) archive(listOf(item.row.thread)) else trash(listOf(item.row.thread))
            }
            override fun onChildDraw(c: Canvas, rv: RecyclerView, vh: RecyclerView.ViewHolder, dX: Float, dY: Float, state: Int, active: Boolean) {
                val v = vh.itemView
                if (dX != 0f) {
                    bg.setBounds(if (dX > 0) v.left else v.right + dX.toInt(), v.top, if (dX > 0) v.left + dX.toInt() else v.right, v.bottom)
                    bg.draw(c)
                    val icon = if (dX > 0) archive else delete
                    val size = (24 * dp).toInt()
                    val top = v.top + (v.height - size) / 2
                    val left = if (dX > 0) v.left + (24 * dp).toInt() else v.right - (24 * dp).toInt() - size
                    icon.setBounds(left, top, left + size, top + size)
                    icon.draw(c)
                }
                super.onChildDraw(c, rv, vh, dX, dY, state, active)
            }
        }).attachToRecyclerView(b.list)
    }

    // ——— Recherche ———

    private fun openSearch() {
        b.searchBar.visibility = View.VISIBLE
        b.search.requestFocus()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(b.search, 0)
    }

    private fun closeSearch() {
        b.search.setText("")
        b.searchBar.visibility = View.GONE
        hideKeyboard()
    }

    private fun hideKeyboard() = getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(b.search.windowToken, 0)

    private fun searchServer() {
        val q = query.trim()
        if (q.isEmpty()) return
        hideKeyboard()
        b.refresh.isRefreshing = true
        lifecycleScope.launch {
            val found = ArrayList<Long>()
            var error: String? = null
            withContext(Dispatchers.IO) {
                for (f in folderIds()) {
                    try { found += Sync.searchServer(f, q) } catch (e: Exception) { error = Ui.error(e) }
                }
            }
            b.refresh.isRefreshing = false
            serverHits = found.toSet()
            load()
            Snackbar.make(b.root, error ?: if (found.isEmpty()) "Rien trouvé sur le serveur" else "${found.size} message${if (found.size > 1) "s" else ""} trouvé${if (found.size > 1) "s" else ""}", Snackbar.LENGTH_SHORT).show()
        }
    }

    /** Compte proposé pour un nouveau message : celui du dossier affiché. */
    private fun accountForCompose(): Long {
        val p = place
        if (p is Place.In) folders.values.flatten().firstOrNull { it.id == p.folderId }?.let { return it.accountId }
        return accounts.firstOrNull()?.id ?: 0
    }

    companion object {
        const val EXTRA_PLACE = "place"
        fun outboxIntent(ctx: Context) = Intent(ctx, MainActivity::class.java).putExtra(EXTRA_PLACE, -3L)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

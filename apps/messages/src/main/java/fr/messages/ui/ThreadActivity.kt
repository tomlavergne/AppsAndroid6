package fr.messages.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.telephony.SubscriptionManager
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.messages.App
import fr.messages.R
import fr.messages.data.Blocklist
import fr.messages.data.Message
import fr.messages.data.Part
import fr.messages.data.Phone
import fr.messages.data.Sim
import fr.messages.data.Sims
import fr.messages.data.Status
import fr.messages.data.Threads
import fr.messages.databinding.ActivityThreadBinding
import fr.messages.databinding.ItemAttachmentBinding
import fr.messages.mms.Attachment
import fr.messages.mms.Attachments
import fr.messages.mms.MmsReceiver
import fr.messages.mms.MmsSender
import fr.messages.notif.Notifier
import fr.messages.schedule.Scheduler
import fr.messages.send.Outbox
import fr.messages.sms.Gsm7
import fr.messages.sms.SmsSender
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Une conversation : fil des messages et zone de saisie (texte, pièces jointes, SIM, programmation). */
class ThreadActivity : AppCompatActivity() {
    private lateinit var b: ActivityThreadBinding
    private val app get() = App.instance
    private val prefs get() = app.prefs

    private var threadId = -1L
    private var addresses: List<String> = emptyList()
    private val group get() = addresses.size > 1
    private var sims: List<Sim> = emptyList()
    private var subId = -1
    private val attachments = ArrayList<Attachment>()
    private lateinit var adapter: MessageAdapter
    private var limit = PAGE
    private var loaded = 0
    private var firstLoad = true
    private var cameraUri: Uri? = null
    private var resumed = false

    private val gallery = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { uris -> uris.forEach { add(it) } }
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cameraUri?.let { add(it, "image/jpeg") } }
    private val audio = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { add(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityThreadBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        cameraUri = savedInstanceState?.getParcelable("camera")
        b.toolbar.setNavigationOnClickListener { finish() }
        b.toolbar.setOnMenuItemClickListener { onMenu(it.itemId); true }

        adapter = MessageAdapter(::loadImage, ::onMessageClick, ::onMessageLongClick, ::openPart)
        adapter.highlight = intent.getLongExtra(EXTRA_HIGHLIGHT, -1)
        adapter.highlightMms = intent.getBooleanExtra(EXTRA_HIGHLIGHT_MMS, false)
        b.list.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        b.list.adapter = adapter
        b.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                // Messages plus anciens chargés en remontant tout en haut.
                if (dy < 0 && !rv.canScrollVertically(-1) && loaded >= limit) { limit += PAGE; lifecycleScope.launch { reload() } }
            }
        })

        b.input.doAfterTextChanged { updateCounter() }
        b.send.setOnClickListener { send(null) }
        b.send.setOnLongClickListener { schedule(); true }
        b.attach.setOnClickListener { attachMenu() }
        b.sim.setOnClickListener {
            Dialogs.pickSim(this, sims, subId, withDefault = false) { subId = it; showSim() }
        }

        if (savedInstanceState == null) {
            intent.getStringExtra(EXTRA_TEXT)?.let { b.input.setText(it); b.input.setSelection(it.length) }
            intent.getStringArrayListExtra(EXTRA_FILES)?.forEach { add(Uri.parse(it)) }
        }

        lifecycleScope.launch {
            val ctx = applicationContext
            val (id, addrs) = withContext(Dispatchers.IO) {
                var id = intent.getLongExtra(EXTRA_THREAD, -1)
                var addrs = intent.getStringArrayExtra(EXTRA_ADDRESSES)?.toList().orEmpty()
                if (id < 0 && addrs.isNotEmpty()) id = Threads.threadId(ctx, addrs)
                if (addrs.isEmpty() && id >= 0) addrs = Threads.addressesOf(ctx, id)
                id to addrs
            }
            threadId = id
            addresses = addrs
            if (resumed) app.visibleThread = threadId
            withContext(Dispatchers.IO) {
                sims = Sims.list(ctx)
                val last = Threads.lastSubId(ctx, id)
                subId = when {
                    sims.any { it.subId == last } -> last
                    else -> Sims.resolve(ctx, prefs, -1).takeIf { it >= 0 }
                        ?: (if (Build.VERSION.SDK_INT >= 24) SubscriptionManager.getDefaultSmsSubscriptionId() else -1)
                }
            }
            showHeader()
            showSim()
            updateCounter()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest { delay(80); reload() }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putParcelable("camera", cameraUri)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        app.visibleThread = threadId
        markRead()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        app.visibleThread = -1
    }

    private fun markRead() {
        val id = threadId
        if (id < 0) return
        val ctx = applicationContext
        app.scope.launch { Threads.markRead(ctx, id); Notifier.cancel(ctx, id) }
    }

    private fun showHeader() {
        val contacts = app.contacts
        lifecycleScope.launch {
            val title = withContext(Dispatchers.IO) { contacts.title(addresses) }
            b.toolbar.title = title
            b.toolbar.subtitle = when {
                group -> "${addresses.size} participants"
                addresses.isNotEmpty() && Phone.display(addresses[0]) != title -> Phone.display(addresses[0])
                else -> null
            }
            val meta = app.store.meta.value[threadId]
            b.toolbar.menu.findItem(R.id.call).isVisible = !group && addresses.isNotEmpty() && Phone.isDialable(addresses[0])
            b.toolbar.menu.findItem(R.id.pin).title = if (meta?.pinned == true) "Détacher" else "Épingler"
            b.toolbar.menu.findItem(R.id.archive).title = if (meta?.archived == true) "Désarchiver" else "Archiver"
        }
    }

    private fun showSim() {
        val sim = sims.firstOrNull { it.subId == subId }
        b.sim.visibility = if (sims.size > 1) View.VISIBLE else View.GONE
        b.sim.text = sim?.short?.removePrefix("SIM ") ?: "?"
        b.sim.contentDescription = "Envoyer avec " + (sim?.label ?: "la SIM par défaut")
    }

    // ---------------------------------------------------------------- fil

    private suspend fun reload() {
        if (threadId < 0) return
        val ctx = applicationContext
        val lm = b.list.layoutManager as LinearLayoutManager
        val atBottom = firstLoad || lm.findLastVisibleItemPosition() >= adapter.itemCount - 2
        val previousCount = adapter.itemCount
        val firstVisible = lm.findFirstVisibleItemPosition()
        val (items, count, unread) = withContext(Dispatchers.IO) {
            val msgs = Threads.messages(ctx, threadId, limit, group, addresses.firstOrNull().orEmpty())
            Triple(items(msgs), msgs.size, msgs.any { it.incoming && !it.read })
        }
        loaded = count
        adapter.items = items
        if (unread && resumed) markRead()
        val h = adapter.highlight
        when {
            firstLoad && h >= 0 -> {
                val i = items.indexOfFirst { it is Item.Msg && it.m.id == h && it.m.mms == adapter.highlightMms }
                if (i >= 0) lm.scrollToPositionWithOffset(i, b.list.height / 3) else b.list.scrollToPosition(items.size - 1)
            }
            atBottom -> b.list.scrollToPosition(items.size - 1)
            items.size > previousCount && firstVisible == 0 -> lm.scrollToPositionWithOffset(items.size - previousCount, 0)
        }
        firstLoad = false
    }

    private fun items(msgs: List<Message>): List<Item> {
        val out = ArrayList<Item>()
        val contacts = app.contacts
        val simLabels = if (sims.size > 1) sims.associate { it.subId to it.short } else emptyMap()
        msgs.forEachIndexed { i, m ->
            val prev = msgs.getOrNull(i - 1)
            val next = msgs.getOrNull(i + 1)
            if (prev == null || !Fmt.isSameDay(prev.date, m.date)) out += Item.Day(Fmt.day(m.date))
            val showSender = group && m.incoming && (prev == null || !prev.incoming || prev.address != m.address || !Fmt.isSameDay(prev.date, m.date))
            val lastOfRun = next == null || next.incoming != m.incoming || next.address != m.address || next.date - m.date > 10 * 60_000L
            out += Item.Msg(m, if (showSender) contacts.name(m.address) else null, lastOfRun, simLabels[m.subId])
        }
        return out
    }

    private fun loadImage(iv: ImageView, uri: Uri) {
        iv.tag = uri
        Media.cached(uri)?.let { iv.setImageBitmap(it); return }
        iv.setImageDrawable(null)
        val ctx = applicationContext
        lifecycleScope.launch {
            val bmp = withContext(Dispatchers.IO) { Media.thumbnail(ctx, uri) }
            if (iv.tag == uri) if (bmp != null) iv.setImageBitmap(bmp) else iv.setImageResource(R.drawable.ic_image)
        }
    }

    private fun openPart(p: Part) {
        val ctx = applicationContext
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { Media.open(ctx, p) }
            if (!ok) snack("Aucune app pour ouvrir ce fichier")
        }
    }

    private fun onMessageClick(m: Message) {
        when {
            m.notDownloaded -> {
                app.scope.launch { MmsReceiver.retry(applicationContext, m.id) }
                snack("Téléchargement du MMS…")
            }
            m.status == Status.FAILED -> retry(m)
        }
    }

    private fun retry(m: Message) {
        val ctx = applicationContext
        val report = prefs.deliveryReports
        val sub = if (m.subId >= 0 && sims.any { it.subId == m.subId }) m.subId else subId
        app.scope.launch {
            if (m.mms) MmsSender.resend(ctx, m.id, sub, report)
            else SmsSender.transmit(ctx, Threads.smsUri(m.id), m.address, m.body, sub, report)
        }
    }

    private fun onMessageLongClick(m: Message) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        if (m.body.isNotBlank()) actions += "Copier le texte" to {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("message", m.body))
            if (Build.VERSION.SDK_INT < 33) snack("Texte copié")
        }
        if (m.body.isNotBlank()) actions += "Transférer" to { startActivity(ComposeActivity.forward(this, m.body)) }
        if (m.status == Status.FAILED) actions += "Renvoyer" to { retry(m) }
        actions += "Détails" to { details(m) }
        actions += "Supprimer" to {
            MaterialAlertDialogBuilder(this).setTitle("Supprimer ce message ?")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Supprimer") { _, _ -> app.scope.launch { Threads.deleteMessage(applicationContext, m) } }
                .show()
        }
        MaterialAlertDialogBuilder(this)
            .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
            .show()
    }

    private fun details(m: Message) {
        val contacts = app.contacts
        val lines = ArrayList<String>()
        lines += "Type : " + if (m.mms) "MMS" else "SMS"
        lines += (if (m.incoming) "De : " else "À : ") +
            (if (m.incoming || !group) contacts.name(m.address) + " (" + Phone.display(m.address) + ")" else addresses.joinToString(", ") { contacts.name(it) })
        lines += (if (m.incoming) "Reçu : " else "Envoyé : ") + Fmt.full(m.date)
        sims.firstOrNull { it.subId == m.subId }?.let { lines += "SIM : ${it.short} · ${it.label}" }
        if (m.mms && m.size > 0) lines += "Taille : " + Fmt.size(m.size)
        when (m.status) {
            Status.DELIVERED -> lines += "État : distribué"
            Status.NOT_DELIVERED -> lines += "État : non distribué"
            Status.FAILED -> lines += "État : échec de l'envoi"
            Status.SENDING -> lines += "État : en cours d'envoi"
            else -> {}
        }
        MaterialAlertDialogBuilder(this).setTitle("Détails").setMessage(lines.joinToString("\n")).setPositiveButton("OK", null).show()
    }

    // ---------------------------------------------------------------- saisie

    private fun attachMenu() {
        val pm = PopupMenu(this, b.attach)
        pm.menuInflater.inflate(R.menu.attach, pm.menu)
        pm.setOnMenuItemClickListener {
            runCatching {
                when (it.itemId) {
                    R.id.gallery -> gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    R.id.camera -> Media.cameraUri(this).also { u -> cameraUri = u; camera.launch(u) }
                    R.id.audio -> audio.launch("audio/*")
                }
            }.onFailure { snack("Aucune app disponible") }
            true
        }
        pm.show()
    }

    private fun add(uri: Uri, mime: String? = null) {
        val ctx = applicationContext
        lifecycleScope.launch {
            val a = withContext(Dispatchers.IO) { runCatching { Attachments.describe(ctx, uri, mime) }.getOrNull() } ?: return@launch
            attachments += a
            renderAttachments()
        }
    }

    private fun renderAttachments() {
        b.attachments.removeAllViews()
        b.attachScroll.visibility = if (attachments.isEmpty()) View.GONE else View.VISIBLE
        for (a in attachments.toList()) {
            val v = ItemAttachmentBinding.inflate(LayoutInflater.from(this), b.attachments, false)
            if (a.isImage) {
                v.thumb.imageTintList = null
                v.thumb.scaleType = ImageView.ScaleType.CENTER_CROP
                loadImage(v.thumb, a.uri)
            } else {
                v.thumb.setImageResource(if (a.isVideo) R.drawable.ic_video else if (a.isAudio) R.drawable.ic_audio else R.drawable.ic_file)
                v.name.visibility = View.VISIBLE
                v.name.text = a.name
            }
            v.remove.setOnClickListener { attachments.remove(a); renderAttachments() }
            b.attachments.addView(v.root)
        }
        updateCounter()
    }

    private fun updateCounter() {
        val text = b.input.text?.toString().orEmpty()
        val mms = attachments.isNotEmpty() || group
        val label = when {
            !prefs.counter || (text.isEmpty() && !mms) -> null
            mms -> "MMS"
            else -> {
                val c = Gsm7.count(if (prefs.simplify) Gsm7.simplify(text) else text)
                when {
                    prefs.mmsAfter > 0 && c.segments > prefs.mmsAfter -> "MMS"
                    c.segments <= 1 -> c.remaining.toString()
                    else -> "${c.remaining}/${c.segments}"
                }
            }
        }
        b.counter.visibility = if (label == null) View.GONE else View.VISIBLE
        b.counter.text = label
    }

    private fun send(at: Long?) {
        val text = b.input.text?.toString().orEmpty()
        val atts = attachments.toList()
        if ((text.isBlank() && atts.isEmpty()) || addresses.isEmpty()) return
        val ctx = applicationContext
        val to = addresses
        val sub = subId
        b.send.isEnabled = false
        lifecycleScope.launch {
            // L'envoi continue même si l'écran est fermé entre-temps.
            val err = app.scope.async {
                if (at == null) Outbox.send(ctx, to, text, atts, sub)
                else { Scheduler.add(ctx, to, text, atts, sub, at); null }
            }.await()
            b.send.isEnabled = true
            if (err != null) { snack(err); return@launch }
            b.input.setText("")
            attachments.clear()
            renderAttachments()
            if (at != null) snack("Envoi programmé " + Fmt.due(at))
        }
    }

    private fun schedule() {
        val text = b.input.text?.toString().orEmpty()
        if (text.isBlank() && attachments.isEmpty()) { snack("Écris d'abord le message à programmer"); return }
        Dialogs.pickDateTime(supportFragmentManager) { send(it) }
    }

    // ---------------------------------------------------------------- menu

    private fun onMenu(id: Int) {
        val ids = listOf(threadId)
        val meta = app.store.meta.value[threadId]
        when (id) {
            R.id.call -> runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + addresses[0]))) }
            R.id.pin -> app.scope.launch { app.store.setPinned(ids, meta?.pinned != true); withContext(Dispatchers.Main) { showHeader() } }
            R.id.archive -> {
                val archive = meta?.archived != true
                app.scope.launch { app.store.setArchived(ids, archive) }
                if (archive) finish() else showHeader()
            }
            R.id.block -> MaterialAlertDialogBuilder(this)
                .setTitle(if (group) "Bloquer les ${addresses.size} participants ?" else "Bloquer ${b.toolbar.title} ?")
                .setMessage("Leurs SMS et MMS ne seront plus reçus. La conversation est archivée.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Bloquer") { _, _ ->
                    val ctx = applicationContext
                    app.scope.launch { addresses.forEach { Blocklist.block(ctx, it) }; app.store.setArchived(ids, true) }
                    finish()
                }
                .show()
            R.id.details -> {
                val contacts = app.contacts
                val labels = addresses.map { contacts.name(it) + "\n" + Phone.display(it) }
                MaterialAlertDialogBuilder(this).setTitle("Participants")
                    .setItems(labels.toTypedArray()) { _, i ->
                        if (Phone.isDialable(addresses[i])) runCatching { startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + addresses[i]))) }
                    }
                    .setPositiveButton("OK", null).show()
            }
            R.id.delete -> MaterialAlertDialogBuilder(this)
                .setTitle("Supprimer la conversation ?")
                .setMessage("Tous ses messages seront effacés du téléphone.")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Supprimer") { _, _ ->
                    val ctx = applicationContext
                    app.scope.launch { Threads.deleteThreads(ctx, ids); app.store.forget(ids); Notifier.cancel(ctx, threadId) }
                    finish()
                }
                .show()
        }
    }

    private fun snack(text: String) = Snackbar.make(b.root, text, Snackbar.LENGTH_LONG).setAnchorView(b.composer).show()

    companion object {
        private const val PAGE = 200
        private const val EXTRA_THREAD = "thread"
        private const val EXTRA_ADDRESSES = "addresses"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_FILES = "files"
        private const val EXTRA_HIGHLIGHT = "highlight"
        private const val EXTRA_HIGHLIGHT_MMS = "highlight_mms"

        fun intent(ctx: Context, threadId: Long, highlight: Long = -1, highlightMms: Boolean = false): Intent =
            Intent(ctx, ThreadActivity::class.java).putExtra(EXTRA_THREAD, threadId)
                .putExtra(EXTRA_HIGHLIGHT, highlight).putExtra(EXTRA_HIGHLIGHT_MMS, highlightMms)

        /** Conversation avec ces destinataires, texte et fichiers déjà prêts (partage, lien sms:). */
        fun forAddresses(ctx: Context, addresses: List<String>, text: String? = null, files: List<Uri> = emptyList()): Intent =
            Intent(ctx, ThreadActivity::class.java).putExtra(EXTRA_ADDRESSES, addresses.toTypedArray())
                .putExtra(EXTRA_TEXT, text).putStringArrayListExtra(EXTRA_FILES, ArrayList(files.map { it.toString() }))
    }
}

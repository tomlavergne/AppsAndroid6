package fr.mail.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.mail.App
import fr.mail.R
import fr.mail.data.Account
import fr.mail.data.Msg
import fr.mail.data.Role
import fr.mail.databinding.ActivityThreadBinding
import fr.mail.databinding.ItemMessageBinding
import fr.mail.mime.Part
import fr.mail.mime.Text
import fr.mail.sync.Ops
import fr.mail.sync.Sync
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File

/** Un fil : ses messages (les non lus et le dernier dépliés), actions, réponses, pièces jointes. */
class ThreadActivity : AppCompatActivity() {
    private lateinit var b: ActivityThreadBinding
    private val app get() = App.instance
    private val db get() = app.db
    private var thread = 0L
    private var folderId = 0L
    /** Ouvert depuis « toutes les boîtes » ou « suivis » : les actions visent tous les dossiers du fil. */
    private var combined = false
    private var msgs: List<Msg> = emptyList()
    private var account: Account? = null
    private val views = LinkedHashMap<Long, ItemMessageBinding>()
    private val expanded = HashSet<Long>()
    private val rendered = HashSet<Long>()
    private val imagesShown = HashSet<Long>()
    private var markedSeen = false
    private var toSave: File? = null

    private val compose = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        ComposeActivity.sentSnackbar(this, b.root, r.data)
    }
    private val saveAs = registerForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = toSave ?: return@registerForActivityResult
        uri ?: return@registerForActivityResult
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = runCatching { contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } } }.isSuccess
            withContext(Dispatchers.Main) { Toast.makeText(this@ThreadActivity, if (ok) "Enregistré" else "Enregistrement impossible", Toast.LENGTH_SHORT).show() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.accent(this)
        super.onCreate(savedInstanceState)
        b = ActivityThreadBinding.inflate(layoutInflater)
        setContentView(b.root)
        Ui.insets(b.root)
        thread = intent.getLongExtra("thread", 0)
        folderId = intent.getLongExtra("folder", 0)
        combined = intent.getBooleanExtra("combined", false)
        b.back.setOnClickListener { finish() }
        b.archive.setOnClickListener { archive() }
        b.delete.setOnClickListener { trash() }
        b.unread.setOnClickListener { markUnread(null) }
        b.more.setOnClickListener { threadMenu(it) }
        b.reply.setOnClickListener { reply(target(), all = false) }
        b.replyAll.setOnClickListener { reply(target(), all = true) }
        b.forward.setOnClickListener { target()?.let { compose.launch(ComposeActivity.forward(this, it.id)) } }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { app.changes.collect { load() } } }
    }

    /** Message visé par les boutons du bas : le dernier qui ne vient pas de moi. */
    private fun target(): Msg? = msgs.lastOrNull { !it.from?.email.equals(account?.email, true) } ?: msgs.lastOrNull()

    private fun hidden(): Set<Long> {
        val f = db.folder(folderId)
        val all = db.allFolders()
        // Corbeille et indésirables ne se mêlent au fil que si on y est.
        return all.filter { (it.role == Role.TRASH || it.role == Role.JUNK) && it.id != folderId && f?.role != it.role }.map { it.id }.toSet()
    }

    private fun load() {
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) {
                val l = db.thread(thread, hidden())
                if (account == null) account = l.firstOrNull()?.let { db.account(it.accountId) }
                l
            }
            if (list.isEmpty()) { finish(); return@launch }
            msgs = list
            b.subject.text = list.last().subject.ifBlank { "(sans objet)" }
            if (expanded.isEmpty()) {
                expanded += list.filter { !it.seen }.map { it.id }
                expanded += list.last().id
            }
            render()
            if (!markedSeen) {
                markedSeen = true
                val unseen = list.filter { !it.seen }
                if (unseen.isNotEmpty()) launch(Dispatchers.IO) { Ops.setSeen(unseen, true) }
            }
        }
    }

    private fun render() {
        // Retirer les messages disparus
        for (id in views.keys.toList()) if (msgs.none { it.id == id }) { b.messages.removeView(views.remove(id)!!.root); rendered.remove(id) }
        msgs.forEachIndexed { i, m ->
            val v = views.getOrPut(m.id) {
                ItemMessageBinding.inflate(LayoutInflater.from(this), b.messages, false).also { b.messages.addView(it.root, i) }
            }
            if (b.messages.indexOfChild(v.root) != i) { b.messages.removeView(v.root); b.messages.addView(v.root, i) }
            bind(v, m)
        }
    }

    private fun bind(v: ItemMessageBinding, m: Msg) {
        val me = account?.email
        val open = m.id in expanded
        val sender = m.from?.let { if (it.email.equals(me, true)) "Moi" else it.display } ?: "(inconnu)"
        v.sender.text = sender
        v.avatar.set(sender, (m.from?.email ?: "").lowercase(), null)
        v.date.text = Fmt.short(m.date)
        val toNames = (m.to + m.cc).joinToString(", ") { if (it.email.equals(me, true)) "moi" else it.display }
        v.line.text = if (open) "à " + toNames.ifBlank { "(destinataires cachés)" } else m.preview.ifBlank { "…" }
        v.star.setIconResource(if (m.flagged) R.drawable.ic_star else R.drawable.ic_star_border)
        v.star.iconTint = android.content.res.ColorStateList.valueOf(
            if (m.flagged) MaterialColors.getColor(v.root, androidx.appcompat.R.attr.colorPrimary) else getColor(fr.suite.core.ui.R.color.on_surface_variant),
        )
        v.star.contentDescription = if (m.flagged) "Ne plus suivre" else "Suivre"
        v.star.setOnClickListener { lifecycleScope.launch(Dispatchers.IO) { Ops.setFlagged(listOf(m), !m.flagged) } }
        v.menu.setOnClickListener { messageMenu(it, m) }
        // Message replié : on le déplie ; déplié : détails des destinataires.
        v.header.setOnClickListener {
            if (m.id !in expanded) expanded += m.id
            else v.details.visibility = if (v.details.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            bind(v, msgs.firstOrNull { it.id == m.id } ?: m)
        }
        v.details.text = buildString {
            append("De : ").append(m.from?.toString() ?: "?")
            if (m.to.isNotEmpty()) append("\nÀ : ").append(m.to.joinToString(", "))
            if (m.cc.isNotEmpty()) append("\nCc : ").append(m.cc.joinToString(", "))
            if (m.replyTo.isNotEmpty() && m.replyTo != listOfNotNull(m.from)) append("\nRépondre à : ").append(m.replyTo.joinToString(", "))
            append("\nDate : ").append(Fmt.long(m.date))
        }
        if (!open) {
            v.details.visibility = View.GONE
            listOf(v.text, v.web, v.images, v.status, v.attachments).forEach { it.visibility = View.GONE }
            return
        }
        if (!m.loaded) {
            v.status.visibility = View.VISIBLE
            v.status.text = "Chargement…"
            lifecycleScope.launch {
                val r = withContext(Dispatchers.IO) { runCatching { Sync.ensureBody(m) } }
                r.onSuccess { loaded -> msgs = msgs.map { if (it.id == loaded.id) loaded else it }; bind(v, loaded) }
                r.onFailure { e ->
                    v.status.text = "Impossible de charger le message : ${Ui.error(e)}. Touche pour réessayer."
                    v.status.setOnClickListener { bind(v, m) }
                }
            }
            return
        }
        v.status.visibility = View.GONE
        if (m.id !in rendered) {
            rendered += m.id
            showBody(v, m)
        }
        attachments(v, m)
    }

    private fun showBody(v: ItemMessageBinding, m: Msg) {
        val htmlFile = db.bodyFile(m.id, true)
        val textFile = db.bodyFile(m.id, false)
        if (htmlFile.exists()) {
            v.text.visibility = View.GONE
            v.web.visibility = View.VISIBLE
            val allowed = app.prefs.imagesAlways || m.id in imagesShown || (m.from?.email?.let { db.imagesAllowed(it) } == true)
            val html = htmlFile.readText()
            val remote = Regex("(?i)(src|background)\\s*=\\s*[\"']?\\s*https?:").containsMatchIn(html) || Regex("(?i)url\\(\\s*['\"]?https?:").containsMatchIn(html)
            v.images.visibility = if (!allowed && remote) View.VISIBLE else View.GONE
            v.showImages.setOnClickListener { askImages(v, m) }
            web(v, m, html, allowed)
        } else {
            v.web.visibility = View.GONE
            v.images.visibility = View.GONE
            v.text.visibility = View.VISIBLE
            v.text.text = if (textFile.exists()) textFile.readText().trimEnd() else m.preview
        }
    }

    private fun askImages(v: ItemMessageBinding, m: Msg) {
        val from = m.from?.email
        val options = listOfNotNull("Pour ce message", from?.let { "Toujours pour $it" })
        MaterialAlertDialogBuilder(this).setTitle("Afficher les images")
            .setItems(options.toTypedArray()) { _, i ->
                imagesShown += m.id
                if (i == 1 && from != null) lifecycleScope.launch(Dispatchers.IO) { db.allowImages(from) }
                rendered -= m.id
                v.web.removeAllViews()
                bind(v, m)
            }.show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun web(v: ItemMessageBinding, m: Msg, html: String, images: Boolean) {
        v.web.removeAllViews()
        val w = WebView(this)
        w.setBackgroundResource(R.drawable.paper)
        w.settings.apply {
            javaScriptEnabled = false
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = !images
            blockNetworkImage = !images
            loadsImagesAutomatically = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            textZoom = 100
        }
        w.isVerticalScrollBarEnabled = false
        w.webViewClient = object : WebViewClient() {
            @Deprecated("Toujours appelée sur Android 6")
            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean { openLink(url); return true }

            @Deprecated("Toujours appelée sur Android 6")
            override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? {
                if (url.startsWith("cid:", true)) {
                    val cid = Uri.decode(url.substring(4)).trim('<', '>')
                    val p = m.parts.firstOrNull { it.cid.equals(cid, true) } ?: return empty()
                    val f = runCatching { runBlocking { Sync.part(m, p) } }.getOrNull() ?: return empty()
                    return WebResourceResponse(p.type, null, f.inputStream())
                }
                if (!images && (url.startsWith("http:", true) || url.startsWith("https:", true))) return empty()
                if (url.startsWith("file:", true) || url.startsWith("content:", true)) return empty()
                return null
            }
        }
        val page = """<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
            <meta http-equiv="Content-Security-Policy" content="script-src 'none'; object-src 'none'">
            <style>html,body{background:#fff;color:#1b1b1f;margin:0;padding:6px 8px;font-family:sans-serif;font-size:15px;line-height:1.4;overflow-wrap:break-word;word-wrap:break-word}
            img{max-width:100%;height:auto}table{max-width:100%!important}pre{white-space:pre-wrap}blockquote{margin-left:8px;padding-left:8px;border-left:2px solid #ccc}</style></head><body>$html</body></html>"""
        w.loadDataWithBaseURL("https://message.invalid/", page, "text/html", "utf-8", null)
        v.web.addView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun empty() = WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))

    private fun openLink(url: String) {
        if (url.startsWith("mailto:", true)) { compose.launch(ComposeActivity.mailto(this, url)); return }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Aucune app ne sait ouvrir ce lien", Toast.LENGTH_SHORT).show()
        }
    }

    private fun attachments(v: ItemMessageBinding, m: Msg) {
        val list = m.attachments
        v.attachments.removeAllViews()
        v.attachments.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        val dp = resources.displayMetrics.density
        for (p in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.card)
                setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (10 * dp).toInt())
            }
            row.addView(ImageView(this).apply {
                setImageResource(if (p.isImage) R.drawable.ic_image else R.drawable.ic_file)
                imageTintList = android.content.res.ColorStateList.valueOf(getColor(fr.suite.core.ui.R.color.on_surface_variant))
            }, LinearLayout.LayoutParams((24 * dp).toInt(), (24 * dp).toInt()))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((12 * dp).toInt(), 0, 0, 0) }
            texts.addView(TextView(this).apply { text = p.name ?: Sync.defaultName(p); setTextAppearance(R.style.L_Primary); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
            val size = if (p.encoding == "base64") p.size * 3 / 4 else p.size
            texts.addView(TextView(this).apply { text = Fmt.size(size); setTextAppearance(R.style.L_Small) })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.setOnClickListener { attachment(m, p, 0) }
            row.setOnLongClickListener {
                MaterialAlertDialogBuilder(this).setTitle(p.name ?: Sync.defaultName(p))
                    .setItems(arrayOf("Ouvrir", "Enregistrer dans…", "Partager")) { _, i -> attachment(m, p, i) }.show()
                true
            }
            v.attachments.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (6 * dp).toInt() })
        }
    }

    /** 0 : ouvrir, 1 : enregistrer, 2 : partager. */
    private fun attachment(m: Msg, p: Part, action: Int) {
        val toast = Toast.makeText(this, "Téléchargement…", Toast.LENGTH_SHORT)
        toast.show()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Sync.part(m, p) } }
            toast.cancel()
            val f = r.getOrElse { Toast.makeText(this@ThreadActivity, Ui.error(it), Toast.LENGTH_LONG).show(); return@launch }
            val type = typeOf(p, f)
            when (action) {
                1 -> { toSave = f; saveAs.launch(f.name) }
                else -> {
                    val uri = FileProvider.getUriForFile(this@ThreadActivity, "$packageName.files", f)
                    val i = if (action == 0) Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
                    else Intent.createChooser(Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri), null)
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    try { startActivity(i) } catch (_: ActivityNotFoundException) {
                        Toast.makeText(this@ThreadActivity, "Aucune app ne sait ouvrir ce fichier. Garde-le avec « Enregistrer dans… » (appui long).", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun typeOf(p: Part, f: File): String {
        if (p.type != "application/octet-stream") return p.type
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: p.type
    }

    private fun messageMenu(anchor: View, m: Msg) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "Répondre")
        pm.menu.add(0, 2, 0, "Répondre à tous")
        pm.menu.add(0, 3, 0, "Transférer")
        pm.menu.add(0, 4, 0, "Marquer non lu à partir d'ici")
        if (unsubscribe(m) != null) pm.menu.add(0, 5, 0, "Se désabonner")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> reply(m, false)
                2 -> reply(m, true)
                3 -> compose.launch(ComposeActivity.forward(this, m.id))
                4 -> markUnread(m)
                5 -> unsubscribe(m)?.let { u -> confirmUnsubscribe(u) }
            }
            true
        }
        pm.show()
    }

    /** Lien de désabonnement (List-Unsubscribe) : page web de préférence, sinon e-mail. */
    private fun unsubscribe(m: Msg): String? {
        val links = Regex("<([^>]+)>").findAll(m.unsubscribe ?: return null).map { it.groupValues[1].trim() }.toList()
        return links.firstOrNull { it.startsWith("https:", true) } ?: links.firstOrNull { it.startsWith("mailto:", true) } ?: links.firstOrNull { it.startsWith("http:", true) }
    }

    private fun confirmUnsubscribe(u: String) {
        MaterialAlertDialogBuilder(this).setTitle("Se désabonner ?")
            .setMessage(if (u.startsWith("mailto:", true)) "Un message de désabonnement sera préparé ; il ne reste qu'à l'envoyer." else "La page de désabonnement de l'expéditeur va s'ouvrir.")
            .setPositiveButton("Continuer") { _, _ -> openLink(u) }
            .setNegativeButton("Annuler", null).show()
    }

    private fun reply(m: Msg?, all: Boolean) { m ?: return; compose.launch(ComposeActivity.reply(this, m.id, all)) }

    /** Messages visés par les actions du fil. */
    private fun actionable(): List<Msg> {
        if (combined) return msgs
        val inFolder = msgs.filter { it.folderId == folderId }
        return inFolder.ifEmpty { msgs }
    }

    private fun markUnread(from: Msg?) {
        val list = if (from == null) actionable() else msgs.filter { it.date >= from.date }
        lifecycleScope.launch(Dispatchers.IO) { Ops.setSeen(list, false) }
        finish()
    }

    private fun archive() {
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val list = actionable()
                val dest = Ops.archiveFolder(list.firstOrNull()?.accountId ?: return@withContext false) ?: return@withContext false
                app.lastUndo = Triple("Archivé", Ops.move(list, dest), System.currentTimeMillis())
                true
            }
            if (ok) finish() else Toast.makeText(this@ThreadActivity, "Ce compte n'a pas de dossier Archives", Toast.LENGTH_SHORT).show()
        }
    }

    private fun trash() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { app.lastUndo = Triple("Supprimé", Ops.trash(actionable()), System.currentTimeMillis()) }
            finish()
        }
    }

    private fun threadMenu(anchor: View) {
        val pm = PopupMenu(this, anchor)
        val flagged = msgs.any { it.flagged }
        pm.menu.add(0, 1, 0, if (flagged) "Ne plus suivre" else "Suivre")
        pm.menu.add(0, 2, 0, "Déplacer…")
        pm.menu.add(0, 3, 0, "Indésirable")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> lifecycleScope.launch(Dispatchers.IO) { if (flagged) Ops.setFlagged(msgs, false) else msgs.lastOrNull()?.let { m -> Ops.setFlagged(listOf(m), true) } }
                2 -> move()
                3 -> lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        val list = actionable()
                        val junk = db.folderByRole(list.firstOrNull()?.accountId ?: return@withContext false, Role.JUNK) ?: return@withContext false
                        app.lastUndo = Triple("Déplacé dans Indésirables", Ops.move(list, junk), System.currentTimeMillis())
                        true
                    }
                    if (ok) finish() else Toast.makeText(this@ThreadActivity, "Pas de dossier Indésirables", Toast.LENGTH_SHORT).show()
                }
            }
            true
        }
        pm.show()
    }

    private fun move() {
        lifecycleScope.launch {
            val list = actionable()
            val acc = list.firstOrNull()?.accountId ?: return@launch
            val targets = withContext(Dispatchers.IO) { db.folders(acc) }.filter { f -> list.any { it.folderId != f.id } }
            MaterialAlertDialogBuilder(this@ThreadActivity).setTitle("Déplacer vers")
                .setItems(targets.map { if (it.role == Role.OTHER) it.name else it.label }.toTypedArray()) { _, i ->
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) { app.lastUndo = Triple("Déplacé vers « ${targets[i].label} »", Ops.move(list, targets[i]), System.currentTimeMillis()) }
                        finish()
                    }
                }.show()
        }
    }

    companion object {
        fun intent(ctx: Context, thread: Long, folderId: Long, combined: Boolean = false) =
            Intent(ctx, ThreadActivity::class.java).putExtra("thread", thread).putExtra("folder", folderId).putExtra("combined", combined)
    }
}

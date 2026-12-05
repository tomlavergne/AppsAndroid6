package fr.mail.ui

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MultiAutoCompleteTextView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.mail.App
import fr.mail.R
import fr.mail.data.Account
import fr.mail.data.Draft
import fr.mail.data.DraftFile
import fr.mail.data.Msg
import fr.mail.databinding.ActivityComposeBinding
import fr.mail.mime.Address
import fr.mail.mime.Mime
import fr.mail.mime.Text
import fr.mail.sync.Ops
import fr.mail.sync.Sync
import fr.mail.sync.Work
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

/**
 * Rédaction : nouveau message, réponse, transfert, brouillon, lien mailto: ou partage d'une autre app.
 * Le brouillon est gardé sur le téléphone à chaque pause, et copié sur le serveur en sortant.
 */
class ComposeActivity : AppCompatActivity() {
    private lateinit var b: ActivityComposeBinding
    private val app get() = App.instance
    private val db get() = app.db
    private var accounts: List<Account> = emptyList()
    private var draft = Draft(accountId = 0)
    private var ready = false
    private var done = false

    private val pick = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) addFiles(uris) }
    private val contactsPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.accent(this)
        super.onCreate(savedInstanceState)
        b = ActivityComposeBinding.inflate(layoutInflater)
        setContentView(b.root)
        Ui.insets(b.root)
        b.back.setOnClickListener { close() }
        b.send.setOnClickListener { send(null) }
        b.later.setOnClickListener { later() }
        b.attach.setOnClickListener { pick.launch(arrayOf("*/*")) }
        b.more.setOnClickListener { more(it) }
        b.ccToggle.setOnClickListener { b.ccRows.visibility = if (b.ccRows.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        b.fromRow.setOnClickListener { chooseFrom() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() = close() })
        val known = lazy { db.knownAddresses() }
        for (f in listOf(b.to, b.cc, b.bcc)) {
            f.setAdapter(Recipients(this) { known.value })
            f.setTokenizer(MultiAutoCompleteTextView.CommaTokenizer())
            f.setOnFocusChangeListener { _, has -> if (has) askContacts() }
        }
        val draftId = savedInstanceState?.getLong("draft") ?: 0
        lifecycleScope.launch { init(draftId) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (ready) { saveLocal(); outState.putLong("draft", draft.id) }
    }

    override fun onPause() {
        super.onPause()
        if (ready && !done) saveLocal()
    }

    private fun askContacts() {
        if (app.prefs.askedContacts || checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) return
        app.prefs.askedContacts = true
        contactsPerm.launch(Manifest.permission.READ_CONTACTS)
    }

    // ——— Préparation ———

    private suspend fun init(savedDraft: Long) {
        accounts = withContext(Dispatchers.IO) { db.accounts() }
        if (accounts.isEmpty()) {
            Toast.makeText(this, "Ajoute d'abord un compte de messagerie", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, AccountActivity::class.java)); finish(); return
        }
        val i = intent
        val d: Draft = withContext(Dispatchers.IO) {
            val fallback = i.getLongExtra("account", 0).takeIf { id -> accounts.any { it.id == id } } ?: accounts[0].id
            when {
                savedDraft > 0 -> db.draft(savedDraft)
                i.getLongExtra("draft", 0) > 0 -> db.draft(i.getLongExtra("draft", 0))
                i.getLongExtra("serverDraft", 0) > 0 -> fromServer(i.getLongExtra("serverDraft", 0))
                i.getLongExtra("reply", 0) > 0 -> reply(i.getLongExtra("reply", 0), i.getBooleanExtra("all", false))
                i.getLongExtra("forward", 0) > 0 -> forward(i.getLongExtra("forward", 0))
                else -> external(i, fallback)
            } ?: Draft(accountId = fallback)
        }
        // Un brouillon de la boîte d'envoi qu'on modifie n'est plus envoyé.
        withContext(Dispatchers.IO) { db.outboxForDraft(d.id)?.let { Work.cancelSend(it.id); db.unqueue(it.id) } }
        draft = d
        b.to.setText(d.to); b.cc.setText(d.cc); b.bcc.setText(d.bcc)
        b.subject.setText(d.subject); b.body.setText(d.body)
        if (d.cc.isNotBlank() || d.bcc.isNotBlank()) b.ccRows.visibility = View.VISIBLE
        b.title.text = when {
            i.getLongExtra("reply", 0) > 0 -> "Répondre"
            i.getLongExtra("forward", 0) > 0 -> "Transférer"
            d.id > 0 -> "Brouillon"
            else -> "Nouveau message"
        }
        showFrom()
        showFiles()
        ready = true
        when {
            d.to.isBlank() -> b.to.requestFocus()
            d.inReplyTo != null || i.getLongExtra("forward", 0) > 0 -> { b.body.requestFocus(); b.body.setSelection(0) }
            else -> b.body.requestFocus()
        }
        if (i.getLongExtra("forward", 0) > 0) forwardFiles(i.getLongExtra("forward", 0))
    }

    private suspend fun original(id: Long): Pair<Msg, String>? {
        val m = db.message(id) ?: return null
        val loaded = runCatching { Sync.ensureBody(m) }.getOrDefault(m)
        val txt = db.bodyFile(m.id, false).takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }
            ?: db.bodyFile(m.id, true).takeIf { it.exists() }?.readText()?.let { Text.htmlToText(it) }
            ?: loaded.preview
        return loaded to txt.trimEnd()
    }

    private suspend fun reply(id: Long, all: Boolean): Draft? {
        val (m, text) = original(id) ?: return null
        val me = db.account(m.accountId)?.email.orEmpty()
        val fromMe = m.from?.email.equals(me, true)
        val to = when {
            fromMe -> m.to
            m.replyTo.isNotEmpty() -> m.replyTo
            else -> listOfNotNull(m.from)
        }
        val cc = if (all) (m.to + m.cc).filter { a -> !a.email.equals(me, true) && to.none { it.email.equals(a.email, true) } }.distinctBy { it.email.lowercase() } else emptyList()
        val who = m.from?.let { if (it.name.isNotBlank()) "${it.name} <${it.email}>" else it.email } ?: "?"
        return Draft(
            accountId = m.accountId,
            to = to.joinToString(", ") { field(it) },
            cc = cc.joinToString(", ") { field(it) },
            subject = Text.replySubject(m.subject),
            body = "\n\nLe ${Fmt.quote(m.date)}, $who a écrit :\n" + Text.quote(text),
            inReplyTo = m.messageId.ifEmpty { null },
            references = m.references + listOfNotNull(m.messageId.ifEmpty { null }),
            replyMsg = m.id,
        )
    }

    private suspend fun forward(id: Long): Draft? {
        val (m, text) = original(id) ?: return null
        val head = buildString {
            append("\n\n---------- Message transféré ----------\n")
            append("De : ").append(m.from?.toString() ?: "?").append('\n')
            append("Date : ").append(Fmt.long(m.date)).append('\n')
            append("Objet : ").append(m.subject).append('\n')
            if (m.to.isNotEmpty()) append("À : ").append(m.to.joinToString(", ")).append('\n')
            append('\n')
        }
        return Draft(accountId = m.accountId, subject = Text.forwardSubject(m.subject), body = head + text)
    }

    /** Pièces jointes du message transféré, téléchargées puis jointes. */
    private fun forwardFiles(id: Long) {
        lifecycleScope.launch {
            val m = withContext(Dispatchers.IO) { db.message(id) } ?: return@launch
            val parts = m.attachments
            if (parts.isEmpty()) return@launch
            b.status.visibility = View.VISIBLE
            b.status.text = "Ajout des pièces jointes du message…"
            saveLocal()
            val added = ArrayList<DraftFile>()
            var failed = 0
            withContext(Dispatchers.IO) {
                for (p in parts) {
                    runCatching {
                        val src = Sync.part(m, p)
                        val dest = File(dir(), src.name)
                        src.copyTo(dest, overwrite = true)
                        added += DraftFile(src.name, p.type, dest.path, dest.length())
                    }.onFailure { failed++ }
                }
            }
            draft = draft.copy(files = draft.files + added)
            showFiles()
            b.status.text = if (failed > 0) "$failed pièce(s) jointe(s) n'ont pas pu être récupérées" else ""
            b.status.visibility = if (failed > 0) View.VISIBLE else View.GONE
            saveLocal()
        }
    }

    private suspend fun fromServer(msgId: Long): Draft? {
        val m = db.message(msgId) ?: return null
        db.draftForServer(m.folderId, m.uid)?.let { return it }
        val (loaded, text) = original(msgId) ?: return null
        val d = Draft(
            accountId = loaded.accountId,
            to = loaded.to.joinToString(", ") { field(it) }, cc = loaded.cc.joinToString(", ") { field(it) },
            subject = loaded.subject, body = text, inReplyTo = loaded.inReplyTo, references = loaded.references,
            serverFolder = loaded.folderId, serverUid = loaded.uid, uploaded = true,
        )
        val id = db.saveDraft(d)
        var out = d.copy(id = id)
        // Pièces jointes du brouillon
        val files = ArrayList<DraftFile>()
        for (p in loaded.attachments) runCatching {
            val src = Sync.part(loaded, p)
            val dest = File(File(filesDir, "drafts/$id").apply { mkdirs() }, src.name)
            src.copyTo(dest, overwrite = true)
            files += DraftFile(src.name, p.type, dest.path, dest.length())
        }
        if (files.isNotEmpty()) { out = out.copy(files = files); db.saveDraft(out) }
        return out
    }

    /** mailto:, partage (texte, fichiers) depuis une autre app. */
    private fun external(i: Intent, account: Long): Draft? {
        var d = Draft(accountId = account)
        val data = i.data
        if (data != null && data.scheme.equals("mailto", true)) {
            val m = Text.mailto(data.toString())
            d = d.copy(to = m.to.joinToString(", "), cc = m.cc.joinToString(", "), bcc = m.bcc.joinToString(", "), subject = m.subject, body = m.body)
        }
        i.getStringArrayExtra(Intent.EXTRA_EMAIL)?.let { d = d.copy(to = (listOf(d.to) + it).filter { s -> s.isNotBlank() }.joinToString(", ")) }
        i.getStringArrayExtra(Intent.EXTRA_CC)?.let { d = d.copy(cc = it.joinToString(", ")) }
        i.getStringArrayExtra(Intent.EXTRA_BCC)?.let { d = d.copy(bcc = it.joinToString(", ")) }
        i.getStringExtra(Intent.EXTRA_SUBJECT)?.let { d = d.copy(subject = it) }
        i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.let { if (d.body.isBlank()) d = d.copy(body = it) }
        val streams = ArrayList<Uri>()
        if (i.action == Intent.ACTION_SEND) streamExtra(i)?.let { streams += it }
        if (i.action == Intent.ACTION_SEND_MULTIPLE) streamsExtra(i)?.let { streams += it }
        if (streams.isNotEmpty()) {
            val id = db.saveDraft(d)
            d = d.copy(id = id)
            draft = d
            val files = streams.mapNotNull { copy(it) }
            d = d.copy(files = files)
            db.saveDraft(d)
        }
        return d
    }

    @Suppress("DEPRECATION")
    private fun streamExtra(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streamsExtra(i: Intent): List<Uri>? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)

    // ——— Expéditeur ———

    private fun showFrom() {
        val a = accounts.firstOrNull { it.id == draft.accountId } ?: accounts[0]
        b.from.text = if (a.name.isNotBlank()) "${a.name} <${a.email}>" else a.email
        b.fromRow.isClickable = accounts.size > 1
    }

    private fun chooseFrom() {
        if (accounts.size < 2) return
        MaterialAlertDialogBuilder(this).setTitle("Envoyer depuis")
            .setItems(accounts.map { it.email }.toTypedArray()) { _, i -> draft = draft.copy(accountId = accounts[i].id); showFrom() }.show()
    }

    // ——— Pièces jointes ———

    private fun dir(): File {
        if (draft.id == 0L) saveLocal()
        return File(filesDir, "drafts/${draft.id}").apply { mkdirs() }
    }

    private fun copy(uri: Uri): DraftFile? = runCatching {
        var name = "piece-jointe"
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0)?.let { name = it } }
        name = Sync.safeName(name)
        val d = File(filesDir, "drafts/${draft.id}").apply { mkdirs() }
        var dest = File(d, name)
        var n = 2
        while (dest.exists()) { dest = File(d, name.substringBeforeLast('.') + " ($n)" + (if (name.contains('.')) "." + name.substringAfterLast('.') else "")); n++ }
        contentResolver.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it) } }
        DraftFile(dest.name, contentResolver.getType(uri) ?: "application/octet-stream", dest.path, dest.length())
    }.getOrNull()

    private fun addFiles(uris: List<Uri>) {
        dir()
        lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) { uris.mapNotNull { copy(it) } }
            if (files.size < uris.size) Toast.makeText(this@ComposeActivity, "Certains fichiers n'ont pas pu être joints", Toast.LENGTH_SHORT).show()
            draft = draft.copy(files = draft.files + files)
            showFiles()
            saveLocal()
        }
    }

    private fun showFiles() {
        b.files.removeAllViews()
        b.files.visibility = if (draft.files.isEmpty()) View.GONE else View.VISIBLE
        val dp = resources.displayMetrics.density
        for (f in draft.files) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.card)
                setPadding((12 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            }
            row.addView(ImageView(this).apply {
                setImageResource(if (f.type.startsWith("image/")) R.drawable.ic_image else R.drawable.ic_file)
                imageTintList = android.content.res.ColorStateList.valueOf(getColor(fr.suite.core.ui.R.color.on_surface_variant))
            }, LinearLayout.LayoutParams((20 * dp).toInt(), (20 * dp).toInt()))
            row.addView(TextView(this).apply {
                text = "${f.name}  ·  ${Fmt.size(f.size)}"
                setTextAppearance(R.style.L_Secondary)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                setPadding((12 * dp).toInt(), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(com.google.android.material.button.MaterialButton(this, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
                setIconResource(R.drawable.ic_close)
                contentDescription = "Retirer ${f.name}"
                setOnClickListener {
                    File(f.path).delete()
                    draft = draft.copy(files = draft.files - f)
                    showFiles()
                    saveLocal()
                }
            })
            b.files.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (8 * dp).toInt() })
        }
    }

    // ——— Enregistrement ———

    private fun current() = draft.copy(
        to = b.to.text.toString().trim().trimEnd(','), cc = b.cc.text.toString().trim().trimEnd(','), bcc = b.bcc.text.toString().trim().trimEnd(','),
        subject = b.subject.text.toString(), body = b.body.text.toString(),
    )

    private fun empty(d: Draft) = d.to.isBlank() && d.cc.isBlank() && d.bcc.isBlank() && d.subject.isBlank() && d.body.isBlank() && d.files.isEmpty()

    /** Garde le brouillon sur le téléphone (rapide, fil principal : petite écriture SQLite). */
    private fun saveLocal() {
        val d = current()
        if (d.id == 0L && empty(d)) return
        val changed = d != draft || d.id == 0L
        val saved = d.copy(uploaded = if (changed) false else d.uploaded)
        draft = saved.copy(id = db.saveDraft(saved))
    }

    /** Fermer : brouillon gardé (et copié sur le serveur), ou jeté s'il est vide. */
    private fun close() {
        if (!ready) { finish(); return }
        saveLocal()
        val d = draft
        done = true
        if (d.id > 0) {
            if (empty(d) && d.serverUid == 0L) db.deleteDraft(d.id)
            else if (!d.uploaded) { Ops.saveDraft(d.id, d.accountId); Toast.makeText(this, "Brouillon enregistré", Toast.LENGTH_SHORT).show() }
        }
        finish()
    }

    private fun discard() {
        done = true
        val d = draft
        if (d.id > 0) {
            Ops.deleteServerDraft(d.accountId, d.serverFolder, d.serverUid)
            db.deleteDraft(d.id)
        }
        app.touch()
        finish()
    }

    private fun more(anchor: View) {
        val pm = PopupMenu(this, anchor)
        pm.menu.add(0, 1, 0, "Supprimer le brouillon")
        pm.setOnMenuItemClickListener {
            MaterialAlertDialogBuilder(this).setTitle("Supprimer ce brouillon ?")
                .setPositiveButton("Supprimer") { _, _ -> discard() }
                .setNegativeButton("Annuler", null).show()
            true
        }
        pm.show()
    }

    // ——— Envoi ———

    /** Adresses d'un champ ; la première mal écrite est renvoyée à part. */
    private fun parse(s: String): Pair<List<Address>, String?> {
        val list = Mime.addresses(s)
        // Morceaux sans @ (« Marie » tapé sans choisir de suggestion)
        val bad = s.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() && !it.contains('@') }.firstOrNull()
            ?: list.firstOrNull { !Text.isEmail(it.email) }?.email
        return list to bad
    }

    private fun send(at: Long?) {
        val d = current()
        val fields = listOf(d.to, d.cc, d.bcc).map { parse(it) }
        fields.firstNotNullOfOrNull { it.second }?.let { bad ->
            Snackbar.make(b.root, "Adresse incorrecte : $bad", Snackbar.LENGTH_LONG).show(); return
        }
        if (fields.all { it.first.isEmpty() }) { Snackbar.make(b.root, "Ajoute au moins un destinataire", Snackbar.LENGTH_SHORT).show(); b.to.requestFocus(); return }
        val total = d.files.sumOf { it.size }
        val checks = ArrayList<String>()
        if (d.subject.isBlank()) checks += "Le message n'a pas d'objet."
        if (total > 20L * 1024 * 1024) checks += "Les pièces jointes font ${Fmt.size(total)} : beaucoup de serveurs refusent les messages de plus de 20 Mo."
        if (Regex("(?i)\\b(pi[eè]ce[s]? jointe[s]?|ci-joint|en pj|attached)\\b").containsMatchIn(d.body.substringBefore("\n> ").substringBefore("---------- Message transféré")) && d.files.isEmpty())
            checks += "Le message parle d'une pièce jointe, mais aucune n'est jointe."
        if (checks.isNotEmpty()) {
            MaterialAlertDialogBuilder(this).setTitle("Envoyer quand même ?").setMessage(checks.joinToString("\n\n"))
                .setPositiveButton("Envoyer") { _, _ -> queue(at) }
                .setNegativeButton("Revenir", null).show()
            return
        }
        queue(at)
    }

    private fun queue(at: Long?) {
        saveLocal()
        val d = draft
        done = true
        val delay = app.prefs.undoDelay * 1000L
        val sendAt = at ?: (System.currentTimeMillis() + delay)
        val id = db.queue(d.id, d.accountId, sendAt)
        Work.send(id, sendAt)
        app.touch()
        val data = Intent().putExtra("outbox", id).putExtra("draft", d.id).putExtra("at", sendAt).putExtra("scheduled", at != null)
        if (callingActivity != null) setResult(Activity.RESULT_OK, data)
        else Toast.makeText(this, if (at != null) "Envoi prévu ${Fmt.quote(at)}" else "Message envoyé", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun later() {
        val c = Calendar.getInstance()
        fun at(daysAhead: Int, hour: Int) = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, daysAhead); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val monday = (Calendar.MONDAY - c.get(Calendar.DAY_OF_WEEK) + 7) % 7
        val options = listOf(
            "Demain matin (8:00)" to at(1, 8),
            "Demain après-midi (14:00)" to at(1, 14),
            "Lundi matin (8:00)" to at(if (monday == 0) 7 else monday, 8),
        )
        MaterialAlertDialogBuilder(this).setTitle("Envoyer plus tard")
            .setItems((options.map { it.first } + "Choisir la date et l'heure…").toTypedArray()) { _, i ->
                if (i < options.size) send(options[i].second) else pickDate()
            }.show()
    }

    private fun pickDate() {
        val c = Calendar.getInstance()
        DatePickerDialog(this, { _, y, m, d ->
            TimePickerDialog(this, { _, h, min ->
                val t = Calendar.getInstance().apply { set(y, m, d, h, min, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
                if (t <= System.currentTimeMillis()) Snackbar.make(b.root, "Choisis un moment à venir", Snackbar.LENGTH_SHORT).show() else send(t)
            }, 8, 0, true).show()
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).apply { datePicker.minDate = System.currentTimeMillis() - 1000 }.show()
    }

    companion object {
        fun new(ctx: Context, accountId: Long) = Intent(ctx, ComposeActivity::class.java).putExtra("account", accountId)
        fun draft(ctx: Context, id: Long) = Intent(ctx, ComposeActivity::class.java).putExtra("draft", id)
        fun fromServerDraft(ctx: Context, msgId: Long) = Intent(ctx, ComposeActivity::class.java).putExtra("serverDraft", msgId)
        fun reply(ctx: Context, msgId: Long, all: Boolean) = Intent(ctx, ComposeActivity::class.java).putExtra("reply", msgId).putExtra("all", all)
        fun forward(ctx: Context, msgId: Long) = Intent(ctx, ComposeActivity::class.java).putExtra("forward", msgId)
        fun mailto(ctx: Context, url: String) = Intent(ctx, ComposeActivity::class.java).setAction(Intent.ACTION_SENDTO).setData(Uri.parse(url))

        /** Après « Envoyer » : « Annuler » pendant le délai (ou jusqu'à l'heure prévue). */
        fun sentSnackbar(a: AppCompatActivity, root: View, data: Intent?) {
            data ?: return
            val id = data.getLongExtra("outbox", 0)
            if (id == 0L) return
            val draftId = data.getLongExtra("draft", 0)
            val at = data.getLongExtra("at", 0)
            val scheduled = data.getBooleanExtra("scheduled", false)
            val text = when {
                scheduled -> "Envoi prévu ${Fmt.quote(at)}"
                at > System.currentTimeMillis() -> "Envoi du message…"
                else -> "Message envoyé"
            }
            val bar = Snackbar.make(root, text, if (scheduled) Snackbar.LENGTH_LONG else ((at - System.currentTimeMillis()).toInt().coerceIn(2000, 30_000)))
            if (scheduled || at > System.currentTimeMillis()) bar.setAction("Annuler") {
                a.lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        val o = App.instance.db.outboxItem(id) ?: return@withContext false
                        if (o.state == fr.mail.data.OutState.SENDING) return@withContext false
                        Work.cancelSend(id); App.instance.db.unqueue(id); true
                    }
                    if (ok) a.startActivity(draft(a, draftId)) else Toast.makeText(a, "Trop tard : le message est parti", Toast.LENGTH_SHORT).show()
                    App.instance.touch()
                }
            }
            bar.show()
        }
    }
}

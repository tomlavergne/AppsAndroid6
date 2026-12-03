package fr.contacts.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.PopupMenu
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.contacts.App
import fr.contacts.R
import fr.contacts.data.Accounts
import fr.contacts.data.Birthdays
import fr.contacts.data.Blocker
import fr.contacts.data.CallHistory
import fr.contacts.data.Detail
import fr.contacts.data.Phone
import fr.contacts.data.Repo
import fr.contacts.data.Types
import fr.contacts.databinding.ActivityDetailBinding
import fr.contacts.databinding.ItemHeaderBinding
import fr.contacts.databinding.ItemRowBinding
import fr.suite.core.ui.Accent
import fr.suite.core.ui.R as CoreR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

/** Fiche d'un contact : actions, coordonnées, dates, groupes, appels récents. */
class DetailActivity : AppCompatActivity() {
    private lateinit var b: ActivityDetailBinding
    private val app get() = App.instance
    private var contactId = -1L
    private var detail: Detail? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(b.root)
        insets(b.root)
        b.back.setOnClickListener { finish() }
        b.edit.setOnClickListener { edit() }
        b.star.setOnClickListener { toggleStar() }
        b.more.setOnClickListener { more(it) }
        lifecycleScope.launch {
            contactId = intent.getLongExtra(EXTRA_ID, -1).takeIf { it >= 0 }
                ?: intent.data?.let { uri -> withContext(Dispatchers.IO) { Repo.resolve(applicationContext, uri) } } ?: -1
            if (contactId < 0) { Actions.toast(this@DetailActivity, "Contact introuvable"); finish(); return@launch }
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest { load() }
            }
        }
    }

    private suspend fun load() {
        val ctx = applicationContext
        val (d, calls, photo) = withContext(Dispatchers.IO) {
            val d = runCatching { Repo.detail(ctx, contactId) }.getOrNull()
            Triple(d, d?.let { CallHistory.of(ctx, it.numbers) }.orEmpty(), app.photo(d?.photoUri))
        }
        if (d == null) { finish(); return }
        detail = d
        b.avatar.set(d.name, d.lookupKey.ifEmpty { d.name }, photo)
        b.name.text = d.name
        val sub = listOf(listOf(d.card.title, d.card.company).filter { it.isNotBlank() }.joinToString(" · "),
            d.card.nickname.takeIf { it.isNotBlank() }?.let { "« $it »" }.orEmpty()).filter { it.isNotBlank() }
        b.subtitle.text = sub.joinToString("\n")
        b.subtitle.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
        val simOnly = d.edit == null
        b.star.visibility = if (simOnly) View.GONE else View.VISIBLE
        b.star.setIconResource(if (d.starred) R.drawable.ic_star else R.drawable.ic_star_border)
        b.star.contentDescription = if (d.starred) "Retirer des favoris" else "Ajouter aux favoris"
        b.edit.contentDescription = if (simOnly) "Copier dans le téléphone" else "Modifier"
        actions(d)
        sections(d, calls)
    }

    // --- Actions du haut ---

    private fun actions(d: Detail) {
        b.actions.removeAllViews()
        val numbers = d.numbers
        if (numbers.isNotEmpty()) {
            action(R.drawable.ic_call, "Appeler") { choose(numbers, "Appeler") { Actions.call(this, it) } }
            action(R.drawable.ic_chat, "Message") { choose(numbers, "Message") { Actions.sms(this, listOf(it)) } }
        }
        action(R.drawable.ic_share, "Partager") { share(d) }
    }

    private fun action(icon: Int, label: String, onClick: () -> Unit) {
        val btn = layoutInflater.inflate(R.layout.item_action, b.actions, false) as MaterialButton
        btn.text = label
        btn.setIconResource(icon)
        btn.setOnClickListener { onClick() }
        b.actions.addView(btn)
    }

    /** Un seul numéro : directement ; plusieurs : on demande lequel. */
    private fun choose(numbers: List<String>, title: String, then: (String) -> Unit) {
        if (numbers.size == 1) { then(numbers[0]); return }
        val d = detail ?: return
        val labels = d.card.phones.map { "${Phone.display(it.value)}  ·  ${Types.label(Types.PHONES, it)}" }
        MaterialAlertDialogBuilder(this).setTitle(title).setItems(labels.toTypedArray()) { _, i -> then(d.card.phones[i].value) }.show()
    }

    // --- Sections ---

    private fun header(text: String) {
        val h = ItemHeaderBinding.inflate(layoutInflater, b.sections, false)
        h.header.text = text
        b.sections.addView(h.root)
    }

    private fun row(icon: Int?, title: String, subtitle: String?, onClick: (() -> Unit)? = null, onLong: (() -> Unit)? = null,
                    action: Pair<Int, () -> Unit>? = null, tint: Int? = null) {
        val r = ItemRowBinding.inflate(layoutInflater, b.sections, false)
        if (icon != null) { r.icon.visibility = View.VISIBLE; r.icon.setImageResource(icon); tint?.let { r.icon.setColorFilter(it) } } else r.icon.visibility = View.INVISIBLE
        r.rowTitle.text = title
        if (!subtitle.isNullOrBlank()) { r.rowSubtitle.visibility = View.VISIBLE; r.rowSubtitle.text = subtitle }
        if (onClick != null) r.root.setOnClickListener { onClick() } else r.root.background = null
        onLong?.let { l -> r.root.setOnLongClickListener { l(); true } }
        action?.let { (ic, a) ->
            r.action1.visibility = View.VISIBLE
            r.action1.setIconResource(ic)
            r.action1.contentDescription = "Message"
            r.action1.setOnClickListener { a() }
        }
        b.sections.addView(r.root)
    }

    private fun sections(d: Detail, calls: List<CallHistory.Call>) {
        b.sections.removeAllViews()
        val c = d.card
        if (d.toVoicemail) {
            row(R.drawable.ic_block, "Appels renvoyés vers la messagerie", "Toucher pour annuler", onClick = {
                val ctx = applicationContext
                app.scope.launch { runCatching { Repo.setToVoicemail(ctx, d.id, false) } }
            }, tint = ContextCompat.getColor(this, CoreR.color.muted))
        }
        if (c.phones.isNotEmpty()) {
            header("Téléphone")
            c.phones.forEachIndexed { i, p ->
                row(if (i == 0) R.drawable.ic_call else null, Phone.display(p.value), Types.label(Types.PHONES, p),
                    onClick = { Actions.call(this, p.value) },
                    onLong = { Actions.copy(this, "Numéro", Phone.display(p.value)) },
                    action = R.drawable.ic_chat to { Actions.sms(this, listOf(p.value)) })
            }
        }
        if (c.emails.isNotEmpty()) {
            header("E-mail")
            c.emails.forEachIndexed { i, e ->
                row(if (i == 0) R.drawable.ic_email else null, e.value, Types.label(Types.EMAILS, e) + " · toucher pour copier",
                    onClick = { Actions.copy(this, "E-mail", e.value) })
            }
        }
        if (c.addresses.isNotEmpty()) {
            header("Adresse")
            c.addresses.forEachIndexed { i, a ->
                row(if (i == 0) R.drawable.ic_place else null, a.value, Types.label(Types.ADDRESSES, a) + " · toucher pour copier",
                    onClick = { Actions.copy(this, "Adresse", a.value) })
            }
        }
        if (c.websites.isNotEmpty()) {
            header("Site web")
            c.websites.forEachIndexed { i, w -> row(if (i == 0) R.drawable.ic_web else null, w.value, "Toucher pour copier", onClick = { Actions.copy(this, "Adresse du site", w.value) }) }
        }
        if (c.events.isNotEmpty()) {
            header("Dates")
            val today = Calendar.getInstance()
            c.events.forEach { e ->
                val day = Birthdays.parse(e.value)
                val text = day?.let { Actions.date(it) } ?: e.value
                val extra = day?.let { dd ->
                    val days = Birthdays.daysUntil(dd, today)
                    val age = Birthdays.ageAtNext(dd, today)
                    listOfNotNull(Types.label(Types.EVENTS, e), Actions.inDays(days).lowercase().takeIf { days <= 31 }, age?.let { a -> "$a ans" })
                        .joinToString(" · ")
                } ?: Types.label(Types.EVENTS, e)
                row(if (e.type == Types.EVENT_BIRTHDAY) R.drawable.ic_cake else R.drawable.ic_event, text, extra)
            }
        }
        if (d.groups.isNotEmpty()) {
            header("Groupes")
            row(R.drawable.ic_label, d.groups.joinToString(", ") { it.title }, null)
        }
        if (c.note.isNotBlank()) {
            header("Note")
            row(R.drawable.ic_note, c.note, null, onLong = { Actions.copy(this, "Note", c.note) })
        }
        if (calls.isNotEmpty()) {
            header("Appels récents")
            calls.take(10).forEach { call ->
                val (icon, label) = when (call.type) {
                    android.provider.CallLog.Calls.INCOMING_TYPE -> R.drawable.ic_call_received to "Entrant"
                    android.provider.CallLog.Calls.OUTGOING_TYPE -> R.drawable.ic_call_made to "Sortant"
                    android.provider.CallLog.Calls.MISSED_TYPE -> R.drawable.ic_call_missed to "Manqué"
                    else -> R.drawable.ic_history to "Appel"
                }
                val dur = if (call.duration > 0) " · " + Fmt.duration(call.duration) else ""
                row(icon, Fmt.full(call.date), "$label$dur" + if (d.numbers.size > 1) " · ${Phone.display(call.number)}" else "")
            }
        }
        header("Enregistré dans")
        val accounts = d.raws.map { it.account.label() }.distinct()
        row(R.drawable.ic_people, accounts.joinToString(", "),
            if (d.raws.size > 1) "${d.raws.size} fiches liées en un seul contact" else null)
    }

    // --- Menu ---

    private fun more(anchor: View) {
        val d = detail ?: return
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, "Partager en texte")
            if (d.numbers.isNotEmpty()) menu.add(0, 2, 1, if (d.toVoicemail) "Ne plus renvoyer vers la messagerie" else "Bloquer")
            if (d.raws.size > 1) menu.add(0, 3, 2, "Délier les fiches")
            menu.add(0, 4, 3, "Supprimer")
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> Actions.shareText(this@DetailActivity, d.card)
                    2 -> if (d.toVoicemail) app.scope.launch { runCatching { Repo.setToVoicemail(applicationContext, d.id, false) } } else block(d)
                    3 -> unlink(d)
                    4 -> delete(d)
                }
                true
            }
        }.show()
    }

    private fun share(d: Detail) {
        lifecycleScope.launch {
            val cards = withContext(Dispatchers.IO) { Repo.export(applicationContext, listOf(d.id)) }
            if (cards.isNotEmpty()) Actions.shareVcf(this@DetailActivity, cards, d.name)
        }
    }

    /** Blocage confié à l'app Téléphone ; sans elle, renvoi des appels vers la messagerie. */
    private fun block(d: Detail) {
        val i = Blocker.intent(this, d.numbers, d.name)
        if (i != null) {
            try { startActivity(i); return } catch (_: ActivityNotFoundException) { }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Renvoyer ${d.name} vers la messagerie ?")
            .setMessage("L'app Téléphone de la suite n'est pas installée : Contacts ne peut pas remplir la liste bloquée. Android peut en revanche envoyer directement tous les appels de ce contact sur la messagerie, sans sonner.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Renvoyer") { _, _ ->
                val ctx = applicationContext
                app.scope.launch { runCatching { Repo.setToVoicemail(ctx, d.id, true) } }
            }
            .show()
    }

    private fun unlink(d: Detail) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Délier les fiches ?")
            .setMessage("Les ${d.raws.size} fiches redeviendront des contacts séparés (${d.raws.map { it.account.label() }.joinToString(", ")}).")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Délier") { _, _ ->
                val ctx = applicationContext
                app.scope.launch { runCatching { Repo.split(ctx, d.id) } }
                finish()
            }
            .show()
    }

    private fun delete(d: Detail) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer ${d.name} ?")
            .setMessage("Le contact sera supprimé du téléphone et des comptes synchronisés." + if (d.raws.any { it.readOnly }) " La copie sur la carte SIM peut rester." else "")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                val ctx = applicationContext
                app.scope.launch { runCatching { Repo.delete(ctx, listOf(d.id)) } }
                finish()
            }
            .show()
    }

    private fun toggleStar() {
        val d = detail ?: return
        val ctx = applicationContext
        app.scope.launch { runCatching { Repo.setStarred(ctx, d.id, !d.starred) } }
    }

    private fun edit() {
        val d = detail ?: return
        if (d.edit != null) { startActivity(EditActivity.intent(this, d.id)); return }
        // Contact seulement sur la SIM : on le copie dans le téléphone, lié à la fiche SIM.
        MaterialAlertDialogBuilder(this)
            .setTitle("Contact de la carte SIM")
            .setMessage("Les contacts de la SIM ne se modifient pas ici. Le copier dans le téléphone pour pouvoir le modifier ?")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Copier") { _, _ ->
                val ctx = applicationContext
                lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val account = Accounts.default(ctx, app.prefs.defaultAccount)
                            val card = d.card.copy().apply { if (given.isBlank() && family.isBlank()) formatted = d.name }
                            val newId = Repo.save(ctx, null, account, card, null, emptyMap(), emptySet(), emptySet(), fr.contacts.data.PhotoChange.None)
                            if (newId != null) Repo.join(ctx, listOf(d.id, newId))
                            newId != null
                        }.getOrDefault(false)
                    }
                    Actions.toast(this@DetailActivity, if (ok) "Copié dans le téléphone" else "Copie impossible")
                }
            }
            .show()
    }

    companion object {
        private const val EXTRA_ID = "id"

        fun intent(ctx: Context, id: Long): Intent = Intent(ctx, DetailActivity::class.java).putExtra(EXTRA_ID, id)
    }
}

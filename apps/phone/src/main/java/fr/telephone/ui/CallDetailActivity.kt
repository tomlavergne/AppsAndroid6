package fr.telephone.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.telephone.App
import fr.telephone.R
import fr.suite.core.ui.R as CoreR
import fr.telephone.call.Dialer
import fr.telephone.data.Blocklist
import fr.telephone.data.CallEntry
import fr.telephone.data.CallLogRepo
import fr.telephone.data.Contact
import fr.telephone.data.Phone
import fr.telephone.databinding.ActivityCallDetailBinding
import fr.telephone.databinding.ItemHistoryBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Fiche d'un groupe d'appels : historique, et Appeler, Message, Contact, Bloquer, Supprimer. */
class CallDetailActivity : AppCompatActivity() {
    private lateinit var b: ActivityCallDetailBinding
    private val app get() = App.instance
    private var calls: List<CallEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityCallDetailBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        b.delete.setOnClickListener { delete() }
        b.list.layoutManager = LinearLayoutManager(this)
        load()
    }

    private fun load() {
        val ids = intent.getLongArrayExtra(EXTRA_IDS) ?: LongArray(0)
        lifecycleScope.launch {
            val ctx = applicationContext
            val (list, contact, blocked) = withContext(Dispatchers.IO) {
                val l = CallLogRepo.byIds(ctx, ids)
                val n = l.firstOrNull()?.takeIf { !it.hidden }?.number
                Triple(l, n?.let { app.contacts.get(it) }, n?.let { Blocklist.isBlocked(ctx, it) } ?: false)
            }
            if (list.isEmpty()) { finish(); return@launch }
            calls = list
            show(list.first(), contact, blocked)
        }
    }

    private fun show(last: CallEntry, contact: Contact?, blocked: Boolean) {
        val number = last.number
        val name = if (last.hidden) "Numéro masqué" else app.contacts.name(number, last.cachedName)
        b.avatar.set(contact?.name, if (last.hidden) "hidden" else Phone.normalize(number), contact?.photo)
        b.name.text = name
        b.number.text = if (!last.hidden && name != Phone.display(number)) Phone.display(number) else ""
        b.actions.removeAllViews()
        if (!last.hidden) {
            action(R.drawable.ic_call, "Appeler") {
                if (!Dialer.call(this, number)) toast("Impossible d'appeler")
            }
            action(R.drawable.ic_chat, "Message") { if (!Dialer.sms(this, number)) toast("Aucune app de messages") }
            if (contact?.uri != null) action(R.drawable.ic_people, "Contact") { open(Intent(Intent.ACTION_VIEW, contact.uri)) }
            else action(R.drawable.ic_person_add, "Ajouter") {
                open(Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE)
                    .putExtra(ContactsContract.Intents.Insert.PHONE, number))
            }
            action(R.drawable.ic_block, if (blocked) "Débloquer" else "Bloquer") { toggleBlock(number, blocked) }
        }
        b.list.adapter = History(calls)
    }

    private fun action(icon: Int, label: String, onClick: () -> Unit) {
        val btn = layoutInflater.inflate(R.layout.item_action, b.actions, false) as MaterialButton
        btn.text = label
        btn.setIconResource(icon)
        btn.setOnClickListener { onClick() }
        b.actions.addView(btn)
    }

    private fun open(i: Intent) {
        try { startActivity(i) } catch (_: ActivityNotFoundException) { toast("Aucune app de contacts") }
    }

    private fun toggleBlock(number: String, blocked: Boolean) {
        val ctx = applicationContext
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (blocked) Blocklist.list(ctx).filter { Phone.same(it.number, number) }.forEach { Blocklist.unblock(ctx, it) }
                else Blocklist.block(ctx, number)
            }
            toast(if (blocked) "Numéro débloqué" else "Numéro bloqué")
            load()
        }
    }

    private fun delete() {
        val ctx = applicationContext
        MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer ces appels du journal ?")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                val ids = calls.map { it.id }
                app.scope.launch { CallLogRepo.delete(ctx, ids) }
                finish()
            }
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private class History(val list: List<CallEntry>) : RecyclerView.Adapter<History.H>() {
        class H(val v: ItemHistoryBinding) : RecyclerView.ViewHolder(v.root)

        override fun getItemCount() = list.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            H(ItemHistoryBinding.inflate(android.view.LayoutInflater.from(parent.context), parent, false))

        @SuppressLint("SetTextI18n")
        override fun onBindViewHolder(h: H, position: Int) {
            val c = list[position]
            val ctx = h.v.root.context
            val missed = c.type == CallEntry.MISSED
            h.v.type.setImageResource(CallUi.icon(c.type))
            h.v.type.setColorFilter(ContextCompat.getColor(ctx, if (missed) R.color.hangup else CoreR.color.muted))
            h.v.title.text = CallUi.summary(c)
            h.v.subtitle.text = Fmt.full(c.date)
        }
    }

    companion object {
        private const val EXTRA_IDS = "ids"

        fun intent(ctx: Context, ids: LongArray): Intent = Intent(ctx, CallDetailActivity::class.java).putExtra(EXTRA_IDS, ids)
    }
}

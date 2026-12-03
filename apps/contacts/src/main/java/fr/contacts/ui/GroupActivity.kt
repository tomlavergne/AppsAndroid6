package fr.contacts.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.contacts.App
import fr.contacts.R
import fr.contacts.data.GroupInfo
import fr.contacts.data.Repo
import fr.contacts.data.Summary
import fr.contacts.databinding.ActivityListBinding
import fr.contacts.databinding.ItemContactBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Membres d'un groupe : ajouter, retirer (appui long), écrire à tout le groupe. */
class GroupActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding
    private val app get() = App.instance
    private var group: GroupInfo? = null
    private var members: List<Summary> = emptyList()
    private var everyone: List<Summary> = emptyList()
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityListBinding.inflate(layoutInflater)
        setContentView(b.root)
        insets(b.root)
        b.back.setOnClickListener { finish() }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.action1.visibility = View.VISIBLE
        b.action1.setIconResource(R.drawable.ic_person_add)
        b.action1.contentDescription = "Ajouter des contacts"
        b.action1.setOnClickListener { addMembers() }
        b.action2.visibility = View.VISIBLE
        b.action2.setIconResource(R.drawable.ic_more)
        b.action2.contentDescription = "Plus d'options"
        b.action2.setOnClickListener { v -> more(v) }
        val id = intent.getLongExtra(EXTRA_ID, -1)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest { load(id) }
            }
        }
    }

    private suspend fun load(id: Long) {
        val ctx = applicationContext
        val r = withContext(Dispatchers.IO) {
            val g = Repo.groups(ctx).firstOrNull { it.id == id }
            val all = Repo.list(ctx, app.prefs.familyFirst, app.prefs.sortByFamily)
            val ids = if (g != null) Repo.members(ctx, id) else emptySet()
            Triple(g, all, all.filter { it.id in ids })
        }
        group = r.first ?: run { finish(); return }
        everyone = r.second
        members = r.third
        b.title.text = group!!.title
        b.action1.visibility = if (group!!.readOnly) View.GONE else View.VISIBLE
        adapter.submit(members)
        b.empty.text = "Aucun contact dans ce groupe.\nAjoute-en avec le bouton en haut."
        b.empty.visibility = if (members.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun addMembers() {
        val g = group ?: return
        val ids = members.map { it.id }.toSet()
        val candidates = everyone.filter { it.id !in ids && !it.sim }
        if (candidates.isEmpty()) { Actions.toast(this, "Tous les contacts y sont déjà"); return }
        val checked = BooleanArray(candidates.size)
        MaterialAlertDialogBuilder(this)
            .setTitle("Ajouter à ${g.title}")
            .setMultiChoiceItems(candidates.map { it.name }.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Ajouter") { _, _ ->
                val chosen = candidates.filterIndexed { i, _ -> checked[i] }.map { it.id }
                val ctx = applicationContext
                app.scope.launch {
                    val skipped = runCatching { Repo.addMembers(ctx, g, chosen) }.getOrDefault(chosen.size)
                    if (skipped > 0) withContext(Dispatchers.Main) {
                        Actions.toast(ctx, "$skipped contact(s) ne sont pas dans le compte ${g.account.label()} : non ajoutés")
                    }
                }
            }
            .show()
    }

    private fun more(anchor: View) {
        val g = group ?: return
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, "Envoyer un message au groupe")
            menu.add(0, 4, 1, "Partager le groupe (.vcf)")
            if (!g.readOnly) { menu.add(0, 2, 2, "Renommer"); menu.add(0, 3, 3, "Supprimer le groupe") }
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> {
                        val numbers = members.mapNotNull { m -> m.numbers.firstOrNull() }
                        if (numbers.isEmpty()) Actions.toast(this@GroupActivity, "Aucun numéro dans ce groupe") else Actions.sms(this@GroupActivity, numbers)
                    }
                    2 -> Dialogs.text(this@GroupActivity, "Renommer le groupe", g.title, "Renommer") { t ->
                        if (t.isNotBlank()) app.scope.launch { runCatching { Repo.renameGroup(applicationContext, g.id, t) } }
                    }
                    3 -> MaterialAlertDialogBuilder(this@GroupActivity)
                        .setTitle("Supprimer « ${g.title} » ?")
                        .setMessage("Les contacts restent ; seul le groupe disparaît.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Supprimer") { _, _ ->
                            val ctx = applicationContext
                            app.scope.launch { runCatching { Repo.deleteGroup(ctx, g.id) } }
                            finish()
                        }
                        .show()
                    4 -> lifecycleScope.launch {
                        val cards = withContext(Dispatchers.IO) { Repo.export(applicationContext, members.map { m -> m.id }) }
                        if (cards.isNotEmpty()) Actions.shareVcf(this@GroupActivity, cards, g.title)
                    }
                }
                true
            }
        }.show()
    }

    private fun remove(c: Summary) {
        val g = group ?: return
        if (g.readOnly) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Retirer ${c.name} de ${g.title} ?")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Retirer") { _, _ ->
                val ctx = applicationContext
                app.scope.launch { runCatching { Repo.removeMember(ctx, g.id, c.id) } }
            }
            .show()
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.H>() {
        private var items: List<Summary> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Summary>) { items = list; notifyDataSetChanged() }

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(ItemContactBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, position: Int) = h.bind(items[position])

        inner class H(val v: ItemContactBinding) : RecyclerView.ViewHolder(v.root) {
            private var id = -1L

            fun bind(c: Summary) {
                id = c.id
                v.name.text = c.name
                v.subtitle.visibility = View.GONE
                v.avatar.set(c.name, c.lookupKey.ifEmpty { c.name }, null)
                c.photo?.let { uri ->
                    lifecycleScope.launch {
                        val bm = withContext(Dispatchers.IO) { app.photo(uri) }
                        if (id == c.id) v.avatar.set(c.name, c.lookupKey.ifEmpty { c.name }, bm)
                    }
                }
                v.root.setOnClickListener { startActivity(DetailActivity.intent(this@GroupActivity, c.id)) }
                v.root.setOnLongClickListener { remove(c); true }
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "id"

        fun intent(ctx: Context, id: Long): Intent = Intent(ctx, GroupActivity::class.java).putExtra(EXTRA_ID, id)
    }
}

/** Marges des barres système, pour les écrans sans onglets. */
fun insets(root: View) {
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
        WindowInsetsCompat.CONSUMED
    }
}

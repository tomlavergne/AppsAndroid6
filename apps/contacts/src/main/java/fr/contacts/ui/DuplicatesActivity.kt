package fr.contacts.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.contacts.App
import fr.contacts.R
import fr.contacts.data.Duplicates
import fr.contacts.data.Phone
import fr.contacts.data.Repo
import fr.contacts.data.Summary
import fr.contacts.databinding.ActivityListBinding
import fr.contacts.databinding.ItemRowBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Contacts en double (même numéro, e-mail ou nom) : « Lier » les réunit, réversible. */
class DuplicatesActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding
    private val app get() = App.instance
    private var groups: List<List<Summary>> = emptyList()
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityListBinding.inflate(layoutInflater)
        setContentView(b.root)
        insets(b.root)
        b.title.text = "Doublons"
        b.back.setOnClickListener { finish() }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.action1.setIconResource(R.drawable.ic_link)
        b.action1.contentDescription = "Tout lier"
        b.action1.setOnClickListener { joinAll() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest {
                    val ctx = applicationContext
                    groups = withContext(Dispatchers.IO) {
                        val all = Repo.list(ctx, app.prefs.familyFirst, app.prefs.sortByFamily).filter { !it.sim }
                        val byId = all.associateBy { it.id }
                        Duplicates.find(all.map { Duplicates.Entry(it.id, it.name, it.numbers, it.emails) }).map { g -> g.mapNotNull { byId[it] } }
                    }
                    adapter.submit(groups)
                    b.action1.visibility = if (groups.size > 1) View.VISIBLE else View.GONE
                    b.empty.text = "Aucun doublon trouvé."
                    b.empty.visibility = if (groups.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun join(g: List<Summary>) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Lier ces ${g.size} contacts ?")
            .setMessage(g.joinToString("\n") { "• ${it.name}" } + "\n\nIls ne feront plus qu'un. Rien n'est supprimé : « Délier » sur la fiche les sépare.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Lier") { _, _ ->
                val ctx = applicationContext
                app.scope.launch { runCatching { Repo.join(ctx, g.map { it.id }) } }
            }
            .show()
    }

    private fun joinAll() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Lier les ${groups.size} groupes de doublons ?")
            .setMessage("Chaque groupe deviendra un seul contact. Réversible fiche par fiche avec « Délier ».")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Tout lier") { _, _ ->
                val ctx = applicationContext
                val all = groups.map { g -> g.map { it.id } }
                app.scope.launch { all.forEach { runCatching { Repo.join(ctx, it) } } }
            }
            .show()
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.H>() {
        private var items: List<List<Summary>> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<List<Summary>>) { items = list; notifyDataSetChanged() }

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(ItemRowBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, position: Int) {
            val g = items[position]
            h.v.icon.visibility = View.VISIBLE
            h.v.icon.setImageResource(R.drawable.ic_people)
            h.v.rowTitle.text = g.map { it.name }.distinct().joinToString(" · ")
            h.v.rowSubtitle.visibility = View.VISIBLE
            val numbers = g.flatMap { it.numbers }.distinctBy { Phone.normalize(it) }.take(3).joinToString(", ") { Phone.display(it) }
            h.v.rowSubtitle.text = "${g.size} contacts" + if (numbers.isNotEmpty()) " · $numbers" else ""
            h.v.action1.visibility = View.VISIBLE
            h.v.action1.setIconResource(R.drawable.ic_link)
            h.v.action1.contentDescription = "Lier"
            h.v.action1.setOnClickListener { join(g) }
            h.v.root.setOnClickListener { join(g) }
        }

        inner class H(val v: ItemRowBinding) : RecyclerView.ViewHolder(v.root)
    }
}

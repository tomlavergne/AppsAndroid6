package fr.contacts.ui

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.contacts.App
import fr.contacts.MainActivity
import fr.contacts.R
import fr.contacts.data.AccountRef
import fr.contacts.data.Accounts
import fr.contacts.data.GroupInfo
import fr.contacts.data.Repo
import fr.contacts.databinding.FragmentGroupsBinding
import fr.contacts.databinding.ItemRowBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Groupes (Famille, Travail…) : toucher ouvre les membres, appui long pour renommer ou supprimer. */
class GroupsFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentGroupsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    private var groups: List<GroupInfo> = emptyList()
    private var accounts: List<AccountRef> = emptyList()
    private val adapter = Adapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentGroupsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest {
                    val ctx = requireContext().applicationContext
                    val (g, a) = withContext(Dispatchers.IO) { Repo.groups(ctx) to runCatching { Accounts.writable(ctx) }.getOrDefault(emptyList()) }
                    groups = g; accounts = a
                    adapter.submit(g)
                    b.empty.visibility = if (g.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    /** Bouton « Nouveau groupe ». */
    fun create() {
        Dialogs.text(requireContext(), "Nouveau groupe", "", "Créer") { title ->
            if (title.isBlank()) return@text
            val ctx = requireContext().applicationContext
            fun make(account: AccountRef) = app.scope.launch {
                val id = runCatching { Repo.createGroup(ctx, title, account) }.getOrNull()
                withContext(Dispatchers.Main) {
                    if (_b == null) return@withContext
                    if (id == null) main.snack("Création impossible")
                    else startActivity(GroupActivity.intent(requireContext(), id))
                }
            }
            val writable = accounts.ifEmpty { listOf(AccountRef.LOCAL) }
            if (writable.size == 1) make(writable[0])
            else MaterialAlertDialogBuilder(requireContext())
                .setTitle("Compte du groupe")
                .setItems(writable.map { it.label() }.toTypedArray()) { _, i -> make(writable[i]) }
                .show()
        }
    }

    private fun options(g: GroupInfo) {
        if (g.readOnly) { main.snack("Ce groupe est géré par son compte : non modifiable"); return }
        val ctx = requireContext().applicationContext
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(g.title)
            .setItems(arrayOf("Renommer", "Supprimer le groupe")) { _, i ->
                if (i == 0) Dialogs.text(requireContext(), "Renommer le groupe", g.title, "Renommer") { t ->
                    if (t.isNotBlank()) app.scope.launch { runCatching { Repo.renameGroup(ctx, g.id, t) } }
                }
                else MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Supprimer « ${g.title} » ?")
                    .setMessage("Les contacts restent ; seul le groupe disparaît.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Supprimer") { _, _ -> app.scope.launch { runCatching { Repo.deleteGroup(ctx, g.id) } } }
                    .show()
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private inner class Adapter : RecyclerView.Adapter<Adapter.H>() {
        private var items: List<GroupInfo> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<GroupInfo>) { items = list; notifyDataSetChanged() }

        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = H(ItemRowBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, position: Int) {
            val g = items[position]
            h.v.icon.visibility = View.VISIBLE
            h.v.icon.setImageResource(R.drawable.ic_label)
            h.v.rowTitle.text = g.title
            h.v.rowSubtitle.visibility = View.VISIBLE
            val count = when (g.count) { 0 -> "Aucun contact"; 1 -> "1 contact"; else -> "${g.count} contacts" }
            h.v.rowSubtitle.text = if (accounts.size > 1) "$count · ${g.account.label()}" else count
            h.v.root.setOnClickListener { startActivity(GroupActivity.intent(requireContext(), g.id)) }
            h.v.root.setOnLongClickListener { options(g); true }
        }

        inner class H(val v: ItemRowBinding) : RecyclerView.ViewHolder(v.root)
    }
}

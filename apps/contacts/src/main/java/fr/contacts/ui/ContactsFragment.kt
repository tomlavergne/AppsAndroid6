package fr.contacts.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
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
import fr.contacts.data.Accounts
import fr.contacts.data.Card
import fr.contacts.data.Field
import fr.contacts.data.Names
import fr.contacts.data.Phone
import fr.contacts.data.Repo
import fr.contacts.data.SimCard
import fr.contacts.data.Summary
import fr.contacts.data.Types
import fr.contacts.databinding.FragmentContactsBinding
import fr.contacts.databinding.ItemContactBinding
import fr.contacts.databinding.ItemHeaderBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Liste des contacts : favoris en tête, sections A-Z, recherche, sélection, contacts de la SIM. */
class ContactsFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentContactsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    private val adapter = Adapter()

    private var all: List<Summary> = emptyList()
    private var sim: List<SimCard.Entry> = emptyList()
    private val selected = LinkedHashSet<Long>()
    /** Position de chaque lettre dans la liste affichée. */
    private var positions: Map<String, Int> = emptyMap()

    sealed class Item {
        class Header(val text: String) : Item()
        class Contact(val c: Summary) : Item()
        class Sim(val e: SimCard.Entry) : Item()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentContactsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = show()
        })
        b.index.onLetter = { letter ->
            if (letter == null) b.bubble.visibility = View.GONE
            else {
                b.bubble.text = letter
                b.bubble.visibility = View.VISIBLE
                positions[letter]?.let { (b.list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(it, 0) }
            }
        }
        b.more.setOnClickListener { v ->
            PopupMenu(requireContext(), v).apply {
                menu.add(0, 1, 0, "Prochains anniversaires")
                menu.add(0, 2, 1, "Doublons")
                menu.add(0, 3, 2, "Importer un fichier .vcf")
                menu.add(0, 4, 3, "Exporter tous les contacts")
                setOnMenuItemClickListener {
                    when (it.itemId) {
                        1 -> startActivity(Intent(requireContext(), BirthdaysActivity::class.java))
                        2 -> startActivity(Intent(requireContext(), DuplicatesActivity::class.java))
                        3 -> main.pickImport()
                        4 -> main.pickExport()
                    }
                    true
                }
            }.show()
        }
        b.selClose.setOnClickListener { clearSelection() }
        b.selShare.setOnClickListener { shareSelected() }
        b.selGroup.setOnClickListener { groupSelected() }
        b.selJoin.setOnClickListener { joinSelected() }
        b.selDelete.setOnClickListener { deleteSelected() }
        if (savedInstanceState != null) savedInstanceState.getLongArray("selected")?.let { selected.addAll(it.toList()) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest { load() }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLongArray("selected", selected.toLongArray())
    }

    private suspend fun load() {
        val ctx = requireContext().applicationContext
        if (ctx.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            all = emptyList(); show(); return
        }
        all = withContext(Dispatchers.IO) { runCatching { Repo.list(ctx, app.prefs.familyFirst, app.prefs.sortByFamily) }.getOrDefault(emptyList()) }
        selected.retainAll(all.map { it.id }.toSet())
        show()
        // Contacts de la SIM non importés par le téléphone (lecture lente : après la liste).
        val known = all.flatMap { it.numbers }
        sim = withContext(Dispatchers.IO) { SimCard.list(ctx).filter { e -> known.none { Phone.same(it, e.number) } } }
        if (sim.isNotEmpty()) show()
    }

    private fun show() {
        _b ?: return
        val q = b.search.text.toString().trim()
        val items = ArrayList<Item>()
        val pos = LinkedHashMap<String, Int>()
        if (q.isEmpty()) {
            val fav = all.filter { it.starred }
            if (fav.isNotEmpty()) {
                pos["★"] = 0
                items += Item.Header("Favoris")
                fav.forEach { items += Item.Contact(it) }
            }
            var section = ""
            for (c in all) {
                if (c.section != section) {
                    section = c.section
                    if (section !in pos) pos[section] = items.size
                    items += Item.Header(section)
                }
                items += Item.Contact(c)
            }
            if (sim.isNotEmpty()) {
                pos["SIM"] = items.size
                items += Item.Header("Carte SIM (lecture seule)")
                sim.forEach { items += Item.Sim(it) }
            }
        } else {
            val digits = q.filter { it.isDigit() }
            all.filter { c ->
                Names.matches(c.name, q) ||
                    (digits.length >= 2 && digits.length * 2 >= q.length && c.numbers.any { n ->
                        n.filter(Char::isDigit).contains(digits) || Phone.normalize(n).filter(Char::isDigit).contains(digits) ||
                            Phone.display(n).filter(Char::isDigit).contains(digits)
                    }) ||
                    (q.length >= 3 && c.emails.any { it.contains(q, true) })
            }.forEach { items += Item.Contact(it) }
            sim.filter { Names.matches(it.name, q) }.forEach { items += Item.Sim(it) }
        }
        positions = pos
        b.index.letters = if (q.isEmpty()) pos.keys.toList() else emptyList()
        adapter.submit(items)
        b.empty.text = when {
            q.isNotEmpty() -> "Aucun contact trouvé."
            else -> "Aucun contact pour l'instant.\nAjoute-en un avec « Nouveau », ou importe un fichier .vcf (menu ⋮)."
        }
        b.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        showSelection()
    }

    // --- Sélection ---

    private fun toggle(id: Long) {
        if (!selected.remove(id)) selected += id
        adapter.notifyItemRangeChanged(0, adapter.itemCount, "sel")
        showSelection()
    }

    private fun clearSelection() {
        selected.clear()
        adapter.notifyItemRangeChanged(0, adapter.itemCount, "sel")
        showSelection()
    }

    private fun showSelection() {
        val on = selected.isNotEmpty()
        b.selectionBar.visibility = if (on) View.VISIBLE else View.GONE
        b.titleBar.visibility = if (on) View.INVISIBLE else View.VISIBLE
        b.selCount.text = if (selected.size == 1) "1 contact" else "${selected.size} contacts"
        b.selJoin.visibility = if (selected.size >= 2) View.VISIBLE else View.GONE
        (activity as? MainActivity)?.fabVisible(!on)
    }

    override fun onBack(): Boolean = when {
        selected.isNotEmpty() -> { clearSelection(); true }
        b.search.text.isNotEmpty() -> { b.search.setText(""); true }
        else -> false
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden && selected.isNotEmpty()) clearSelection()
    }

    private fun shareSelected() {
        val ids = selected.toList()
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val cards = withContext(Dispatchers.IO) { Repo.export(ctx.applicationContext, ids) }
            if (cards.isEmpty()) return@launch
            Actions.shareVcf(ctx, cards, if (cards.size == 1) cards[0].displayName() else "contacts")
            clearSelection()
        }
    }

    private fun groupSelected() {
        val ids = selected.toList()
        val ctx = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val (groups, many) = withContext(Dispatchers.IO) { Repo.groups(ctx.applicationContext).filter { !it.readOnly } to (Accounts.writable(ctx.applicationContext).size > 1) }
            if (groups.isEmpty()) { main.snack("Aucun groupe : crée-en un dans l'onglet Groupes"); return@launch }
            val labels = groups.map { if (many) "${it.title} · ${it.account.label()}" else it.title }.toTypedArray()
            MaterialAlertDialogBuilder(ctx)
                .setTitle("Ajouter au groupe")
                .setItems(labels) { _, i ->
                    val g = groups[i]
                    app.scope.launch {
                        val skipped = runCatching { Repo.addMembers(ctx.applicationContext, g, ids) }.getOrDefault(ids.size)
                        withContext(Dispatchers.Main) {
                            if (_b == null) return@withContext
                            main.snack(if (skipped == 0) "Ajouté à ${g.title}" else "$skipped contact(s) ne sont pas dans le compte ${g.account.label()} : non ajoutés")
                            clearSelection()
                        }
                    }
                }
                .show()
        }
    }

    private fun joinSelected() {
        val ids = selected.toList()
        val names = all.filter { it.id in selected }.map { it.name }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Lier ${ids.size} contacts ?")
            .setMessage("${names.joinToString(", ")}\n\nIls ne feront plus qu'un. Rien n'est supprimé : « Délier » sur la fiche les sépare à nouveau.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Lier") { _, _ ->
                val ctx = requireContext().applicationContext
                app.scope.launch {
                    val ok = runCatching { Repo.join(ctx, ids) }.isSuccess
                    withContext(Dispatchers.Main) { if (_b != null) { main.snack(if (ok) "Contacts liés" else "Liaison impossible"); clearSelection() } }
                }
            }
            .show()
    }

    private fun deleteSelected() {
        val ids = selected.toList()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (ids.size == 1) "Supprimer ce contact ?" else "Supprimer ${ids.size} contacts ?")
            .setMessage("Ils seront supprimés du téléphone et des comptes synchronisés.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                val ctx = requireContext().applicationContext
                app.scope.launch {
                    val ok = runCatching { Repo.delete(ctx, ids) }.isSuccess
                    withContext(Dispatchers.Main) { if (_b != null) { main.snack(if (ok) "Supprimé" else "Suppression impossible"); clearSelection() } }
                }
            }
            .show()
    }

    private fun simOptions(e: SimCard.Entry) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(e.name)
            .setItems(arrayOf("Appeler", "Envoyer un message", "Copier dans le téléphone")) { _, i ->
                when (i) {
                    0 -> Actions.call(requireContext(), e.number)
                    1 -> Actions.sms(requireContext(), listOf(e.number))
                    2 -> {
                        val ctx = requireContext().applicationContext
                        app.scope.launch {
                            val card = Card(formatted = e.name).apply { phones += Field(e.number, Types.PHONE_MOBILE) }
                            val account = Accounts.default(ctx, app.prefs.defaultAccount)
                            val ok = runCatching { Repo.import(ctx, listOf(card), account) }.isSuccess
                            withContext(Dispatchers.Main) { if (_b != null) main.snack(if (ok) "Copié dans ${account.label()}" else "Copie impossible") }
                        }
                    }
                }
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<Item> = emptyList()

        @SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Item>) { items = list; notifyDataSetChanged() }

        override fun getItemCount() = items.size
        override fun getItemViewType(position: Int) = if (items[position] is Item.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            if (viewType == 0) HeaderH(ItemHeaderBinding.inflate(layoutInflater, parent, false))
            else EntryH(ItemContactBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
            val it = items[position]
            if (payloads.isNotEmpty() && h is EntryH && it is Item.Contact) h.check(it.c) else onBindViewHolder(h, position)
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            when (val it = items[position]) {
                is Item.Header -> (h as HeaderH).v.header.text = it.text
                is Item.Contact -> (h as EntryH).bind(it.c)
                is Item.Sim -> (h as EntryH).bindSim(it.e)
            }
        }

        inner class HeaderH(val v: ItemHeaderBinding) : RecyclerView.ViewHolder(v.root)

        inner class EntryH(val v: ItemContactBinding) : RecyclerView.ViewHolder(v.root) {
            private var id = -1L

            fun check(c: Summary) {
                val on = c.id in selected
                v.check.visibility = if (on) View.VISIBLE else View.GONE
                v.root.isActivated = on
            }

            fun bind(c: Summary) {
                id = c.id
                v.name.text = c.name
                v.subtitle.visibility = View.GONE
                v.avatar.set(c.name, c.lookupKey.ifEmpty { c.name }, null)
                v.badge.visibility = if (c.sim) View.VISIBLE else View.GONE
                v.badge.setImageResource(R.drawable.ic_sim)
                check(c)
                c.photo?.let { uri ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        val bm = withContext(Dispatchers.IO) { app.photo(uri) }
                        if (id == c.id) v.avatar.set(c.name, c.lookupKey.ifEmpty { c.name }, bm)
                    }
                }
                v.root.setOnClickListener {
                    if (selected.isNotEmpty()) toggle(c.id) else startActivity(DetailActivity.intent(requireContext(), c.id))
                }
                v.root.setOnLongClickListener { toggle(c.id); true }
            }

            fun bindSim(e: SimCard.Entry) {
                id = -2
                v.name.text = e.name
                v.subtitle.text = Phone.display(e.number)
                v.subtitle.visibility = View.VISIBLE
                v.avatar.set(e.name, e.number, null)
                v.check.visibility = View.GONE
                v.badge.visibility = View.VISIBLE
                v.badge.setImageResource(R.drawable.ic_sim)
                v.root.setOnClickListener { simOptions(e) }
                v.root.setOnLongClickListener { simOptions(e); true }
            }
        }
    }
}

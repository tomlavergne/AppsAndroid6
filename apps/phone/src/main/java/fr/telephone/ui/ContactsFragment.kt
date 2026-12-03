package fr.telephone.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import fr.telephone.App
import fr.telephone.MainActivity
import fr.telephone.call.Dialer
import fr.telephone.data.ContactEntry
import fr.telephone.data.Phone
import fr.telephone.data.T9
import fr.telephone.databinding.FragmentContactsBinding
import fr.telephone.databinding.ItemContactBinding
import fr.telephone.databinding.ItemHeaderBinding
import fr.telephone.databinding.ItemNumberBinding
import fr.telephone.databinding.SheetContactBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Normalizer

/** Contacts du téléphone (lecture seule) : favoris en tête, recherche, feuille avec les numéros. */
class ContactsFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentContactsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    private var all: List<ContactEntry> = emptyList()
    private val adapter = Adapter()

    private sealed class Item {
        class Header(val text: String) : Item()
        class Entry(val c: ContactEntry) : Item()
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
        b.add.setOnClickListener {
            open(Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI))
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.changes.collectLatest {
                    all = withContext(Dispatchers.IO) { app.contacts.all() }
                    show()
                }
            }
        }
    }

    override fun onBack(): Boolean {
        if (b.search.text.isNotEmpty()) { b.search.setText(""); return true }
        return false
    }

    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun show() {
        _b ?: return
        val q = b.search.text.toString().trim()
        val items = ArrayList<Item>()
        if (q.isEmpty()) {
            val fav = all.filter { it.starred }
            if (fav.isNotEmpty()) {
                items += Item.Header("Favoris"); fav.forEach { items += Item.Entry(it) }
                items += Item.Header("Tous les contacts")
            }
            all.forEach { items += Item.Entry(it) }
        } else {
            val f = fold(q)
            all.filter { c ->
                fold(c.name).contains(f) || c.numbers.any { T9.matchesNumber(it.number, q) } || T9.matchesName(c.name, q)
            }.forEach { items += Item.Entry(it) }
        }
        adapter.submit(items)
        b.empty.text = when {
            !app.contacts.allowed() -> "Téléphone n'a pas accès aux contacts."
            q.isNotEmpty() -> "Aucun contact trouvé."
            else -> "Aucun contact avec un numéro."
        }
        b.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun open(i: Intent) {
        try { startActivity(i) } catch (_: ActivityNotFoundException) { main.snack("Aucune app de contacts") }
    }

    private fun sheet(c: ContactEntry) {
        val ctx = requireContext()
        val dlg = BottomSheetDialog(ctx)
        val s = SheetContactBinding.inflate(layoutInflater)
        s.name.text = c.name
        s.avatar.set(c.name, c.lookupKey.ifEmpty { c.name }, null)
        s.star.visibility = if (c.starred) View.VISIBLE else View.GONE
        c.photo?.let { uri ->
            viewLifecycleOwner.lifecycleScope.launch {
                val bm = withContext(Dispatchers.IO) { app.contacts.photo(uri) }
                s.avatar.set(c.name, c.lookupKey.ifEmpty { c.name }, bm)
            }
        }
        c.numbers.forEach { n ->
            val row = ItemNumberBinding.inflate(layoutInflater, s.numbers, false)
            row.number.text = Phone.display(n.number)
            row.label.text = n.label
            row.root.setOnClickListener { dlg.dismiss(); main.call(n.number) }
            row.call.setOnClickListener { dlg.dismiss(); main.call(n.number) }
            row.message.setOnClickListener { dlg.dismiss(); if (!Dialer.sms(ctx, n.number)) main.snack("Aucune app de messages") }
            s.numbers.addView(row.root)
        }
        s.edit.setOnClickListener {
            dlg.dismiss()
            open(Intent(Intent.ACTION_EDIT, app.contacts.lookupUri(c)).putExtra("finishActivityOnSaveCompleted", true))
        }
        dlg.setContentView(s.root)
        dlg.show()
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

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            when (val it = items[position]) {
                is Item.Header -> (h as HeaderH).v.header.text = it.text
                is Item.Entry -> (h as EntryH).bind(it.c)
            }
        }

        inner class HeaderH(val v: ItemHeaderBinding) : RecyclerView.ViewHolder(v.root)

        inner class EntryH(val v: ItemContactBinding) : RecyclerView.ViewHolder(v.root) {
            private var id = -1L

            fun bind(c: ContactEntry) {
                id = c.id
                val key = c.lookupKey.ifEmpty { c.name }
                v.name.text = c.name
                v.subtitle.visibility = View.GONE
                v.star.visibility = if (c.starred) View.VISIBLE else View.GONE
                v.avatar.set(c.name, key, null)
                c.photo?.let { uri ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        val bm = withContext(Dispatchers.IO) { app.contacts.photo(uri) }
                        if (id == c.id) v.avatar.set(c.name, key, bm)
                    }
                }
                v.root.setOnClickListener { sheet(c) }
            }
        }
    }
}

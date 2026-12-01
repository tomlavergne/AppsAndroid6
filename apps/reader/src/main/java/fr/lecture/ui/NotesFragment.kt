package fr.lecture.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.lecture.App
import fr.lecture.MainActivity
import fr.lecture.R
import fr.lecture.data.Book
import fr.lecture.data.Bookmark
import fr.lecture.data.Highlight
import fr.lecture.databinding.FragmentNotesBinding
import fr.lecture.epub.Markup
import fr.lecture.reader.Highlights
import fr.lecture.reader.ReaderActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Onglet Notes : surlignages, notes et marque-pages de tous les livres, groupés par livre. */
class NotesFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentNotesBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val adapter = RowAdapter()

    /** Un élément : surlignage (avec ou sans note) ou marque-page, rattaché à son livre. */
    private class Item(val book: String, val created: Long, val highlight: Highlight?, val bookmark: Bookmark?)

    private var items: List<Item> = emptyList()
    private var filter = 0
    private val filters = listOf("Tout", "Surlignages", "Notes", "Marque-pages")

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentNotesBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        filters.forEachIndexed { i, label ->
            b.filters.addView((layoutInflater.inflate(R.layout.chip_choice, b.filters, false) as Chip).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                isChecked = i == 0
                setOnCheckedChangeListener { _, on -> if (on) { filter = i; render() } }
            })
        }
        b.searchBtn.setOnClickListener { toggleSearch(b.query.visibility != View.VISIBLE) }
        b.query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = render()
        })
    }

    // Rechargé à chaque affichage : on revient souvent du lecteur avec de nouvelles notes.
    override fun onStart() {
        super.onStart()
        if (!isHidden) load()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) load()
    }

    private fun load() {
        viewLifecycleOwner.lifecycleScope.launch {
            items = withContext(Dispatchers.IO) {
                app.userData.allHighlights().map { (k, h) -> Item(k, h.created, h, null) } +
                    app.userData.allBookmarks().map { (k, m) -> Item(k, m.created, null, m) }
            }
            render()
        }
    }

    private fun render() {
        val bb = _b ?: return
        val books = app.userData.books.value.orEmpty().associateBy { it.key }
        val needle = Markup.collapse(Markup.fold(bb.query.text.toString()))
        val shown = items.filter {
            when (filter) {
                1 -> it.highlight != null
                2 -> it.highlight?.note?.isNotEmpty() == true
                3 -> it.bookmark != null
                else -> true
            }
        }.filter { it ->
            needle.isEmpty() || Markup.fold(
                listOfNotNull(it.highlight?.text, it.highlight?.note, it.bookmark?.snippet, books[it.book]?.title).joinToString(" ")
            ).contains(needle)
        }

        // Livres du plus récemment annoté au plus ancien ; dans un livre, du plus récent au plus ancien.
        val rows = ArrayList<Row>()
        shown.groupBy { it.book }.entries
            .sortedByDescending { e -> e.value.maxOf { it.created } }
            .forEach { (key, list) ->
                val book = books[key]
                val title = book?.title ?: "Livre introuvable"
                rows += Row(title, subtitle = count(list.size), current = true) { book?.let(::open) }
                list.sortedByDescending { it.created }.forEach { rows += row(book, key, it) }
            }
        adapter.rows = rows

        bb.empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        bb.empty.text = when {
            items.isEmpty() -> "Aucune note pour l'instant.\n\nDans un livre, appuie longuement sur un mot pour surligner un passage ou y ajouter une note. Les marque-pages apparaissent aussi ici."
            needle.isNotEmpty() -> "Rien ne correspond à « ${bb.query.text.toString().trim()} »."
            else -> "Rien dans cette catégorie."
        }
    }

    private fun row(book: Book?, key: String, it: Item): Row {
        val h = it.highlight
        val m = it.bookmark
        return if (h != null) {
            Row(
                "« ${h.text} »",
                subtitle = listOfNotNull(h.note.ifEmpty { null }?.let { n -> "✎ $n" }, date(h.created)).joinToString("\n"),
                barColor = ContextCompat.getColor(requireContext(), Highlights.colors.getOrElse(h.color) { Highlights.colors[0] }),
                onLongClick = { confirmDelete("Supprimer ce surlignage ?") { app.userData.deleteHighlight(h.id) } },
            ) { openAt(book, key, h.spine, h.start) }
        } else {
            m!!
            Row(
                m.snippet,
                subtitle = "Marque-page · ${date(m.created)}",
                depth = 0,
                onLongClick = { confirmDelete("Supprimer ce marque-page ?") { app.userData.deleteBookmark(m.id) } },
            ) { openAt(book, key, m.spine, m.pos) }
        }
    }

    private fun open(book: Book) = (requireActivity() as MainActivity).openBook(book)

    private fun openAt(book: Book?, key: String, spine: Int, pos: Int) {
        if (book == null || !book.visible) {
            (requireActivity() as MainActivity).snack("Ce livre n'est pas dans ta bibliothèque pour l'instant")
            return
        }
        ReaderActivity.openAt(requireContext(), key, spine, pos)
    }

    private fun confirmDelete(title: String, delete: () -> Unit) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    withContext(Dispatchers.IO) { delete() }
                    load()
                }
            }
            .show()
    }

    private fun toggleSearch(on: Boolean) {
        val imm = requireContext().getSystemService(InputMethodManager::class.java)
        b.query.visibility = if (on) View.VISIBLE else View.GONE
        b.title.visibility = if (on) View.GONE else View.VISIBLE
        b.searchBtn.setIconResource(if (on) R.drawable.ic_close else R.drawable.ic_search)
        if (on) {
            b.query.requestFocus()
            imm?.showSoftInput(b.query, InputMethodManager.SHOW_IMPLICIT)
        } else {
            b.query.setText("")
            imm?.hideSoftInputFromWindow(b.query.windowToken, 0)
        }
    }

    override fun onBack(): Boolean {
        if (b.query.visibility == View.VISIBLE) { toggleSearch(false); return true }
        return false
    }

    private fun count(n: Int) = if (n > 1) "$n éléments" else "1 élément"

    private fun date(t: Long) = if (t > 0) DateFormat.getDateInstance(DateFormat.SHORT).format(Date(t)) else null

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}

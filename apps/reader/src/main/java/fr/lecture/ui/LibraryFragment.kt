package fr.lecture.ui

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.widget.TooltipCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import fr.lecture.App
import fr.lecture.MainActivity
import fr.lecture.R
import fr.lecture.data.Authors
import fr.lecture.data.Book
import fr.lecture.data.Prefs
import fr.lecture.databinding.FragmentLibraryBinding
import fr.lecture.epub.Markup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Onglet Bibliothèque : grille des livres (filtres, tri, recherche) ou liste des auteurs. */
class LibraryFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentLibraryBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    private val adapter by lazy { BookAdapter(main::openBook, main::bookMenu) }
    private val authorAdapter = RowAdapter()

    private val filter = MutableStateFlow(0)
    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(App.instance.prefs.sort)
    /** 0 = Livres, 1 = Auteurs. */
    private val view = MutableStateFlow(0)
    /** Auteur ouvert dans la vue Auteurs (clé repliée), ou null pour la liste. */
    private val author = MutableStateFlow<String?>(null)
    private val filters = listOf("Tous", "En cours", "À lire", "Terminés")

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentLibraryBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(v: View, savedInstanceState: Bundle?) {
        val widthDp = resources.configuration.screenWidthDp
        b.grid.layoutManager = GridLayoutManager(requireContext(), maxOf(3, widthDp / 120))
        b.grid.adapter = adapter
        b.grid.itemAnimator = null
        b.authors.layoutManager = LinearLayoutManager(requireContext())
        b.authors.adapter = authorAdapter

        listOf("Livres", "Auteurs").forEach { b.views.addTab(b.views.newTab().setText(it)) }
        b.views.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { author.value = null; view.value = tab.position }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) { author.value = null }
        })
        b.authorBack.setOnClickListener { author.value = null }

        filters.forEachIndexed { i, label ->
            b.filters.addView((layoutInflater.inflate(R.layout.chip_choice, b.filters, false) as Chip).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                isChecked = i == 0
                setOnCheckedChangeListener { _, on -> if (on) filter.value = i }
            })
        }

        listOf(b.searchBtn, b.sortBtn).forEach { TooltipCompat.setTooltipText(it, it.contentDescription) }
        b.searchBtn.setOnClickListener { toggleSearch(b.query.visibility != View.VISIBLE) }
        b.sortBtn.setOnClickListener { chooseSort() }
        b.query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { query.value = s?.toString().orEmpty() }
        })

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(app.userData.books, filter, query, sort) { books, f, q, s -> books?.let { arrange(it, f, q, s) } }
                        .combine(combine(view, author) { v, a -> v to a }) { list, va -> list to va }
                        .collect { (list, va) -> render(list, va.first, va.second) }
                }
                launch { app.library.scanning.collect { renderNow() } }
            }
        }
    }

    private fun renderNow() {
        val list = app.userData.books.value?.let { arrange(it, filter.value, query.value, sort.value) }
        render(list, view.value, author.value)
    }

    // ---------------------------------------------------------------- liste

    private fun arrange(all: List<Book>, f: Int, q: String, s: Prefs.Sort): List<Book> {
        val needle = Markup.collapse(Markup.fold(q))
        return all.asSequence()
            .filter { it.visible }
            .filter {
                when (f) {
                    1 -> it.status == Book.READING
                    2 -> it.status == Book.NEW
                    3 -> it.status == Book.DONE
                    else -> true
                }
            }
            .filter { needle.isEmpty() || Markup.fold(it.title + " " + it.author).contains(needle) }
            .let { seq ->
                when (s) {
                    Prefs.Sort.RECENT -> seq.sortedWith(compareByDescending<Book> { it.opened }.thenByDescending { it.added })
                    Prefs.Sort.TITLE -> seq.sortedBy { Markup.fold(it.title) }
                    Prefs.Sort.AUTHOR -> seq.sortedWith(compareBy<Book> { Markup.fold(it.author).ifEmpty { "￿" } }.thenBy { Markup.fold(it.title) })
                    Prefs.Sort.ADDED -> seq.sortedByDescending { it.added }
                    Prefs.Sort.PROGRESS -> seq.sortedWith(compareByDescending<Book> { if (it.status == Book.READING) it.percent else -1.0 }.thenByDescending { it.opened })
                }
            }
            .toList()
    }

    private fun render(list: List<Book>?, v: Int, selectedAuthor: String?) {
        list ?: return
        val authors = v == 1 && selectedAuthor == null
        val groups = if (v == 1) Authors.group(list) else emptyList()
        val shown = when {
            v == 0 -> list
            selectedAuthor != null -> groups.firstOrNull { Authors.key(it.name) == selectedAuthor }?.books.orEmpty()
            else -> emptyList()
        }
        adapter.submitList(shown)
        authorAdapter.rows = if (authors) groups.map { g ->
            Row(g.name, subtitle = if (g.books.size > 1) "${g.books.size} livres" else "1 livre") { author.value = Authors.key(g.name) }
        } else emptyList()

        b.grid.visibility = if (authors) View.GONE else View.VISIBLE
        b.authors.visibility = if (authors) View.VISIBLE else View.GONE
        b.authorBar.visibility = if (selectedAuthor != null && v == 1) View.VISIBLE else View.GONE
        b.authorName.text = groups.firstOrNull { Authors.key(it.name) == selectedAuthor }?.name
        b.filterScroll.visibility = if (v == 0) View.VISIBLE else View.GONE

        val empty = if (authors) groups.isEmpty() else shown.isEmpty()
        val scanning = app.library.scanning.value
        val noFolders = app.prefs.folders.isEmpty()
        val anyVisible = app.userData.books.value.orEmpty().any { it.visible }
        b.empty.visibility = if (empty && !(scanning && !anyVisible && !noFolders)) View.VISIBLE else View.GONE
        when {
            noFolders && !anyVisible -> {
                b.emptyText.text = "Choisis le dossier où sont rangés tes livres EPUB, en mémoire interne ou sur la carte SD.\n\n" +
                    "Si la carte SD n'apparaît pas dans le sélecteur, ouvre son menu ⋮ et active « Afficher la carte SD »."
                b.emptyAction.text = "Choisir un dossier"
                b.emptyAction.visibility = View.VISIBLE
                b.emptyAction.setOnClickListener { main.chooseFolder() }
            }
            !anyVisible -> {
                b.emptyText.text = "Aucun livre EPUB trouvé dans tes dossiers."
                b.emptyAction.text = "Réglages"
                b.emptyAction.visibility = View.VISIBLE
                b.emptyAction.setOnClickListener { main.openTab(R.id.nav_settings) }
            }
            else -> {
                b.emptyText.text = if (query.value.isNotBlank()) "Aucun livre ne correspond à « ${query.value.trim()} »." else "Aucun livre dans cette catégorie."
                b.emptyAction.visibility = View.GONE
            }
        }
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

    private fun chooseSort() {
        val all = Prefs.Sort.entries
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Trier par")
            .setSingleChoiceItems(all.map { it.label }.toTypedArray(), all.indexOf(sort.value)) { d, i ->
                d.dismiss()
                app.prefs.sort = all[i]
                sort.value = all[i]
                b.grid.scrollToPosition(0)
            }
            .show()
    }

    /** Retour : d'abord l'auteur ouvert, puis la recherche. */
    override fun onBack(): Boolean = when {
        author.value != null -> { author.value = null; true }
        b.query.visibility == View.VISIBLE -> { toggleSearch(false); true }
        else -> false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}

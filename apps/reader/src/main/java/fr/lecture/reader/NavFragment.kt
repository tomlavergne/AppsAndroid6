package fr.lecture.reader

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import fr.lecture.databinding.FragmentListBinding
import fr.lecture.ui.Row
import fr.lecture.ui.RowAdapter
import java.text.DateFormat
import java.util.Date

/** Sommaire, marque-pages et notes du livre, en onglets. */
class NavFragment : Fragment() {
    private var _b: FragmentListBinding? = null
    private val b get() = _b!!
    private val reader get() = requireActivity() as ReaderActivity
    private val adapter = RowAdapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentListBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.back.setOnClickListener { reader.closeOverlay() }
        b.title.text = reader.book?.title
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.tabs.visibility = View.VISIBLE
        listOf("Sommaire", "Marque-pages", "Notes").forEach { b.tabs.addTab(b.tabs.newTab().setText(it)) }
        b.tabs.getTabAt(lastTab)?.select()
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) { lastTab = tab.position; render() }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        render()
    }

    private fun render() {
        when (lastTab) {
            0 -> renderToc()
            1 -> renderBookmarks()
            else -> renderNotes()
        }
        b.empty.visibility = if (adapter.rows.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun renderToc() {
        val book = reader.book ?: return
        val current = reader.spine
        val rows = if (book.toc.isNotEmpty()) {
            // Entrée courante : la dernière du sommaire qui commence au chapitre lu ou avant.
            val at = book.toc.indexOfLast { book.spineIndex(it.path) in 0..current }
            book.toc.mapIndexed { k, e ->
                Row(e.title, depth = e.depth, current = k == at) { go { reader.goToToc(e.path, e.anchor) } }
            }
        } else {
            book.spine.indices.map { i ->
                Row("Partie ${i + 1}", current = i == current) { go { reader.goToToc(book.spine[i].path, null) } }
            }
        }
        b.empty.text = "Ce livre n'a pas de sommaire."
        adapter.rows = rows
        val at = rows.indexOfFirst { it.current }
        if (at > 3) (b.list.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(at - 2, 0)
    }

    private fun renderBookmarks() {
        val book = reader.book ?: return
        b.empty.text = "Aucun marque-page.\n\nAffiche les barres en touchant le centre de la page, puis touche l'icône marque-page en haut à droite."
        adapter.rows = reader.bookmarks.map { m ->
            Row(
                m.snippet,
                subtitle = listOfNotNull(book.chapterTitle(m.spine), date(m.created)).joinToString(" · "),
                onLongClick = {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Supprimer ce marque-page ?")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Supprimer") { _, _ -> reader.deleteBookmark(m) { if (_b != null) render() } }
                        .show()
                },
            ) { go { reader.goToOffset(m.spine, m.pos) } }
        }
    }

    private fun renderNotes() {
        val book = reader.book ?: return
        b.empty.text = "Aucun surlignage ni note.\n\nAppuie longuement sur un mot pour sélectionner un passage, puis choisis « Surligner » ou « Note »."
        adapter.rows = reader.highlights.map { h ->
            Row(
                "« ${h.text} »",
                subtitle = h.note.ifEmpty { null }?.let { "✎ $it" } ?: book.chapterTitle(h.spine),
                barColor = ContextCompat.getColor(requireContext(), Highlights.colors.getOrElse(h.color) { Highlights.colors[0] }),
                onLongClick = {
                    Dialogs.highlight(requireContext(), h,
                        onColor = { c -> reader.updateHighlight(h, c, h.note); b.root.postDelayed({ if (_b != null) render() }, 300) },
                        onNote = { Dialogs.editNote(requireContext(), h.note) { n -> reader.updateHighlight(h, h.color, n); b.root.postDelayed({ if (_b != null) render() }, 300) } },
                        onDelete = { reader.deleteHighlight(h) { if (_b != null) render() } },
                    )
                },
            ) { go { reader.goToOffset(h.spine, h.start) } }
        }
    }

    private fun go(action: () -> Unit) {
        reader.closeOverlay()
        action()
    }

    private fun date(t: Long) = if (t > 0) DateFormat.getDateInstance(DateFormat.SHORT).format(Date(t)) else null

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    companion object {
        private var lastTab = 0
    }
}

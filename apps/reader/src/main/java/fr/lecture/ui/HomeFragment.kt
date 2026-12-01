package fr.lecture.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import fr.lecture.App
import fr.lecture.MainActivity
import fr.lecture.R
import fr.lecture.data.Book
import fr.lecture.databinding.FragmentHomeBinding
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Onglet Accueil : le livre en cours à reprendre, puis les autres livres commencés et les
 * derniers ajoutés.
 */
class HomeFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentHomeBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    private val reading by lazy { BookAdapter(main::openBook, main::bookMenu, widthDp = 104) }
    private val recent by lazy { BookAdapter(main::openBook, main::bookMenu, widthDp = 104) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentHomeBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.reading.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        b.reading.adapter = reading
        b.recent.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        b.recent.adapter = recent

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { app.userData.books.collect { render(it) } }
                launch { app.library.scanning.collect { render(app.userData.books.value) } }
            }
        }
    }

    private fun render(all: List<Book>?) {
        all ?: return
        val books = all.filter { it.visible }
        val started = books.filter { it.status == Book.READING }.sortedByDescending { it.opened }
        val current = started.firstOrNull()
        val others = started.drop(1)
        val added = books.sortedByDescending { it.added }.filter { it != current }.take(12)

        // Livre à reprendre
        b.resume.visibility = if (current != null) View.VISIBLE else View.GONE
        if (current != null) {
            b.resumeTitle.text = current.title
            b.resumeAuthor.text = current.author
            b.resumeAuthor.visibility = if (current.author.isEmpty()) View.GONE else View.VISIBLE
            val pct = (current.percent * 100).roundToInt()
            b.resumeChapter.text = listOf(current.chapter, "$pct %").filter { it.isNotEmpty() }.joinToString(" · ")
            b.resumeProgress.progress = (current.percent * 1000).roundToInt()
            b.resumePlaceholder.text = current.title
            app.covers.load(b.resumeCover, current.key) { found ->
                b.resumePlaceholder.visibility = if (found) View.INVISIBLE else View.VISIBLE
            }
            b.resumeButton.setOnClickListener { main.openBook(current) }
            b.resume.setOnClickListener { main.openBook(current) }
        }

        reading.submitList(others)
        b.readingLabel.visibility = if (others.isEmpty()) View.GONE else View.VISIBLE
        b.reading.visibility = b.readingLabel.visibility
        recent.submitList(added)
        b.recentLabel.text = if (current == null && others.isEmpty()) "Tes livres" else "Ajoutés récemment"
        b.recentLabel.visibility = if (added.isEmpty()) View.GONE else View.VISIBLE
        b.recent.visibility = b.recentLabel.visibility

        // Bibliothèque vide
        val empty = books.isEmpty()
        val scanning = app.library.scanning.value
        val noFolders = app.prefs.folders.isEmpty()
        b.content.visibility = if (empty) View.GONE else View.VISIBLE
        b.empty.visibility = if (empty && !(scanning && !noFolders)) View.VISIBLE else View.GONE
        if (noFolders) {
            b.emptyText.text = "Bienvenue ! Choisis le dossier où sont rangés tes livres EPUB, en mémoire interne ou sur la carte SD.\n\n" +
                "Si la carte SD n'apparaît pas dans le sélecteur, ouvre son menu ⋮ et active « Afficher la carte SD »."
            b.emptyAction.text = "Choisir un dossier"
            b.emptyAction.setOnClickListener { main.chooseFolder() }
        } else {
            b.emptyText.text = "Aucun livre EPUB trouvé dans tes dossiers."
            b.emptyAction.text = "Réglages"
            b.emptyAction.setOnClickListener { main.openTab(R.id.nav_settings) }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}

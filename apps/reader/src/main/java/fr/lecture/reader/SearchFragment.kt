package fr.lecture.reader

import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.graphics.ColorUtils
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import fr.lecture.databinding.FragmentListBinding
import fr.lecture.epub.Search
import fr.lecture.ui.Row
import fr.lecture.ui.RowAdapter
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Recherche dans tout le livre, sans tenir compte des accents ni de la casse. */
class SearchFragment : Fragment() {
    private var _b: FragmentListBinding? = null
    private val b get() = _b!!
    private val reader get() = requireActivity() as ReaderActivity
    private val adapter = RowAdapter()
    private var job: Job? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentListBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.back.setOnClickListener { hideKeyboard(); reader.closeOverlay() }
        b.title.visibility = View.GONE
        b.query.visibility = View.VISIBLE
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.clear.setOnClickListener { b.query.setText("") }

        b.query.setText(reader.lastQuery)
        if (reader.lastHits.isNotEmpty()) show(reader.lastQuery, reader.lastHits)
        b.query.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { run(0); hideKeyboard(); true } else false
        }
        b.query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                b.clear.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                run(450)
            }
        })
        b.clear.visibility = if (reader.lastQuery.isEmpty()) View.GONE else View.VISIBLE
        if (reader.lastQuery.isEmpty()) {
            b.query.requestFocus()
            b.query.post { imm()?.showSoftInput(b.query, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    private fun run(delayMs: Long) {
        val q = b.query.text.toString().trim()
        job?.cancel()
        if (q.length < 2) {
            reader.lastQuery = q
            reader.lastHits = emptyList()
            adapter.rows = emptyList()
            b.status.visibility = View.GONE
            b.empty.visibility = View.GONE
            return
        }
        if (q == reader.lastQuery && reader.lastHits.isNotEmpty()) return
        val book = reader.book ?: return
        job = viewLifecycleOwner.lifecycleScope.launch {
            delay(delayMs)
            b.status.visibility = View.VISIBLE
            b.status.text = "Recherche…"
            val hits = withContext(Dispatchers.Default) {
                val ctx = coroutineContext
                Search.find(book, q, cancelled = { !ctx.isActive })
            }
            ensureActive()
            reader.lastQuery = q
            reader.lastHits = hits
            show(q, hits)
        }
    }

    private fun show(q: String, hits: List<Search.Hit>) {
        val book = reader.book ?: return
        val accent = Accent.primary(requireContext())
        b.status.visibility = View.VISIBLE
        b.status.text = when {
            hits.isEmpty() -> "Aucun résultat pour « $q »"
            hits.size >= 500 -> "Plus de 500 résultats : affine ta recherche"
            hits.size == 1 -> "1 résultat"
            else -> "${hits.size} résultats"
        }
        adapter.rows = hits.map { h ->
            val text = SpannableString(h.snippet).apply {
                setSpan(StyleSpan(Typeface.BOLD), h.matchStart, h.matchEnd, 0)
                setSpan(BackgroundColorSpan(ColorUtils.setAlphaComponent(accent, 70)), h.matchStart, h.matchEnd, 0)
            }
            Row(text, subtitle = book.chapterTitle(h.spine) ?: "Partie ${h.spine + 1}") {
                hideKeyboard()
                reader.closeOverlay()
                reader.goToHit(h)
            }
        }
        b.empty.visibility = View.GONE
    }

    private fun imm() = requireContext().getSystemService(InputMethodManager::class.java)

    private fun hideKeyboard() {
        imm()?.hideSoftInputFromWindow(b.query.windowToken, 0)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        job?.cancel()
        _b = null
    }
}

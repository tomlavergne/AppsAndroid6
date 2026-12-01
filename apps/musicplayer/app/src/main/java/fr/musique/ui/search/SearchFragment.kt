package fr.musique.ui.search

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.musique.MainActivity
import fr.musique.MainViewModel
import fr.musique.data.Library
import fr.musique.data.Track
import fr.musique.databinding.FragmentSearchBinding
import fr.musique.ui.DetailFragment
import fr.musique.ui.common.Row
import fr.musique.ui.common.RowActions
import fr.musique.ui.common.RowsAdapter
import fr.musique.ui.common.TrackSelection
import fr.musique.ui.common.TrackSwipe
import fr.musique.ui.common.trackRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class SearchFragment : Fragment() {
    private var _b: FragmentSearchBinding? = null
    private val b get() = _b!!
    private val vm: MainViewModel by activityViewModels()
    private val main get() = requireActivity() as MainActivity
    private val query = MutableStateFlow("")
    private var tracks: List<Track> = emptyList()
    private lateinit var selection: TrackSelection

    /** Index de recherche : texte normalisé (sans accents) par titre, recalculé avec la bibliothèque. */
    private var index: Pair<Library, List<String>>? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentSearchBinding.inflate(inflater, container, false)
        return b.root
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val adapter = RowsAdapter(RowActions(
            onTrack = { if (selection.active) selection.toggle(it) else vm.player.play(tracks, it.index) },
            onTrackMenu = { main.trackMenu(it.track) },
            onTrackLongClick = { hideKeyboard(); selection.toggle(it) },
            onAlbum = { main.push(DetailFragment.album(it.key)) },
            onArtist = { main.push(DetailFragment.artist(it.key)) },
        ))
        selection = TrackSelection(adapter) { main.onSelectionChanged(it) }
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        TrackSwipe(requireContext(), adapter, { !selection.active }, main.swipePlayNext(), main.swipeQueue()).attach(b.list)
        b.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })
        b.query.doAfterTextChanged { query.value = it?.toString().orEmpty() }
        b.query.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { hideKeyboard(); true } else false
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(query.debounce(150), vm.library) { q, lib -> q to lib }
                    .map { (q, lib) -> search(q.trim(), lib) }
                    .flowOn(Dispatchers.Default)
                    .combine(vm.player.state.distinctUntilChangedBy { it.path to it.isPlaying }) { r, _ -> r }
                    .combine(vm.likedSet) { r, _ -> r }
                    .collect { r ->
                        tracks = r.tracks
                        val rows = mutableListOf<Row>()
                        if (r.artists.isNotEmpty()) {
                            rows += Row.Section("Artistes")
                            r.artists.forEach { rows += Row.ArtistLine(it) }
                        }
                        if (r.albums.isNotEmpty()) {
                            rows += Row.Section("Albums")
                            r.albums.forEach { rows += Row.AlbumLine(it) }
                        }
                        if (r.tracks.isNotEmpty()) {
                            rows += Row.Section("Titres")
                            rows += trackRows(r.tracks, vm.player.state.value.path, vm.likedSet.value, vm.player.state.value.isPlaying)
                        }
                        adapter.submitList(rows)
                        selection.prune()
                        b.empty.text = when {
                            r.query.isEmpty() -> "Cherche parmi tes titres, artistes et albums."
                            rows.isEmpty() -> "Aucun résultat pour « ${r.query} »"
                            else -> ""
                        }
                        b.empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                    }
            }
        }
    }

    private class Result(
        val query: String,
        val tracks: List<Track>,
        val albums: List<fr.musique.data.Album>,
        val artists: List<fr.musique.data.Artist>,
    )

    private fun search(q: String, lib: Library?): Result {
        if (q.isEmpty() || lib == null) return Result(q, emptyList(), emptyList(), emptyList())
        val words = Library.norm(q).split(' ').filter { it.isNotBlank() }
        val idx = index?.takeIf { it.first === lib }?.second
            ?: lib.tracks.map { Library.norm("${it.title} ${it.artist} ${it.album} ${it.albumArtist}") }
                .also { index = lib to it }
        val tracks = lib.tracks.filterIndexed { i, _ -> words.all { w -> idx[i].contains(w) } }
            .sortedWith(compareBy<Track> { if (Library.norm(it.title).startsWith(words.first())) 0 else 1 }
                .thenBy(Library.collator) { it.title })
            .take(200)
        val albums = lib.albums.filter { a -> words.all { Library.norm("${a.title} ${a.artist}").contains(it) } }.take(12)
        val artists = lib.artists.filter { a -> words.all { Library.norm(a.name).contains(it) } }.take(8)
        return Result(q, tracks, albums, artists)
    }

    private fun hideKeyboard() {
        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(b.query.windowToken, 0)
        b.query.clearFocus()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden && _b != null) hideKeyboard()
        if (hidden && ::selection.isInitialized) selection.clearSelection()
    }

    override fun onDestroyView() {
        if (::selection.isInitialized) selection.clearSelection()
        super.onDestroyView()
        _b = null
    }
}

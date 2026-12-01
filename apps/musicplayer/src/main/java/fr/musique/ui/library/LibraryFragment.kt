package fr.musique.ui.library

import android.os.Bundle
import android.os.Parcelable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.tabs.TabLayout
import fr.musique.MainActivity
import fr.musique.MainViewModel
import fr.musique.data.Library
import fr.musique.data.Track
import fr.musique.databinding.FragmentLibraryBinding
import fr.musique.ui.DetailFragment
import fr.musique.ui.common.Fmt
import fr.musique.ui.common.Row
import fr.musique.ui.common.RowActions
import fr.musique.ui.common.RowsAdapter
import fr.musique.ui.common.TrackSelection
import fr.musique.ui.common.TrackSwipe
import fr.musique.ui.common.trackRows
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

class LibraryFragment : Fragment() {
    private var _b: FragmentLibraryBinding? = null
    private val b get() = _b!!
    private val vm: MainViewModel by activityViewModels()
    private val main get() = requireActivity() as MainActivity

    private var tab = 0
    private val scroll = HashMap<Int, Parcelable?>()
    private var tracks: List<Track> = emptyList()
    private lateinit var adapter: RowsAdapter
    private lateinit var selection: TrackSelection

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentLibraryBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        tab = savedInstanceState?.getInt("tab") ?: 0
        adapter = RowsAdapter(RowActions(
            onTrack = { if (selection.active) selection.toggle(it) else vm.player.play(tracks, it.index) },
            onTrackMenu = { main.trackMenu(it.track) },
            onTrackLongClick = { selection.toggle(it) },
            onAlbum = { main.push(DetailFragment.album(it.key)) },
            onArtist = { main.push(DetailFragment.artist(it.key)) },
            onFolder = { main.push(DetailFragment.folder(it.path)) },
            onPlayAll = { shuffle -> vm.player.play(tracks, 0, shuffle) },
        ))
        selection = TrackSelection(adapter) { main.onSelectionChanged(it) }
        b.list.layoutManager = GridLayoutManager(requireContext(), 2).apply { spanSizeLookup = adapter.spanLookup }
        b.list.adapter = adapter
        // Glisser un titre : droite = lire ensuite, gauche = ajouter à la file
        TrackSwipe(requireContext(), adapter, { !selection.active }, main.swipePlayNext(), main.swipeQueue()).attach(b.list)
        b.list.setHasFixedSize(true)

        listOf("Titres", "Albums", "Artistes", "Dossiers").forEach { b.tabLayout.addTab(b.tabLayout.newTab().setText(it)) }
        b.tabLayout.getTabAt(tab)?.select()
        b.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                selection.clearSelection()
                scroll[tab] = b.list.layoutManager?.onSaveInstanceState()
                tab = t.position
                b.sort.visibility = if (tab == 0) View.VISIBLE else View.INVISIBLE
                render(restore = true)
            }
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) { b.list.smoothScrollToPosition(0) }
        })
        b.sort.visibility = if (tab == 0) View.VISIBLE else View.INVISIBLE
        b.sort.setOnClickListener { chooseSort() }
        b.settings.setOnClickListener { main.openSettings() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    vm.library,
                    vm.player.state.distinctUntilChangedBy { it.path to it.isPlaying },
                    vm.likedSet,
                ) { _, _, _ -> }.collect { render() }
            }
        }
    }

    private fun render(restore: Boolean = false) {
        val lib = vm.library.value
        val playing = vm.player.state.value.path
        val rows: List<Row> = when {
            lib == null -> emptyList()
            lib.tracks.isEmpty() -> listOf(Row.Empty("Aucun MP3 trouvé.\nCopie ta musique sur le téléphone ou la carte SD, puis reviens ici."))
            tab == 0 -> {
                tracks = lib.sorted(vm.prefs.sort)
                val total = Fmt.count(tracks.size, "titre", "titres") + " · " + Fmt.total(tracks.sumOf { it.duration })
                listOf(Row.PlayAll(total)) + trackRows(tracks, playing, vm.likedSet.value, vm.player.state.value.isPlaying)
            }
            tab == 1 -> lib.albums.map { Row.AlbumCell(it) }
            tab == 2 -> lib.artists.map { Row.ArtistLine(it) }
            else -> lib.folders.map { Row.FolderLine(it) }
        }
        adapter.submitList(rows) {
            selection.prune()
            if (restore) {
                val state = scroll[tab]
                if (state != null) b.list.layoutManager?.onRestoreInstanceState(state) else b.list.scrollToPosition(0)
            }
        }
    }

    private fun chooseSort() {
        val sorts = Library.Sort.entries
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Trier les titres par")
            .setSingleChoiceItems(sorts.map { it.label }.toTypedArray(), sorts.indexOf(vm.prefs.sort)) { d, i ->
                vm.prefs.sort = sorts[i]
                render()
                b.list.scrollToPosition(0)
                d.dismiss()
            }
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden && ::selection.isInitialized) selection.clearSelection()
    }

    override fun onDestroyView() {
        if (::selection.isInitialized) selection.clearSelection()
        super.onDestroyView()
        _b = null
    }
}

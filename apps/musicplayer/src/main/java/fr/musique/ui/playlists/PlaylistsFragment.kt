package fr.musique.ui.playlists

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import fr.musique.MainActivity
import fr.musique.MainViewModel
import fr.musique.R
import fr.musique.databinding.FragmentPlaylistsBinding
import fr.musique.ui.DetailFragment
import fr.musique.ui.common.Fmt
import fr.musique.ui.common.Row
import fr.musique.ui.common.RowActions
import fr.musique.ui.common.RowsAdapter
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class PlaylistsFragment : Fragment() {
    private var _b: FragmentPlaylistsBinding? = null
    private val b get() = _b!!
    private val vm: MainViewModel by activityViewModels()
    private val main get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentPlaylistsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val adapter = RowsAdapter(RowActions(onPlaylist = { key ->
            main.push(
                when (key) {
                    "liked" -> DetailFragment.liked()
                    "recent" -> DetailFragment.recent()
                    else -> DetailFragment.playlist(key.toLong())
                }
            )
        }))
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.add.setOnClickListener {
            DetailFragment.promptName(requireContext(), "Nouvelle playlist") { name ->
                vm.userData.createPlaylist(name) { id -> main.push(DetailFragment.playlist(id)) }
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(vm.library, vm.userData.playlists, vm.likedTracks, vm.recentTracks) { _, playlists, liked, recent ->
                    buildList {
                        add(Row.PlaylistLine("liked", "Titres likés", Fmt.count(liked.size, "titre", "titres"), liked, R.drawable.liked_tile))
                        add(Row.PlaylistLine("recent", "Récemment écoutés", Fmt.count(recent.size, "titre", "titres"), recent, R.drawable.recent_tile))
                        if (playlists.isNotEmpty()) add(Row.Section("Mes playlists"))
                        playlists.forEach { p ->
                            val ts = vm.tracksOf(p)
                            add(Row.PlaylistLine(p.id.toString(), p.name, "Playlist · " + Fmt.count(ts.size, "titre", "titres"), ts))
                        }
                        if (playlists.isEmpty()) add(Row.Empty("Crée ta première playlist avec +\nou depuis le menu ⋮ d'un titre."))
                    }
                }.collect { adapter.submitList(it) }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}

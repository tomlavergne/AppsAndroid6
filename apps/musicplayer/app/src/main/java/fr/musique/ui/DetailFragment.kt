package fr.musique.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.musique.MainActivity
import fr.musique.MainViewModel
import fr.musique.R
import fr.musique.data.Track
import fr.musique.databinding.FragmentDetailBinding
import fr.musique.databinding.ItemDetailHeaderBinding
import fr.musique.ui.common.Fmt
import fr.musique.ui.common.Row
import fr.musique.ui.common.RowActions
import fr.musique.ui.common.RowsAdapter
import fr.musique.ui.common.SwipeAction
import fr.musique.ui.common.TrackSelection
import fr.musique.ui.common.TrackSwipe
import fr.musique.ui.common.trackRows
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch

/** Liste de titres : album, artiste, dossier, playlist, titres likés ou récemment écoutés. */
class DetailFragment : Fragment() {
    private var _b: FragmentDetailBinding? = null
    private val b get() = _b!!
    private val vm: MainViewModel by activityViewModels()
    private val main get() = requireActivity() as MainActivity

    private val kind get() = requireArguments().getString("kind")!!
    private val key get() = requireArguments().getString("key")!!
    private val playlistId get() = if (kind == KIND_PLAYLIST) key.toLong() else -1L

    private var tracks: List<Track> = emptyList()
    private lateinit var rows: RowsAdapter
    private lateinit var header: HeaderAdapter
    private lateinit var selection: TrackSelection
    private var touchHelper: ItemTouchHelper? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentDetailBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.back.setOnClickListener { parentFragmentManager.popBackStack() }
        header = HeaderAdapter()
        rows = RowsAdapter(RowActions(
            onTrack = { if (selection.active) selection.toggle(it) else vm.player.play(tracks, it.index) },
            onTrackMenu = { main.trackMenu(it.track, playlistId, it.index) },
            onTrackLongClick = { selection.toggle(it) },
            onStartDrag = { touchHelper?.startDrag(it) },
        ))
        selection = TrackSelection(rows) { main.onSelectionChanged(it) }
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = ConcatAdapter(header, rows)
        b.list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                val first = lm.findViewByPosition(0)
                val hidden = lm.findFirstVisibleItemPosition() > 0 || (first != null && first.bottom < first.height / 3)
                b.barTitle.animate().alpha(if (hidden) 1f else 0f).setDuration(120).start()
            }
        })
        setupSwipe()
        if (kind == KIND_PLAYLIST || kind == KIND_RECENT) {
            b.more.visibility = View.VISIBLE
            b.more.setOnClickListener { moreMenu() }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(
                    vm.library, vm.player.state.distinctUntilChangedBy { it.path to it.isPlaying }, vm.likedSet,
                    vm.userData.playlists, vm.recentTracks,
                ) { _, _, _, _, _ -> }.collect { render() }
            }
        }
    }

    private class Content(
        val title: String,
        val subtitle: String,
        val tracks: List<Track>,
        val numbered: Boolean = false,
        val icon: Int = 0,
        val mosaic: Boolean = false,
        val editable: Boolean = false,
        val rowSubtitle: (Track) -> String = { "${it.artist} · ${it.album}" },
    )

    private fun content(): Content? {
        val lib = vm.library.value ?: return null
        return when (kind) {
            KIND_ALBUM -> lib.album(key)?.let { a ->
                Content(a.title, a.artist, a.tracks, numbered = true, editable = true, rowSubtitle = { it.artist })
            }
            KIND_ARTIST -> lib.artist(key)?.let { a ->
                Content(a.name, Fmt.count(a.albumCount, "album", "albums"), a.tracks, rowSubtitle = { it.album })
            }
            KIND_FOLDER -> lib.folder(key)?.let { f ->
                Content(f.name, f.path.substringBeforeLast('/'), f.tracks, editable = true)
            }
            KIND_PLAYLIST -> vm.userData.playlists.value.firstOrNull { it.id == playlistId }?.let { p ->
                Content(p.name, "Playlist", vm.tracksOf(p), mosaic = true)
            }
            KIND_LIKED -> Content("Titres likés", "Playlist automatique", vm.likedTracks.value, icon = R.drawable.liked_tile)
            KIND_RECENT -> Content("Récemment écoutés", "Les 100 derniers titres", vm.recentTracks.value, icon = R.drawable.recent_tile)
            else -> null
        }
    }

    private fun render() {
        val c = content()
        if (c == null) {
            // Album vidé après une édition, playlist supprimée… : on revient en arrière.
            if (vm.library.value != null && isResumed) parentFragmentManager.popBackStack()
            return
        }
        tracks = c.tracks
        b.barTitle.text = c.title
        header.content = c
        header.notifyItemChanged(0)
        val list: List<Row> = if (tracks.isEmpty()) {
            listOf(Row.Empty(if (kind == KIND_PLAYLIST) "Playlist vide.\nAjoute des titres avec le menu ⋮ d'un morceau." else "Aucun titre."))
        } else {
            trackRows(tracks, vm.player.state.value.path, vm.likedSet.value, vm.player.state.value.isPlaying, c.rowSubtitle, c.numbered, kind == KIND_PLAYLIST)
        }
        rows.submitList(list)
        selection.prune()
    }

    private inner class HeaderAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var content: Content? = null
        override fun getItemCount() = 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            object : RecyclerView.ViewHolder(ItemDetailHeaderBinding.inflate(layoutInflater, parent, false).root) {}

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val c = content ?: return
            val h = ItemDetailHeaderBinding.bind(holder.itemView)
            h.title.text = c.title
            h.subtitle.text = c.subtitle
            val year = if (kind == KIND_ALBUM) c.tracks.maxOfOrNull { it.year }?.takeIf { it > 0 }?.let { "$it · " } ?: "" else ""
            h.info.text = year + Fmt.count(c.tracks.size, "titre", "titres") + " · " + Fmt.total(c.tracks.sumOf { it.duration })
            val art = vm.app.art
            when {
                c.icon != 0 -> h.art.setImageResource(c.icon)
                c.mosaic -> art.loadMosaic(h.art, c.tracks, 200)
                else -> art.load(h.art, c.tracks.firstOrNull(), 200)
            }
            val empty = c.tracks.isEmpty()
            h.play.isEnabled = !empty
            h.shuffle.isEnabled = !empty
            h.play.setOnClickListener { vm.player.play(tracks, 0, false) }
            h.shuffle.setOnClickListener { vm.player.play(tracks, 0, true) }
            h.edit.visibility = if (c.editable) View.VISIBLE else View.GONE
            h.edit.setOnClickListener { main.editTags(tracks.map { it.path }) }
        }
    }

    // ---------------------------------------------------------------- playlists

    /**
     * Glisser un titre : droite = lire ensuite ; gauche = ajouter à la file, ou retirer de la playlist.
     * Dans une playlist, la poignée ≡ réordonne aussi les titres.
     */
    private fun setupSwipe() {
        val playlist = kind == KIND_PLAYLIST
        val left = if (playlist) SwipeAction(R.drawable.ic_delete, "Retirer", danger = true, keep = false) { r, pos ->
            rows.removeAt(pos)
            commitOrder()
            main.snack("« ${r.track.title} » retiré de la playlist")
        } else main.swipeQueue()
        touchHelper = TrackSwipe(
            requireContext(), rows, { !selection.active }, main.swipePlayNext(), left,
            drag = playlist, onDrop = ::commitOrder,
        ).attach(b.list)
    }

    private fun commitOrder() {
        val paths = rows.currentList.filterIsInstance<Row.TrackRow>().map { it.track.path }
        vm.userData.setPlaylistTracks(playlistId, paths)
    }

    private fun moreMenu() {
        if (kind == KIND_RECENT) {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Effacer l'historique d'écoute ?")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Effacer") { _, _ -> vm.userData.clearHistory() }
                .show()
            return
        }
        val p = vm.userData.playlists.value.firstOrNull { it.id == playlistId } ?: return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(p.name)
            .setItems(arrayOf("Renommer", "Ajouter à la file d'attente", "Supprimer la playlist")) { _, i ->
                when (i) {
                    0 -> promptName(requireContext(), "Renommer la playlist", p.name) { vm.userData.renamePlaylist(p.id, it) }
                    1 -> { vm.player.addToQueue(tracks); main.snack("Ajouté à la file d'attente") }
                    2 -> MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Supprimer « ${p.name} » ?")
                        .setMessage("Les fichiers ne sont pas supprimés.")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Supprimer") { _, _ -> vm.userData.deletePlaylist(p.id) }
                        .show()
                }
            }
            .show()
    }

    override fun onDestroyView() {
        if (::selection.isInitialized) selection.clearSelection()
        super.onDestroyView()
        touchHelper = null
        _b = null
    }

    companion object {
        const val KIND_ALBUM = "album"
        const val KIND_ARTIST = "artist"
        const val KIND_FOLDER = "folder"
        const val KIND_PLAYLIST = "playlist"
        const val KIND_LIKED = "liked"
        const val KIND_RECENT = "recent"

        private fun of(kind: String, key: String) = DetailFragment().apply { arguments = bundleOf("kind" to kind, "key" to key) }
        fun album(key: String) = of(KIND_ALBUM, key)
        fun artist(key: String) = of(KIND_ARTIST, key)
        fun folder(path: String) = of(KIND_FOLDER, path)
        fun playlist(id: Long) = of(KIND_PLAYLIST, id.toString())
        fun liked() = of(KIND_LIKED, "")
        fun recent() = of(KIND_RECENT, "")

        /** Boîte de saisie d'un nom (création / renommage de playlist). */
        fun promptName(ctx: android.content.Context, title: String, initial: String = "", onOk: (String) -> Unit) {
            val input = EditText(ctx).apply {
                setText(initial)
                setSelection(initial.length)
                hint = "Nom de la playlist"
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            val pad = (20 * ctx.resources.displayMetrics.density).toInt()
            val box = FrameLayout(ctx).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
            val dialog = MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setView(box)
                .setNegativeButton("Annuler", null)
                .setPositiveButton("OK") { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onOk) }
                .create()
            dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            dialog.show()
            input.requestFocus()
        }
    }
}

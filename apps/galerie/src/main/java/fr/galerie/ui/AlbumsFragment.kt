package fr.galerie.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.galerie.App
import fr.galerie.data.Album
import fr.galerie.data.Grouping
import fr.galerie.data.Media
import fr.galerie.databinding.FragmentAlbumsBinding
import fr.galerie.databinding.ItemAlbumBinding
import kotlinx.coroutines.launch

/** Les dossiers de photos : Appareil photo, Captures d'écran, puis les autres. */
class AlbumsFragment : Fragment() {
    private var _b: FragmentAlbumsBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val adapter = Adapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentAlbumsBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.list.layoutManager = GridLayoutManager(requireContext(), 2)
        b.list.adapter = adapter
        b.more.setOnClickListener { anchor ->
            PopupMenu(requireContext(), anchor).apply {
                menu.add(0, 1, 0, "Corbeille")
                menu.add(0, 2, 1, "Réglages")
                setOnMenuItemClickListener {
                    startActivity(Intent(requireContext(), if (it.itemId == 1) TrashActivity::class.java else SettingsActivity::class.java))
                    true
                }
            }.show()
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { app.library.collect { show(it) } }
        }
    }

    private fun show(all: List<Media>?) {
        val albums = Grouping.albums(all.orEmpty())
        adapter.submit(albums)
        b.empty.visibility = if (all != null && albums.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        var albums: List<Album> = emptyList()

        @android.annotation.SuppressLint("NotifyDataSetChanged")
        fun submit(list: List<Album>) {
            albums = list
            notifyDataSetChanged()
        }

        override fun getItemCount() = albums.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemAlbumBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun onBindViewHolder(h: Holder, position: Int) {
            val a = albums[position]
            val size = h.b.root.resources.displayMetrics.widthPixels / 2
            Thumbs.load(h.b.cover, Thumb.Store(a.cover), size.coerceAtMost(512))
            h.b.name.text = a.name
            h.b.count.text = a.count.toString()
            h.b.root.setOnClickListener { startActivity(AlbumActivity.intent(requireContext(), a.id, a.name)) }
        }
    }

    private class Holder(val b: ItemAlbumBinding) : RecyclerView.ViewHolder(b.root)
}

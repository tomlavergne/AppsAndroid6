package fr.galerie.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import fr.galerie.App
import fr.galerie.data.Grouping
import fr.galerie.data.Media
import fr.galerie.databinding.FragmentGridBinding
import kotlinx.coroutines.launch

/** Grille des photos par jour : toutes (onglet Photos) ou celles d'un album. */
class GridFragment : Fragment() {
    private var _b: FragmentGridBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val act get() = requireActivity() as BaseActivity

    private val bucket get() = requireArguments().getLong(ARG_BUCKET, ALL)
    private var items: List<Media> = emptyList()
    private var columns = 0
    private lateinit var adapter: GridAdapter
    private lateinit var layout: GridLayoutManager

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = adapter.clearSelection()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentGridBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val args = requireArguments()
        b.title.text = args.getString(ARG_TITLE)
        if (args.getBoolean(ARG_BACK)) {
            b.back.visibility = View.VISIBLE
            b.back.setOnClickListener { requireActivity().finish() }
        }
        b.more.setOnClickListener { menu(it) }

        adapter = GridAdapter(onOpen = { open(it) }, onSelection = { showSelection(it) })
        layout = GridLayoutManager(requireContext(), app.prefs.columns)
        b.grid.layoutManager = layout
        b.grid.adapter = adapter
        applyColumns()

        b.selectClose.setOnClickListener { adapter.clearSelection() }
        b.selectAll.setOnClickListener { adapter.selectAll() }
        b.selectShare.setOnClickListener { Actions.share(act, chosen()) }
        b.selectDelete.setOnClickListener { Actions.trash(act, chosen()) { adapter.clearSelection() } }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, back)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { app.library.collect { show(it) } }
        }
    }

    override fun onResume() {
        super.onResume()
        applyColumns()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden && adapter.selecting) adapter.clearSelection()
    }

    private fun applyColumns() {
        val c = app.prefs.columns
        if (c == columns) return
        columns = c
        layout.spanCount = c
        layout.spanSizeLookup = adapter.spans(c)
        adapter.setColumns(b.grid, c)
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    private fun show(all: List<Media>?) {
        items = if (bucket == ALL) all.orEmpty() else all.orEmpty().filter { it.bucketId == bucket }
        adapter.submit(GridRow.of(Grouping.byDay(items, System.currentTimeMillis())))
        b.empty.visibility = if (all != null && items.isEmpty()) View.VISIBLE else View.GONE
        b.empty.text = if (bucket == ALL) "Aucune photo ni vidéo sur le téléphone" else "Cet album est vide"
        // Album vidé (tout mis à la corbeille) : on revient à la liste des albums.
        if (all != null && items.isEmpty() && bucket != ALL) requireActivity().finish()
    }

    private fun chosen(): List<Media> = items.filter { it.key in adapter.selected }

    private fun showSelection(keys: Set<String>) {
        val on = adapter.selecting
        back.isEnabled = on
        b.selectBar.visibility = if (on) View.VISIBLE else View.GONE
        b.bar.visibility = if (on) View.INVISIBLE else View.VISIBLE
        b.selectCount.text = when (keys.size) {
            0 -> "Sélection"
            else -> Grouping.count(chosen())
        }
    }

    private fun open(c: GridRow.Cell) {
        startActivity(ViewerActivity.intent(requireContext(), bucket, items[c.index].key))
    }

    private fun menu(anchor: View) {
        PopupMenu(requireContext(), anchor).apply {
            menu.add(0, 1, 0, "Corbeille")
            menu.add(0, 2, 1, "Réglages")
            setOnMenuItemClickListener {
                val cls = if (it.itemId == 1) TrashActivity::class.java else SettingsActivity::class.java
                startActivity(Intent(requireContext(), cls))
                true
            }
        }.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    companion object {
        const val ALL = -1L
        private const val ARG_BUCKET = "bucket"
        private const val ARG_TITLE = "title"
        private const val ARG_BACK = "back"

        fun create(bucket: Long, title: String, back: Boolean) = GridFragment().apply {
            arguments = Bundle().apply {
                putLong(ARG_BUCKET, bucket)
                putString(ARG_TITLE, title)
                putBoolean(ARG_BACK, back)
            }
        }
    }
}

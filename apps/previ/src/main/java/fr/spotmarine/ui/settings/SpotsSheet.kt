package fr.spotmarine.ui.settings

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.spotmarine.MainActivity
import fr.spotmarine.MainViewModel
import fr.spotmarine.data.Spot
import fr.spotmarine.databinding.ItemSpotManageBinding
import fr.spotmarine.databinding.SheetSpotsBinding
import fr.spotmarine.ui.FullScreenSheet
import fr.spotmarine.ui.spots.SearchSpotDialog
import fr.spotmarine.util.Nav
import fr.spotmarine.util.Tides
import kotlinx.coroutines.launch

/** Liste des favoris : glisser pour réordonner, toucher pour modifier. */
class SpotsSheet : FullScreenSheet() {
    private val vm: MainViewModel by activityViewModels()
    private var b: SheetSpotsBinding? = null
    private var spots: MutableList<Spot> = mutableListOf()
    private val adapter = Adapter()
    private lateinit var touch: ItemTouchHelper
    private var dragging = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        SheetSpotsBinding.inflate(inflater, container, false).also { b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = b!!
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled() = false // on ne déplace que par la poignée ≡
            override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
                val a = from.bindingAdapterPosition; val c = to.bindingAdapterPosition
                spots.add(c, spots.removeAt(a))
                adapter.notifyItemMoved(a, c)
                dragging = true
                vm.moveSpot(a, c)
                return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) = Unit
            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                dragging = false
            }
        })
        touch.attachToRecyclerView(b.list)
        b.add.setOnClickListener { (activity as? MainActivity)?.let { SearchSpotDialog.show(it) } }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.favoritesVersion.collect {
                    if (dragging) return@collect // la liste locale est déjà à jour pendant le glisser
                    spots = vm.prefs.favorites.toMutableList()
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    override fun onDestroyView() { super.onDestroyView(); b = null }

    private inner class VH(val v: ItemSpotManageBinding) : RecyclerView.ViewHolder(v.root)

    private inner class Adapter : RecyclerView.Adapter<VH>() {
        override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(ItemSpotManageBinding.inflate(layoutInflater, p, false))
        override fun getItemCount() = spots.size

        @SuppressLint("ClickableViewAccessibility")
        override fun onBindViewHolder(h: VH, pos: Int) {
            val s = spots[pos]
            h.v.name.text = s.name
            val port = when {
                s.tidePort == Tides.MODEL -> "modèle Open-Meteo"
                else -> Tides.portFor(s)?.name ?: "modèle Open-Meteo"
            }
            h.v.detail.text = "Face ${Nav.cardinal(s.facing.toDouble())} (${s.facing}°) · marée : $port"
            h.v.root.setOnClickListener {
                if (parentFragmentManager.findFragmentByTag("spotEditor") == null) {
                    SpotEditorSheet.newInstance(s.id).show(parentFragmentManager, "spotEditor")
                }
            }
            h.v.handle.setOnTouchListener { _, e ->
                if (e.actionMasked == MotionEvent.ACTION_DOWN) touch.startDrag(h)
                false
            }
        }
    }
}

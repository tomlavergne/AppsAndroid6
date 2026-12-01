package fr.spotmarine.ui.spots

import fr.spotmarine.util.Units
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.spotmarine.ui.FullScreenSheet
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.spotmarine.MainActivity
import fr.spotmarine.MainViewModel
import fr.spotmarine.data.Spot
import fr.spotmarine.data.SpotSummary
import fr.spotmarine.databinding.ItemFavoriteBinding
import fr.spotmarine.databinding.SheetFavoritesBinding
import fr.spotmarine.util.ColorScale
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.Tides
import fr.spotmarine.util.Nav
import kotlinx.coroutines.launch

/** Menu déroulant des favoris : état synthétique de chaque spot, bascule instantanée. */
class FavoritesSheet : FullScreenSheet() {
    private val vm: MainViewModel by activityViewModels()
    private var b: SheetFavoritesBinding? = null
    private var spots: List<Spot> = emptyList()
    private var summaries: List<SpotSummary>? = null
    private val adapter = Adapter()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View =
        SheetFavoritesBinding.inflate(inflater, container, false).also { b = it }.root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val b = b!!
        spots = vm.prefs.favorites
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.add.setOnClickListener {
            dismiss()
            (activity as? MainActivity)?.let { SearchSpotDialog.show(it) }
        }
        b.status.text = "Chargement des conditions…"
        viewLifecycleOwner.lifecycleScope.launch {
            val r = runCatching { vm.repo.summaries(spots) }
            r.getOrNull()?.let {
                summaries = it.data
                b.status.text = "Conditions ${Fmt.ago(it.fetchedAt)}" + if (it.error != null) " · hors-ligne" else ""
            } ?: run { b.status.text = "Conditions indisponibles hors-ligne" }
            adapter.notifyDataSetChanged()
        }
    }

    override fun onDestroyView() { super.onDestroyView(); b = null }

    private inner class VH(val v: ItemFavoriteBinding) : RecyclerView.ViewHolder(v.root)

    private inner class Adapter : RecyclerView.Adapter<VH>() {
        override fun onCreateViewHolder(p: ViewGroup, t: Int) = VH(ItemFavoriteBinding.inflate(layoutInflater, p, false))
        override fun getItemCount() = spots.size
        override fun onBindViewHolder(h: VH, pos: Int) {
            val s = spots[pos]
            val sum = summaries?.getOrNull(pos)
            h.v.name.text = s.name
            h.v.marker.visibility = if (s.id == vm.spot.value.id) View.VISIBLE else View.INVISIBLE
            if (sum == null) {
                h.v.detail.text = s.area
                h.v.wind.text = "—"
                h.v.wind.backgroundTintList = ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(requireContext(), fr.spotmarine.R.color.pill_empty))
                h.v.wind.setTextColor(Color.GRAY)
                h.v.arrow.visibility = View.INVISIBLE
            } else {
                val now = Fmt.nowSec()
                val rising = Tides.forSpot(s, null, now - 43200, now + 43200)?.let { fr.spotmarine.util.Tide.rising(it.events, now) }
                    ?: sum.tideRising
                val tide = when (rising) { true -> "marée ↗"; false -> "marée ↘"; null -> null }
                h.v.detail.text = listOfNotNull(
                    s.area,
                    "${Nav.cardinal(sum.dir)} raf. ${Units.n(sum.gust)}",
                    if (sum.waveH.isNaN()) null else "houle ${Fmt.one(sum.waveH)} m ${Fmt.int(sum.waveP)} s",
                    tide,
                ).joinToString(" · ")
                val c = ColorScale.WIND.color(sum.wind)
                h.v.wind.text = Units.n(sum.wind)
                h.v.wind.backgroundTintList = ColorStateList.valueOf(c)
                h.v.wind.setTextColor(ColorScale.onColor(c))
                h.v.arrow.visibility = if (sum.dir.isNaN()) View.INVISIBLE else View.VISIBLE
                h.v.arrow.rotation = ((sum.dir + 180) % 360).toFloat()
            }
            h.v.root.setOnClickListener { vm.select(s); dismiss() }
            h.v.root.setOnLongClickListener {
                if (spots.size <= 1) return@setOnLongClickListener true
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Retirer ${s.name} ?")
                    .setMessage("Les alertes associées à ce spot seront aussi supprimées.")
                    .setPositiveButton("Retirer") { _, _ ->
                        vm.removeFavorite(s)
                        spots = vm.prefs.favorites
                        summaries = null
                        notifyDataSetChanged()
                    }
                    .setNegativeButton("Annuler", null)
                    .show()
                true
            }
        }
    }
}

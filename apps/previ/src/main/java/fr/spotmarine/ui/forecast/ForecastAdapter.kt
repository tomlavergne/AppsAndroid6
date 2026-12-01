package fr.spotmarine.ui.forecast

import fr.spotmarine.R
import androidx.core.content.ContextCompat
import fr.spotmarine.util.Units
import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import fr.spotmarine.databinding.ItemForecastRowBinding
import fr.spotmarine.util.ColorScale
import fr.spotmarine.util.Fmt
import fr.spotmarine.util.Nav

class Row(
    val time: Long, val skyIcon: Int, val wind: Double, val gust: Double, val dir: Double,
    val waveH: Double, val waveP: Double, val tide: String, val tideStrong: Boolean, val past: Boolean,
)

class ForecastAdapter(private val onClick: (Row) -> Unit = {}) : RecyclerView.Adapter<ForecastAdapter.VH>() {
    var rows: List<Row> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    /** Heure affichée en haut de l'écran (mise en évidence), null = maintenant. */
    var selected: Long? = null
        set(v) { field = v; notifyDataSetChanged() }

    class VH(val b: ItemForecastRowBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemForecastRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(h: VH, pos: Int) {
        val r = rows[pos]
        val b = h.b
        val isSel = r.time == selected
        b.root.setBackgroundColor(
            when {
                isSel -> 0x3D4FD8EB // cyan translucide : heure détaillée en haut
                pos % 2 == 0 -> Color.TRANSPARENT
                else -> ContextCompat.getColor(b.root.context, R.color.row_alt)
            },
        )
        b.root.alpha = if (r.past && !isSel) 0.45f else 1f
        b.root.setOnClickListener { onClick(r) }
        b.hour.text = Fmt.h(r.time)
        if (r.skyIcon != 0) { b.sky.setImageResource(r.skyIcon); b.sky.visibility = View.VISIBLE } else b.sky.visibility = View.INVISIBLE
        pill(b.wind, r.wind)
        pill(b.gust, r.gust)
        if (r.dir.isNaN()) {
            b.arrow.visibility = View.INVISIBLE; b.dir.text = "—"
        } else {
            b.arrow.visibility = View.VISIBLE
            b.arrow.rotation = ((r.dir + 180) % 360).toFloat() // la flèche indique où va le vent
            b.dir.text = Nav.cardinal(r.dir)
        }
        b.swell.text = if (r.waveH.isNaN()) "—" else Fmt.one(r.waveH)
        b.period.text = if (r.waveP.isNaN()) "—" else "${Fmt.int(r.waveP)}s"
        b.tide.text = r.tide
        b.tide.setTypeface(null, if (r.tideStrong) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        b.root.contentDescription = "${Fmt.h(r.time)} : vent ${Units.w(r.wind)} ${Nav.cardinal(r.dir)}, " +
            "rafales ${Units.w(r.gust)}, houle ${Fmt.one(r.waveH)} mètres"
    }

    private fun pill(tv: android.widget.TextView, v: Double) {
        if (v.isNaN()) {
            tv.text = "—"; tv.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(tv.context, R.color.pill_empty)); tv.setTextColor(Color.GRAY)
        } else {
            val c = ColorScale.WIND.color(v)
            tv.text = Units.n(v)
            tv.backgroundTintList = ColorStateList.valueOf(c)
            tv.setTextColor(ColorScale.onColor(c))
        }
    }
}

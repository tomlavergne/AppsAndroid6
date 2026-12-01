package fr.lecture.ui

import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import fr.lecture.R
import fr.suite.core.ui.R as CoreR
import fr.lecture.databinding.ItemRowBinding
import fr.suite.core.ui.Accent

/** Ligne de liste simple : titre, sous-titre, retrait, barre de couleur. */
class Row(
    val title: CharSequence,
    val subtitle: CharSequence? = null,
    val depth: Int = 0,
    /** Élément courant (chapitre en cours) : en couleur d'accent. */
    val current: Boolean = false,
    val barColor: Int? = null,
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

class RowAdapter : RecyclerView.Adapter<RowAdapter.VH>() {
    class VH(val b: ItemRowBinding) : RecyclerView.ViewHolder(b.root)

    var rows: List<Row> = emptyList()
        set(v) {
            field = v
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: VH, position: Int) {
        val r = rows[position]
        val ctx = h.itemView.context
        val d = ctx.resources.displayMetrics.density
        h.b.rowTitle.text = r.title
        h.b.rowTitle.setTextColor(if (r.current) Accent.primary(ctx) else ContextCompat.getColor(ctx, CoreR.color.on_bg))
        h.b.rowTitle.setTypeface(null, if (r.current) Typeface.BOLD else Typeface.NORMAL)
        h.b.rowSubtitle.text = r.subtitle
        h.b.rowSubtitle.visibility = if (r.subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        h.b.bar.visibility = if (r.barColor != null) View.VISIBLE else View.GONE
        r.barColor?.let { h.b.bar.setBackgroundColor(it) }
        val start = ((if (r.barColor != null) 12 else 20) + 16 * r.depth.coerceAtMost(4)) * d
        h.b.texts.setPaddingRelative(start.toInt(), h.b.texts.paddingTop, 0, h.b.texts.paddingBottom)
        h.itemView.setOnClickListener { r.onClick() }
        h.itemView.setOnLongClickListener(r.onLongClick?.let { f -> View.OnLongClickListener { f(); true } })
    }
}

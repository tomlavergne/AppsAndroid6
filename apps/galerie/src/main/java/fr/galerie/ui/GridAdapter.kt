package fr.galerie.ui

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.galerie.data.Grouping
import fr.galerie.data.Media
import fr.galerie.data.Row
import fr.galerie.databinding.ItemHeaderBinding
import fr.galerie.databinding.ItemMediaBinding

/** Ligne affichée : en-tête, ou vignette d'index [index] dans la liste d'origine. */
sealed class GridRow {
    data class Header(val label: String) : GridRow()
    data class Cell(val key: String, val thumb: Thumb, val video: Boolean, val badge: String?, val index: Int) : GridRow()

    companion object {
        fun cell(m: Media, index: Int) = Cell(m.key, Thumb.Store(m), m.video, if (m.video) Grouping.duration(m.duration) else null, index)

        fun of(rows: List<Row>): List<GridRow> = rows.map {
            when (it) {
                is Row.Header -> Header(it.label)
                is Row.Item -> cell(it.media, it.index)
            }
        }
    }
}

/** Case carrée : la hauteur suit la largeur. */
class SquareFrame @JvmOverloads constructor(ctx: Context, attrs: AttributeSet? = null) : FrameLayout(ctx, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(widthMeasureSpec, widthMeasureSpec)
}

/**
 * Grille de vignettes avec en-têtes pleine largeur et sélection multiple.
 * Toucher : [onOpen] (ou bascule la sélection si elle est en cours) ; appui long : démarre la sélection.
 */
class GridAdapter(
    private val onOpen: (GridRow.Cell) -> Unit,
    private val onSelection: (Set<String>) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var rows: List<GridRow> = emptyList()
        private set
    val selected = LinkedHashSet<String>()
    var selecting = false
        private set

    /** Une sélection en cours (sélecteur multiple) commence d'emblée. */
    var alwaysSelecting = false
        set(v) { field = v; selecting = v }

    private var thumbSize = 256

    @SuppressLint("NotifyDataSetChanged")
    fun submit(newRows: List<GridRow>) {
        rows = newRows
        val keys = newRows.mapNotNullTo(HashSet()) { (it as? GridRow.Cell)?.key }
        if (selected.retainAll(keys)) {
            if (selected.isEmpty()) selecting = alwaysSelecting
            onSelection(selected)
        }
        notifyDataSetChanged()
    }

    val cells: List<GridRow.Cell> get() = rows.filterIsInstance<GridRow.Cell>()

    @SuppressLint("NotifyDataSetChanged")
    fun clearSelection() {
        selecting = alwaysSelecting
        selected.clear()
        onSelection(selected)
        notifyDataSetChanged()
    }

    @SuppressLint("NotifyDataSetChanged")
    fun selectAll() {
        selecting = true
        cells.forEach { selected += it.key }
        onSelection(selected)
        notifyDataSetChanged()
    }

    private fun toggle(c: GridRow.Cell, pos: Int) {
        if (!selected.remove(c.key)) selected += c.key
        selecting = alwaysSelecting || selected.isNotEmpty()
        onSelection(selected)
        if (selecting) notifyItemChanged(pos) else notifyItemRangeChanged(0, itemCount)
    }

    /** Les en-têtes prennent toute la largeur. */
    fun spans(columns: Int) = object : GridLayoutManager.SpanSizeLookup() {
        override fun getSpanSize(position: Int) = if (rows.getOrNull(position) is GridRow.Header) columns else 1
    }

    fun setColumns(rv: RecyclerView, columns: Int) {
        thumbSize = (rv.resources.displayMetrics.widthPixels / columns).coerceIn(96, 512)
    }

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = if (rows[position] is GridRow.Header) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return if (viewType == 0) HeaderHolder(ItemHeaderBinding.inflate(inf, parent, false)) else CellHolder(ItemMediaBinding.inflate(inf, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val r = rows[position]) {
            is GridRow.Header -> (holder as HeaderHolder).b.label.text = r.label
            is GridRow.Cell -> (holder as CellHolder).bind(r)
        }
    }

    class HeaderHolder(val b: ItemHeaderBinding) : RecyclerView.ViewHolder(b.root)

    inner class CellHolder(private val b: ItemMediaBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(c: GridRow.Cell) {
            Thumbs.load(b.image, c.thumb, thumbSize)
            b.badge.visibility = if (c.badge != null) View.VISIBLE else View.GONE
            b.badge.text = c.badge
            b.playIcon.visibility = if (c.video) View.VISIBLE else View.GONE
            val on = c.key in selected
            b.check.visibility = if (selecting) View.VISIBLE else View.GONE
            b.check.isActivated = on
            b.shade.visibility = if (on) View.VISIBLE else View.GONE
            val scale = if (on) 0.86f else 1f
            b.image.scaleX = scale; b.image.scaleY = scale
            b.root.contentDescription = if (c.video) "Vidéo" else "Photo"
            b.root.setOnClickListener {
                val pos = bindingAdapterPosition.takeIf { it >= 0 } ?: return@setOnClickListener
                if (selecting || alwaysSelecting) toggle(c, pos) else onOpen(c)
            }
            b.root.setOnLongClickListener {
                val pos = bindingAdapterPosition.takeIf { it >= 0 } ?: return@setOnLongClickListener false
                val was = selecting
                toggle(c, pos)
                if (!was && selecting) notifyItemRangeChanged(0, itemCount)
                true
            }
        }
    }
}

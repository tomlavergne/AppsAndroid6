package fr.carte.ui

import android.annotation.SuppressLint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import fr.carte.databinding.ItemRowBinding

/** Une ligne de liste : icône, titre, détail. */
data class Row(val icon: Int, val title: String, val detail: String, val tag: Any? = null)

/** Liste simple de [Row], avec appui et appui long. */
class RowAdapter(
    private val onClick: (Row) -> Unit,
    private val onLongClick: ((Row, View) -> Unit)? = null,
) : RecyclerView.Adapter<RowAdapter.Holder>() {
    var rows: List<Row> = emptyList()
        @SuppressLint("NotifyDataSetChanged")
        set(v) { field = v; notifyDataSetChanged() }

    class Holder(val b: ItemRowBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount() = rows.size

    override fun onBindViewHolder(h: Holder, position: Int) {
        val r = rows[position]
        h.b.icon.setImageResource(r.icon)
        h.b.title.text = r.title
        h.b.detail.text = r.detail
        h.b.detail.visibility = if (r.detail.isEmpty()) View.GONE else View.VISIBLE
        h.b.root.setOnClickListener { onClick(r) }
        val long = onLongClick
        if (long != null) h.b.root.setOnLongClickListener { long(r, it); true } else h.b.root.setOnLongClickListener(null)
    }
}

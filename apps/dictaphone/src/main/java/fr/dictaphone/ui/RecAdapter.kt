package fr.dictaphone.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import fr.dictaphone.data.Fmt
import fr.dictaphone.data.Rec
import fr.dictaphone.databinding.ItemRecBinding

/** Liste d'enregistrements : nom, date et taille (ou « Supprimé dans N jours »), durée, menu. */
class RecAdapter(
    private val onClick: (Rec) -> Unit,
    private val onMore: (Rec, View) -> Unit,
    private val sub: (Rec, Long) -> String = { r, now -> "${Fmt.date(r.created, now)} · ${Fmt.size(r.size)}" },
) : RecyclerView.Adapter<RecAdapter.H>() {
    var items: List<Rec> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    class H(val b: ItemRecBinding) : RecyclerView.ViewHolder(b.root)

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        H(ItemRecBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: H, position: Int) {
        val r = items[position]
        val now = System.currentTimeMillis()
        h.b.name.text = r.name
        h.b.sub.text = sub(r, now)
        h.b.duration.text = Fmt.duration(r.durationMs)
        h.b.root.setOnClickListener { onClick(r) }
        h.b.more.setOnClickListener { onMore(r, it) }
    }
}

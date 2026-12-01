package fr.epure.launcher.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import fr.epure.launcher.data.AppEntry
import fr.epure.launcher.databinding.ItemAppBinding

/** Grille d'apps (icône + nom), partagée par l'accueil et le tiroir. */
class AppAdapter(
    private val labelOf: (AppEntry) -> String,
    private val onClick: (AppEntry, View) -> Unit,
    private val onLongClick: (AppEntry, View) -> Unit,
) : RecyclerView.Adapter<AppAdapter.Holder>() {

    var items: MutableList<AppEntry> = mutableListOf()
        private set

    /** Taille des icônes en pixels (0 : celle de la mise en page) et texte agrandi en mode gants. */
    var iconPx = 0
    var largeText = false

    init {
        setHasStableIds(true)
    }

    fun submit(list: List<AppEntry>) {
        items = list.toMutableList()
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size
    override fun getItemId(position: Int) = items[position].key.hashCode().toLong()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: Holder, position: Int) {
        val app = items[position]
        if (iconPx > 0 && h.b.icon.layoutParams.width != iconPx) {
            h.b.icon.layoutParams = h.b.icon.layoutParams.apply {
                width = iconPx
                height = iconPx
            }
        }
        h.b.label.textSize = if (largeText) 13f else 12f
        h.b.icon.setImageBitmap(app.icon)
        h.b.label.text = labelOf(app)
        h.itemView.setOnClickListener { onClick(app, h.b.icon) }
        h.itemView.setOnLongClickListener { onLongClick(app, h.itemView); true }
    }

    class Holder(val b: ItemAppBinding) : RecyclerView.ViewHolder(b.root)
}

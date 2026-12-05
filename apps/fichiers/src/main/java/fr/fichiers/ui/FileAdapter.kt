package fr.fichiers.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import fr.fichiers.R
import fr.fichiers.data.Entry
import fr.fichiers.data.Fmt
import fr.fichiers.data.Kind

/** Fichiers et dossiers, en liste ou en grille ; appui long : sélection. */
class FileAdapter(
    private val onClick: (Entry) -> Unit,
    private val onLongClick: (Entry) -> Unit,
) : RecyclerView.Adapter<FileAdapter.H>() {
    var items: List<Entry> = emptyList()
        private set
    var grid = false
    /** Montrer le dossier parent sous le nom (recherche, récents, catégories). */
    var showFolder = false
    /** Sous-titre imposé (corbeille). */
    var subtitle: ((Entry) -> String)? = null
    val selected = LinkedHashSet<String>()

    fun submit(list: List<Entry>) {
        items = list
        selected.retainAll(list.map { it.path }.toSet())
        notifyDataSetChanged()
    }

    fun refreshSelection() = notifyItemRangeChanged(0, itemCount, PAYLOAD_SELECTION)

    class H(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.icon)
        val check: ImageView = v.findViewById(R.id.check)
        val name: TextView = v.findViewById(R.id.name)
        val sub: TextView = v.findViewById(R.id.sub)
    }

    override fun getItemCount() = items.size
    override fun getItemViewType(position: Int) = if (grid) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): H =
        H(LayoutInflater.from(parent.context).inflate(if (viewType == 1) R.layout.item_file_grid else R.layout.item_file, parent, false))

    override fun onBindViewHolder(h: H, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_SELECTION)) bindSelection(h, items[position]) else onBindViewHolder(h, position)
    }

    override fun onBindViewHolder(h: H, position: Int) {
        val e = items[position]
        val now = System.currentTimeMillis()
        h.name.text = e.name
        h.sub.text = subtitle?.invoke(e) ?: when {
            grid -> if (e.dir) count(e) else Fmt.size(e.size)
            showFolder -> "${e.path.substringBeforeLast('/').substringAfterLast('/')} · ${if (e.dir) "dossier" else Fmt.size(e.size)}"
            e.dir -> "${count(e)} · ${Fmt.date(e.modified, now)}"
            else -> "${Fmt.size(e.size)} · ${Fmt.date(e.modified, now)}"
        }
        val px = if (grid) (96 * h.itemView.resources.displayMetrics.density).toInt() else (44 * h.itemView.resources.displayMetrics.density).toInt()
        val fallback = {
            h.icon.scaleType = ImageView.ScaleType.CENTER_INSIDE
            h.icon.setImageResource(icon(e.kind))
        }
        if (Thumbs.has(e)) {
            Thumbs.load(h.icon, e, px, fallback)
        } else {
            Thumbs.forget(h.icon)
            fallback()
        }
        h.icon.clipToOutline = true
        h.itemView.setOnClickListener { onClick(e) }
        h.itemView.setOnLongClickListener { onLongClick(e); true }
        bindSelection(h, e)
    }

    private fun bindSelection(h: H, e: Entry) {
        val on = e.path in selected
        h.itemView.isActivated = on
        h.check.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun count(e: Entry) = if (e.count < 0) "Dossier" else Fmt.count(e.count, "élément", "éléments")

    companion object {
        private const val PAYLOAD_SELECTION = "sel"

        fun icon(k: Kind) = when (k) {
            Kind.DIR -> R.drawable.ic_folder
            Kind.IMAGE -> R.drawable.ic_image
            Kind.VIDEO -> R.drawable.ic_video
            Kind.AUDIO -> R.drawable.ic_audio
            Kind.DOC -> R.drawable.ic_doc
            Kind.TEXT -> R.drawable.ic_text
            Kind.ARCHIVE -> R.drawable.ic_archive
            Kind.APK -> R.drawable.ic_apk
            Kind.OTHER -> R.drawable.ic_file
        }
    }
}

package fr.messages.ui

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Typeface
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import fr.messages.data.Conversation
import fr.messages.databinding.ItemConversationBinding
import fr.suite.core.ui.Accent
import fr.suite.core.ui.R as CoreR

/** Ligne de la liste : une conversation, ou un message trouvé par la recherche. */
class ConvRow(
    val conv: Conversation,
    val title: String,
    val snippet: CharSequence,
    val date: Long,
    val name: String?,
    val photo: Bitmap?,
    /** Message à mettre en évidence en ouvrant la conversation (résultat de recherche). */
    val highlight: Long = -1,
    val highlightMms: Boolean = false,
)

class ConversationAdapter(
    private val onClick: (ConvRow) -> Unit,
    private val onLongClick: (ConvRow) -> Unit,
) : RecyclerView.Adapter<ConversationAdapter.VH>() {
    class VH(val b: ItemConversationBinding) : RecyclerView.ViewHolder(b.root)

    var rows: List<ConvRow> = emptyList()
        set(v) {
            field = v
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

    /** Conversations sélectionnées (appui long). */
    var selected: Set<Long> = emptySet()
        set(v) {
            field = v
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

    override fun getItemCount() = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemConversationBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: VH, position: Int) {
        val r = rows[position]
        val ctx = h.itemView.context
        val unread = !r.conv.read && r.highlight < 0
        h.b.avatar.set(r.name ?: r.title, r.conv.addresses.firstOrNull().orEmpty(), r.photo, r.conv.addresses.size)
        h.b.name.text = r.title
        h.b.name.setTypeface(null, if (unread) Typeface.BOLD else Typeface.NORMAL)
        h.b.snippet.text = r.snippet
        h.b.snippet.setTextColor(ContextCompat.getColor(ctx, if (unread) CoreR.color.on_bg else CoreR.color.muted))
        h.b.date.text = Fmt.short(r.date)
        h.b.pin.visibility = if (r.conv.pinned && r.highlight < 0) View.VISIBLE else View.GONE
        h.b.unread.visibility = if (unread) View.VISIBLE else View.GONE
        h.b.unread.backgroundTintList = ColorStateList.valueOf(Accent.primary(ctx))
        val sel = r.conv.id in selected && r.highlight < 0
        if (sel) {
            h.itemView.setBackgroundColor(ContextCompat.getColor(ctx, CoreR.color.surface_high))
        } else {
            val tv = TypedValue()
            ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            h.itemView.setBackgroundResource(tv.resourceId)
        }
        h.itemView.setOnClickListener { onClick(r) }
        h.itemView.setOnLongClickListener { onLongClick(r); true }
    }
}

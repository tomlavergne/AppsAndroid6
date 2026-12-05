package fr.mail.ui

import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import fr.mail.R
import fr.mail.data.Draft
import fr.mail.data.OutState
import fr.mail.data.Outbox
import fr.mail.data.ThreadRow
import fr.mail.databinding.ItemThreadBinding
import fr.mail.mime.Mime
import fr.mail.mime.Text

/** Une ligne de la liste. */
sealed class Item {
    abstract val key: String

    data class T(val row: ThreadRow) : Item() { override val key get() = "t${row.thread}" }
    data class D(val draft: Draft) : Item() { override val key get() = "d${draft.id}" }
    data class O(val out: Outbox) : Item() { override val key get() = "o${out.id}" }
    data class Footer(val text: String) : Item() { override val key get() = "footer" }
}

class ThreadAdapter(
    private val onClick: (Item) -> Unit,
    private val onLongClick: (Item) -> Unit,
) : ListAdapter<Item, RecyclerView.ViewHolder>(Diff) {
    var selected: Set<Long> = emptySet()
        set(v) { field = v; notifyItemRangeChanged(0, itemCount, "sel") }

    object Diff : DiffUtil.ItemCallback<Item>() {
        override fun areItemsTheSame(a: Item, b: Item) = a.key == b.key
        override fun areContentsTheSame(a: Item, b: Item) = a == b
    }

    class Row(val b: ItemThreadBinding) : RecyclerView.ViewHolder(b.root)
    class Foot(val v: TextView) : RecyclerView.ViewHolder(v)

    override fun getItemViewType(position: Int) = if (getItem(position) is Item.Footer) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 1) {
            val dp = parent.resources.displayMetrics.density
            val v = TextView(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (56 * dp).toInt())
                gravity = Gravity.CENTER
                setTextAppearance(R.style.L_Primary)
                setTextColor(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary))
                setBackgroundResource(android.R.drawable.list_selector_background)
                isClickable = true
            }
            return Foot(v)
        }
        return Row(ItemThreadBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
        val item = getItem(position)
        if (h is Foot) {
            h.v.text = (item as Item.Footer).text
            h.v.setOnClickListener { onClick(item) }
            return
        }
        val b = (h as Row).b
        val ctx = b.root.context
        val primary = MaterialColors.getColor(b.root, androidx.appcompat.R.attr.colorPrimary)
        b.unread.background?.mutate()?.setTint(primary)
        when (item) {
            is Item.T -> {
                val r = item.row
                val unread = r.unread > 0
                val names = r.senders.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                b.senders.text = names.joinToString(", ").ifEmpty { "(inconnu)" } + if (r.count > 1) "  ${r.count}" else ""
                b.subject.text = r.subject.ifBlank { "(sans objet)" }
                b.preview.text = r.preview
                b.preview.visibility = if (r.preview.isBlank()) View.GONE else View.VISIBLE
                b.date.text = Fmt.short(r.date)
                b.star.visibility = if (r.flagged) View.VISIBLE else View.GONE
                b.attach.visibility = if (r.hasAttachments) View.VISIBLE else View.GONE
                b.unread.visibility = if (unread) View.VISIBLE else View.GONE
                val style = if (unread) Typeface.BOLD else Typeface.NORMAL
                b.senders.setTypeface(null, style)
                b.subject.setTypeface(null, style)
                b.date.setTextColor(if (unread) primary else ctx.getColor(fr.suite.core.ui.R.color.muted))
                b.avatar.set(names.lastOrNull { it != "moi" } ?: names.firstOrNull() ?: "?", r.fromAddr.lowercase(), null)
                bg(b.root, r.thread in selected)
            }
            is Item.D -> {
                val d = item.draft
                b.senders.text = "Brouillon"
                b.senders.setTextColor(ctx.getColor(fr.suite.core.ui.R.color.error))
                b.subject.text = d.subject.ifBlank { "(sans objet)" }
                b.preview.text = Text.preview(d.body).ifBlank { Mime.addresses(d.to).joinToString(", ") { it.display } }
                b.preview.visibility = View.VISIBLE
                b.date.text = Fmt.short(d.updated)
                b.star.visibility = View.GONE
                b.attach.visibility = if (d.files.isNotEmpty()) View.VISIBLE else View.GONE
                b.unread.visibility = View.GONE
                b.avatar.set("Brouillon", "draft", null)
                bg(b.root, false)
            }
            is Item.O -> {
                val o = item.out
                val to = Mime.addresses(o.to).joinToString(", ") { it.display }
                b.senders.text = "À : " + to.ifBlank { "?" }
                b.subject.text = o.subject.ifBlank { "(sans objet)" }
                b.preview.text = when {
                    o.state == OutState.FAILED -> "Échec : " + (o.error ?: "erreur inconnue") + " — touche pour modifier"
                    o.state == OutState.SENDING -> "Envoi en cours…"
                    o.sendAt > System.currentTimeMillis() + 60_000 -> "Envoi prévu " + Fmt.quote(o.sendAt)
                    o.error != null -> "En attente du réseau (${o.error})"
                    else -> "En attente d'envoi"
                }
                b.preview.visibility = View.VISIBLE
                b.date.text = Fmt.short(o.sendAt)
                b.star.visibility = View.GONE
                b.attach.visibility = View.GONE
                b.unread.visibility = View.GONE
                b.avatar.set(to.ifBlank { "?" }, o.to.lowercase(), null)
                b.senders.setTextColor(ctx.getColor(if (o.state == OutState.FAILED) fr.suite.core.ui.R.color.error else fr.suite.core.ui.R.color.on_bg))
                bg(b.root, false)
            }
            is Item.Footer -> {}
        }
        if (item is Item.T) b.senders.setTextColor(ctx.getColor(fr.suite.core.ui.R.color.on_bg))
        if (item !is Item.T) { b.senders.setTypeface(null, Typeface.NORMAL); b.subject.setTypeface(null, Typeface.NORMAL); b.date.setTextColor(ctx.getColor(fr.suite.core.ui.R.color.muted)) }
        b.root.setOnClickListener { onClick(item) }
        b.root.setOnLongClickListener { onLongClick(item); true }
    }

    /** Fond : surligné si sélectionné, sinon l'effet de toucher habituel. */
    private fun bg(v: View, sel: Boolean) {
        if (sel) { v.setBackgroundColor(v.context.getColor(fr.suite.core.ui.R.color.surface_high)); return }
        val tv = android.util.TypedValue()
        v.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        v.setBackgroundResource(tv.resourceId)
    }

    override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains("sel") && h is Row) {
            val item = getItem(position)
            if (item is Item.T) bg(h.b.root, item.row.thread in selected)
            return
        }
        super.onBindViewHolder(h, position, payloads)
    }
}

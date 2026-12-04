package fr.notes.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import fr.notes.R
import fr.notes.data.Note
import fr.notes.data.NoteText
import fr.notes.databinding.ItemNoteBinding
import fr.suite.core.ui.R as UiR

/** Ligne de la liste : un intertitre ou une note. */
sealed class Row {
    data class Header(val text: String) : Row()
    data class Item(val note: Note, val footer: String? = null) : Row()
}

/** Liste des notes en cartes, colorées comme la note. */
class NotesAdapter(private val onClick: (Note) -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var rows: List<Row> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return if (viewType == 0) object : RecyclerView.ViewHolder(inf.inflate(R.layout.item_header, parent, false)) {}
        else NoteHolder(ItemNoteBinding.inflate(inf, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val r = rows[position]) {
            is Row.Header -> (holder.itemView as TextView).text = r.text
            is Row.Item -> (holder as NoteHolder).bind(r)
        }
    }

    inner class NoteHolder(private val b: ItemNoteBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(r: Row.Item) {
            val ctx = b.root.context
            val n = r.note
            val c = NoteColors.of(n.color)
            val fg = c.fg(ctx)
            if (c == NoteColors.none) {
                b.card.setCardBackgroundColor(ContextCompat.getColor(ctx, UiR.color.surface))
                b.card.strokeColor = ContextCompat.getColor(ctx, UiR.color.outline_variant)
            } else {
                b.card.setCardBackgroundColor(c.bg(ctx))
                b.card.strokeColor = Color.TRANSPARENT
            }
            b.title.text = n.title.trim()
            b.title.visibility = if (n.title.isBlank()) View.GONE else View.VISIBLE
            b.title.setTextColor(fg)
            val preview = NoteText.preview(n)
            b.preview.text = preview
            b.preview.visibility = if (preview.isBlank()) View.GONE else View.VISIBLE
            b.preview.setTextColor(ColorUtils.setAlphaComponent(fg, 0xDD))
            if (n.title.isBlank() && preview.isBlank()) { b.preview.text = "Note vide"; b.preview.visibility = View.VISIBLE }
            b.footer.text = r.footer
            b.footer.visibility = if (r.footer == null) View.GONE else View.VISIBLE
            b.footer.setTextColor(ColorStateList.valueOf(ColorUtils.setAlphaComponent(fg, 0xAA)))
            b.root.setOnClickListener { onClick(n) }
        }
    }
}

package fr.agenda.ui

import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import fr.agenda.R
import fr.agenda.data.Days
import fr.agenda.data.Item
import fr.agenda.data.Items
import fr.agenda.data.Kind
import fr.agenda.databinding.ItemDayBinding
import fr.agenda.databinding.ItemEventBinding

/** Lignes d'une liste : titre de jour, élément, ou message (« Rien de prévu »). */
sealed interface Row {
    data class Day(val day: Int, val label: String) : Row
    data class Entry(val item: Item, val day: Int) : Row
    data class Note(val text: String) : Row

    companion object {
        /** Planning : chaque jour qui a des éléments (aujourd'hui toujours), avec son titre. */
        fun planning(items: List<Item>, from: Int, to: Int): List<Row> {
            val today = Days.today()
            val out = ArrayList<Row>()
            var d = from
            while (d <= to) {
                val list = Items.ofDay(items, d)
                if (list.isNotEmpty() || d == today) {
                    out += Day(d, Days.relative(d, today))
                    if (list.isEmpty()) out += Note("Rien de prévu")
                    list.forEach { out += Entry(it, d) }
                }
                d = Days.add(d, 1)
            }
            return out
        }

        /** Un seul jour : ses éléments, ou un message. */
        fun day(items: List<Item>, day: Int): List<Row> {
            val list = Items.ofDay(items, day)
            val out = ArrayList<Row>()
            out += Day(day, Days.relative(day, Days.today()))
            if (list.isEmpty()) out += Note("Rien de prévu. Touche + pour ajouter un événement.")
            list.forEach { out += Entry(it, day) }
            return out
        }
    }
}

class ItemsAdapter(
    private val onItem: (Item) -> Unit,
    private val onCheck: (Item, Boolean) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var rows: List<Row> = emptyList()
        private set

    fun submit(list: List<Row>) {
        rows = list
        @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
    }

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = when (rows[position]) { is Row.Day -> 0; is Row.Entry -> 1; is Row.Note -> 2 }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return when (viewType) {
            1 -> object : RecyclerView.ViewHolder(ItemEventBinding.inflate(inf, parent, false).root) {}
            else -> object : RecyclerView.ViewHolder(ItemDayBinding.inflate(inf, parent, false).root) {}
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val r = rows[position]) {
            is Row.Day -> ItemDayBinding.bind(holder.itemView).label.apply {
                text = r.label
                setTextAppearance(R.style.L_Header)
            }
            is Row.Note -> ItemDayBinding.bind(holder.itemView).label.apply {
                text = r.text
                setTextAppearance(R.style.L_Secondary)
            }
            is Row.Entry -> bind(ItemEventBinding.bind(holder.itemView), r.item, r.day)
        }
    }

    private fun bind(b: ItemEventBinding, i: Item, day: Int) {
        b.title.text = i.title
        val task = i.kind == Kind.TASK
        b.title.paintFlags = if (task && i.done) b.title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG else b.title.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        b.title.alpha = if (task && i.done) 0.6f else 1f
        val sub = listOf(Items.timeLabel(i, day), i.location).filter { it.isNotBlank() }.joinToString(" · ")
        b.sub.text = sub
        b.bar.setBackgroundColor(i.color)
        b.bar.isVisible = !task
        b.check.isVisible = task
        b.check.setOnCheckedChangeListener(null)
        b.check.isChecked = i.done
        b.check.contentDescription = "Terminée"
        b.check.setOnCheckedChangeListener { _, on -> onCheck(i, on) }
        b.icon.isVisible = i.kind == Kind.HOLIDAY || i.kind == Kind.BIRTHDAY
        b.icon.setImageResource(if (i.kind == Kind.BIRTHDAY) R.drawable.ic_cake else R.drawable.ic_flag)
        if (b.icon.isVisible) b.bar.isVisible = false
        b.repeat.isVisible = i.repeats
        val clickable = i.kind == Kind.EVENT || task
        b.root.isClickable = clickable
        b.root.setOnClickListener(if (clickable) View.OnClickListener { onItem(i) } else null)
    }
}

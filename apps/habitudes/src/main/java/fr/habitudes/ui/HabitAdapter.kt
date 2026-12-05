package fr.habitudes.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import fr.habitudes.data.Habit
import fr.habitudes.data.Habits
import fr.habitudes.data.History
import fr.habitudes.data.Moment
import fr.habitudes.databinding.ItemHabitBinding
import fr.habitudes.databinding.ItemSectionBinding

sealed class Row {
    data class Section(val moment: Moment) : Row()
    data class Item(val habit: Habit, val hist: History) : Row()
}

/** Habitudes, regroupées par moment de la journée quand il y en a. */
class HabitAdapter(
    private val onOpen: (Habit) -> Unit,
    private val onDay: (Habit, History, Int) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var rows: MutableList<Row> = mutableListOf()
        private set
    var today = 0

    fun submit(rows: List<Row>) {
        this.rows = rows.toMutableList()
        @Suppress("NotifyDataSetChanged") // liste courte, recalculée en entier
        notifyDataSetChanged()
    }

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = if (rows[position] is Row.Section) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return if (viewType == 0) SectionHolder(ItemSectionBinding.inflate(inf, parent, false))
        else ItemHolder(ItemHabitBinding.inflate(inf, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val r = rows[position]) {
            is Row.Section -> (holder as SectionHolder).b.label.text = r.moment.label
            is Row.Item -> (holder as ItemHolder).bind(r)
        }
    }

    /** Déplacement par glisser, seulement à l'intérieur d'un même moment. */
    fun canMove(from: Int, to: Int): Boolean {
        val a = rows.getOrNull(from) as? Row.Item ?: return false
        val b = rows.getOrNull(to) as? Row.Item ?: return false
        return a.habit.moment == b.habit.moment
    }

    fun move(from: Int, to: Int) {
        rows.add(to, rows.removeAt(from))
        notifyItemMoved(from, to)
    }

    fun order(): List<Long> = rows.filterIsInstance<Row.Item>().map { it.habit.id }

    class SectionHolder(val b: ItemSectionBinding) : RecyclerView.ViewHolder(b.root)

    inner class ItemHolder(val b: ItemHabitBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(r: Row.Item) {
            val h = r.habit
            b.name.text = h.name
            b.sub.text = Habits.progress(h, r.hist, today) ?: Habits.frequencyLabel(h)
            val streak = Habits.streak(h, r.hist, today)
            b.streak.text = streak.toString()
            b.flame.visibility = if (streak > 0) View.VISIBLE else View.INVISIBLE
            b.streak.visibility = b.flame.visibility
            b.head.contentDescription = "${h.name}, série : ${Habits.streakLabel(h, streak)}"
            b.head.setOnClickListener { onOpen(h) }
            b.week.bind(h, r.hist, today)
            b.week.onDay = { day -> onDay(h, r.hist, day) }
        }
    }
}

package fr.taches.ui

import android.annotation.SuppressLint
import android.graphics.Paint
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import fr.taches.data.Bucket
import fr.taches.data.Repeat
import fr.taches.data.Task
import fr.taches.data.Tasks
import fr.taches.databinding.ItemSectionBinding
import fr.taches.databinding.ItemTaskBinding
import fr.suite.core.ui.R as UiR

/** Ligne de la liste : un intertitre (avec une action éventuelle) ou une tâche. */
sealed class Row {
    data class Section(val label: String, val action: String? = null, val onAction: (() -> Unit)? = null, val onClick: (() -> Unit)? = null) : Row()
    data class Item(val task: Task, val bucket: Bucket, val listName: String?, val draggable: Boolean) : Row()
}

class TasksAdapter(
    private val onCheck: (Task) -> Unit,
    private val onOpen: (Task) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var rows: MutableList<Row> = mutableListOf()
        @SuppressLint("NotifyDataSetChanged")
        set(v) { field = v; notifyDataSetChanged() }
    var today = 0
    var touchHelper: ItemTouchHelper? = null

    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = if (rows[position] is Row.Section) 0 else 1

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        return if (viewType == 0) SectionHolder(ItemSectionBinding.inflate(inf, parent, false))
        else TaskHolder(ItemTaskBinding.inflate(inf, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val r = rows[position]) {
            is Row.Section -> (holder as SectionHolder).bind(r)
            is Row.Item -> (holder as TaskHolder).bind(r)
        }
    }

    class SectionHolder(private val b: ItemSectionBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(r: Row.Section) {
            b.label.text = r.label
            b.action.text = r.action
            b.action.visibility = if (r.action == null) View.GONE else View.VISIBLE
            b.action.setOnClickListener { r.onAction?.invoke() }
            b.root.isClickable = r.onClick != null
            b.root.setOnClickListener(r.onClick?.let { f -> View.OnClickListener { f() } })
        }
    }

    inner class TaskHolder(private val b: ItemTaskBinding) : RecyclerView.ViewHolder(b.root) {
        @SuppressLint("ClickableViewAccessibility")
        fun bind(r: Row.Item) {
            val ctx = b.root.context
            val t = r.task
            b.title.text = t.title
            b.box.setOnCheckedChangeListener(null)
            b.box.isChecked = t.done
            b.box.setOnClickListener { onCheck(t) }
            b.title.paintFlags = if (t.done) b.title.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            else b.title.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            b.title.setTextColor(ContextCompat.getColor(ctx, if (t.done) UiR.color.muted else UiR.color.on_bg))

            val parts = mutableListOf<String>()
            if (!t.done && t.dueDay != 0 && r.bucket != Bucket.TODAY) parts += Tasks.dueLabel(t.dueDay, today)
            if (!t.done && t.snoozeAt > 0) parts += "Repoussé à " + Tasks.time(Tasks.minuteOfDay(t.snoozeAt)) +
                if (Tasks.today(t.snoozeAt) != today) " demain" else ""
            else if (!t.done && t.dueDay != 0 && t.remindMin >= 0) parts += "Rappel " + Tasks.time(t.remindMin)
            if (!t.done && t.repeat != Repeat.NONE) parts += Tasks.repeatLabel(t.repeat, t.repeatEvery)
            if (t.note.isNotBlank()) parts += "Note"
            r.listName?.let { parts += it }
            b.meta.text = parts.joinToString(" · ")
            b.meta.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
            b.meta.setTextColor(ContextCompat.getColor(ctx, if (r.bucket == Bucket.OVERDUE) UiR.color.error else UiR.color.muted))

            b.drag.visibility = if (r.draggable) View.VISIBLE else View.GONE
            b.drag.setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) touchHelper?.startDrag(this)
                false
            }
            b.root.setOnClickListener { onOpen(t) }
        }
    }

    /** Glisser : seulement entre tâches de la même section et du même jour. */
    fun canSwap(from: Int, to: Int): Boolean {
        val a = rows.getOrNull(from) as? Row.Item ?: return false
        val c = rows.getOrNull(to) as? Row.Item ?: return false
        return a.draggable && c.draggable && a.bucket == c.bucket && a.task.dueDay == c.task.dueDay
    }

    fun swap(from: Int, to: Int) {
        val r = rows.removeAt(from)
        rows.add(to, r)
        notifyItemMoved(from, to)
    }
}

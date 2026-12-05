package fr.habitudes.ui

import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.habitudes.App
import fr.habitudes.alarm.Scheduler
import fr.habitudes.data.Days
import fr.habitudes.data.Habit
import fr.habitudes.data.History
import fr.habitudes.data.Kind

/**
 * Toucher un jour : oui/non et écart se basculent, une quantité se saisit.
 * Un jour d'avant le début du suivi l'avance (on rattrape l'historique). [changed] après enregistrement.
 */
object Tap {
    fun day(a: AppCompatActivity, h: Habit, hist: History, day: Int, today: Int, changed: () -> Unit) {
        if (day > today) return
        val current = hist[day] ?: 0
        when (h.kind) {
            Kind.CHECK, Kind.AVOID -> save(a, h, day, if (current > 0) 0 else 1, changed)
            Kind.AMOUNT -> amount(a, h, day, today, current, changed)
        }
    }

    private fun save(a: AppCompatActivity, h: Habit, day: Int, value: Int, changed: () -> Unit) {
        val db = App.instance.db
        var habit = h
        if (day < h.created && value > 0) habit = h.copy(created = day).also { db.save(it) }
        db.set(h.id, day, value)
        Scheduler.changed(a, habit)
        changed()
    }

    private fun amount(a: AppCompatActivity, h: Habit, day: Int, today: Int, current: Int, changed: () -> Unit) {
        val dp = a.resources.displayMetrics.density
        val field = EditText(a).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(current.toString())
            gravity = Gravity.CENTER
            textSize = 24f
            minEms = 3
            setSelectAllOnFocus(true)
        }
        fun bump(d: Int) {
            val v = ((field.text.toString().toIntOrNull() ?: 0) + d).coerceAtLeast(0)
            field.setText(v.toString())
        }
        fun button(label: String, d: Int) = MaterialButton(a, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label
            textSize = 20f
            setOnClickListener { bump(d) }
        }
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
            addView(button("−", -1))
            addView(field, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(button("+", 1))
        }
        val goal = TextView(a).apply {
            text = "Objectif : ${h.goal}${if (h.unit.isBlank()) "" else " " + h.unit}"
            gravity = Gravity.CENTER
            setPadding(0, (8 * dp).toInt(), 0, 0)
        }
        val reach = MaterialButton(a, null, com.google.android.material.R.attr.materialButtonTonalStyle).apply {
            text = "Objectif atteint"
            setOnClickListener { field.setText(maxOf(h.goal, field.text.toString().toIntOrNull() ?: 0).toString()) }
        }
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            addView(row); addView(goal)
            addView(reach, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = (8 * dp).toInt()
            })
        }
        MaterialAlertDialogBuilder(a)
            .setTitle(if (day == today) h.name else "${h.name} · ${Days.label(day)}")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("OK") { _, _ -> save(a, h, day, (field.text.toString().toIntOrNull() ?: 0).coerceAtLeast(0), changed) }
            .show()
    }
}

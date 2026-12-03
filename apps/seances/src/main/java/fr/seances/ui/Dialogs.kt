package fr.seances.ui

import android.content.Context
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.seances.App
import fr.seances.R
import fr.seances.data.ExType
import fr.seances.data.Exercise
import fr.seances.data.Library
import fr.seances.databinding.DialogExerciseBinding
import fr.seances.databinding.DialogPickerBinding
import fr.seances.stats.Fmt
import java.text.Normalizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Dialogs {
    /** Création ([e] = null) ou modification d'un exercice. */
    fun editExercise(ctx: Context, e: Exercise?, onSave: (Exercise) -> Unit) {
        val b = DialogExerciseBinding.inflate(LayoutInflater.from(ctx))
        val muscles = (Library.MUSCLES + App.instance.store.exercises.value.map { it.muscle }).distinct()
        b.muscle.setAdapter(ArrayAdapter(ctx, android.R.layout.simple_list_item_1, muscles))
        b.muscle.threshold = 0
        b.muscle.setOnFocusChangeListener { _, has -> if (has) b.muscle.showDropDown() }
        b.name.setText(e?.name)
        b.muscle.setText(e?.muscle ?: "")
        var type = e?.type ?: ExType.WEIGHT
        fun refresh() {
            b.secondsBox.visibility = if (type.timed) View.VISIBLE else View.GONE
            b.perSide.visibility = if (type == ExType.STRETCH) View.VISIBLE else View.GONE
        }
        ExType.entries.forEach { t ->
            b.types.addView((LayoutInflater.from(ctx).inflate(R.layout.chip_choice, b.types, false) as Chip).apply {
                id = View.generateViewId(); text = t.label; isCheckable = true; isChecked = t == type
                setOnCheckedChangeListener { _, on -> if (on) { type = t; refresh() } }
            })
        }
        b.seconds.setText(e?.seconds?.takeIf { it > 0 }?.toString() ?: "")
        b.perSide.isChecked = e?.perSide == true
        b.rest.setText(e?.rest?.takeIf { it > 0 }?.toString() ?: "")
        refresh()
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(if (e == null) "Nouvel exercice" else "Modifier l'exercice")
            .setView(b.root)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer", null)
            .show()
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = b.name.text.toString().trim()
            val muscle = b.muscle.text.toString().trim()
            if (name.isEmpty()) { b.name.error = "Donne un nom"; return@setOnClickListener }
            if (muscle.isEmpty()) { b.muscle.error = "Choisis un muscle"; return@setOnClickListener }
            onSave(
                Exercise(
                    id = e?.id ?: 0, name = name, muscle = muscle, type = type,
                    rest = b.rest.text.toString().toIntOrNull() ?: 0,
                    seconds = if (type.timed) b.seconds.text.toString().toIntOrNull() ?: 30 else 0,
                    perSide = type == ExType.STRETCH && b.perSide.isChecked,
                    custom = e?.custom ?: true, hidden = false,
                )
            )
            d.dismiss()
        }
    }

    /** Choix d'un exercice dans la bibliothèque (recherche, groupé par muscle). */
    fun pickExercise(ctx: Context, title: String, onPick: (Exercise) -> Unit) {
        val b = DialogPickerBinding.inflate(LayoutInflater.from(ctx))
        val adapter = RowAdapter()
        b.list.layoutManager = LinearLayoutManager(ctx)
        b.list.adapter = adapter
        lateinit var dialog: androidx.appcompat.app.AlertDialog
        fun render() {
            val q = b.query.text.toString()
            val list = App.instance.store.exercises.value.filter { !it.hidden && matches(it, q) }
            adapter.rows = grouped(list) { e ->
                Row(e.name, subtitle = e.type.label) { dialog.dismiss(); onPick(e) }
            }
        }
        b.query.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = render()
        })
        dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(b.root)
            .setNegativeButton("Fermer", null)
            .setNeutralButton("Nouvel exercice") { _, _ ->
                editExercise(ctx, null) { e ->
                    App.instance.scope.launchSave(e) { saved -> onPick(saved) }
                }
            }
            .show()
        render()
    }

    /** Lignes groupées par muscle (en-tête en couleur d'accent), dans l'ordre de la bibliothèque. */
    fun grouped(list: List<Exercise>, row: (Exercise) -> Row): List<Row> =
        list.groupBy { it.muscle }.entries
            .sortedWith(compareBy({ Library.muscleRank(it.key) }, { it.key }))
            .flatMap { (m, l) -> listOf(Row(m, current = true) {}) + l.sortedBy { fold(it.name) }.map(row) }

    /** Saisie d'un nombre (charge, répétitions, secondes). */
    fun number(ctx: Context, title: String, value: String, decimal: Boolean, onValue: (Double) -> Unit) {
        val input = EditText(ctx).apply {
            setText(value)
            // La valeur est sélectionnée pour être remplacée en tapant (pas complétée)
            setSelectAllOnFocus(true)
            inputType = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED else 0
        }
        val box = FrameLayout(ctx).apply { val p = (20 * ctx.resources.displayMetrics.density).toInt(); setPadding(p, p / 2, p, 0); addView(input) }
        val d = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("OK") { _, _ -> input.text.toString().replace(',', '.').replace('−', '-').toDoubleOrNull()?.let(onValue) }
            .show()
        input.requestFocus()
        input.post { input.selectAll() }
        d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    /** Tous les mots de la recherche se retrouvent dans le nom ou le muscle (« tractions pro » → « Tractions (pronation) »). */
    fun matches(e: Exercise, query: String): Boolean {
        val words = fold(query).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val hay = fold(e.name + " " + e.muscle)
        return words.all { hay.contains(it) }
    }

    fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

    fun restLabel(e: Exercise) = if (e.rest > 0) "Repos ${Fmt.duration(e.rest)}" else null
}

/** Enregistre un exercice en tâche de fond puis rappelle [done] sur le fil principal. */
fun CoroutineScope.launchSave(e: Exercise, done: (Exercise) -> Unit) = launch {
    val id = App.instance.store.saveExercise(e)
    withContext(Dispatchers.Main) { done(e.copy(id = id)) }
}

package fr.seances.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.seances.App
import fr.seances.MainActivity
import fr.seances.data.Workout
import fr.seances.databinding.FragmentHistoryBinding
import fr.seances.databinding.ItemRowBinding
import fr.seances.stats.Fmt
import fr.seances.workout.WorkoutActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Onglet Historique : calendrier du mois et liste des séances (un jour touché filtre la liste). */
class HistoryFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentHistoryBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity
    private val cal = Calendar.getInstance()
    private var day = 0

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentHistoryBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.prev.setOnClickListener { cal.add(Calendar.MONTH, -1); day = 0; render() }
        b.next.setOnClickListener { cal.add(Calendar.MONTH, 1); day = 0; render() }
        b.calendar.onDay = { d -> day = if (day == d) 0 else d; render() }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) { app.store.workouts.collect { render() } }
        }
    }

    private fun render() {
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH)
        b.month.text = SimpleDateFormat("LLLL yyyy", Locale.FRANCE).format(cal.time).replaceFirstChar { it.uppercase() }
        val c = Calendar.getInstance()
        val inMonth = app.store.workouts.value.orEmpty().filter { !it.running }.filter {
            c.timeInMillis = it.started
            c.get(Calendar.YEAR) == y && c.get(Calendar.MONTH) == m
        }
        fun dayOf(w: Workout) = Calendar.getInstance().apply { timeInMillis = w.started }.get(Calendar.DAY_OF_MONTH)
        b.calendar.show(y, m, inMonth.map(::dayOf).toSet())
        b.calendar.selected = day
        val shown = if (day > 0) inMonth.filter { dayOf(it) == day } else inMonth
        b.stats.text = if (day > 0) "Le $day" else Fmt.count(inMonth.size, "séance ce mois-ci", "séances ce mois-ci")
        b.empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        b.empty.text = if (day > 0) "Pas de séance ce jour-là." else "Pas de séance ce mois-ci."

        b.list.removeAllViews()
        val fmt = SimpleDateFormat("EEEE d MMMM · HH:mm", Locale.FRANCE)
        lifecycleScope.launch {
            val summaries = withContext(Dispatchers.IO) { shown.associate { it.id to app.store.summary(it.id) } }
            val bb = _b ?: return@launch
            bb.list.removeAllViews()
            shown.forEach { w ->
                val (sets, volume) = summaries[w.id] ?: (0 to 0.0)
                val row = ItemRowBinding.inflate(layoutInflater, bb.list, false)
                row.rowTitle.text = w.name
                row.rowSubtitle.text = listOfNotNull(
                    fmt.format(Date(w.started)).replaceFirstChar { it.uppercase() },
                    Fmt.clock((w.ended - w.started) / 1000),
                    Fmt.count(sets, "série", "séries"),
                    if (volume > 0) Fmt.kg(volume) else null,
                ).joinToString(" · ")
                row.texts.setPaddingRelative((20 * resources.displayMetrics.density).toInt(), row.texts.paddingTop, 0, row.texts.paddingBottom)
                row.root.setOnClickListener { detail(w) }
                bb.list.addView(row.root)
            }
        }
    }

    /** Détail d'une séance : exercices et séries ; la répéter, la corriger ou la supprimer. */
    private fun detail(w: Workout) {
        lifecycleScope.launch {
            val sets = withContext(Dispatchers.IO) { app.store.sets(w.id) }
            val text = buildString {
                sets.groupBy { it.order }.toSortedMap().values.forEach { list ->
                    val e = app.store.exercise(list.first().exercise) ?: return@forEach
                    append(e.name).append('\n')
                    append("   ").append(list.joinToString("   ") {
                        (if (it.warmup) "(é) " else "") + WorkoutActivity.describe(e.type, it.weight, it.reps, it.seconds)
                    }).append("\n\n")
                }
                if (w.note.isNotEmpty()) append("Note : ").append(w.note)
            }.trim()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(w.name)
                .setMessage(text.ifEmpty { "Aucune série." })
                .setPositiveButton("Refaire") { _, _ -> main.startWorkout(null, repeatFrom = w.id) }
                .setNegativeButton("Modifier") { _, _ -> main.openWorkout(w.id) }
                .setNeutralButton("Supprimer") { _, _ ->
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Supprimer cette séance ?")
                        .setNegativeButton("Annuler", null)
                        .setPositiveButton("Supprimer") { _, _ -> app.scope.launch { app.store.deleteWorkout(w.id) } }
                        .show()
                }
                .show()
        }
    }

    override fun onBack(): Boolean {
        if (day > 0) { day = 0; render(); return true }
        return false
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}

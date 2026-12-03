package fr.seances.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.chip.Chip
import fr.seances.App
import fr.seances.MainActivity
import fr.seances.data.Routine
import fr.seances.data.Workout
import fr.seances.databinding.FragmentHomeBinding
import fr.seances.databinding.ItemRoutineBinding
import fr.seances.stats.Fmt
import fr.seances.stats.Stats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Accueil : séance en cours, régularité, programmes à lancer, muscles travaillés récemment. */
class HomeFragment : Fragment(), MainActivity.Tab {
    private var _b: FragmentHomeBinding? = null
    private val b get() = _b!!
    private val app get() = App.instance
    private val main get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _b = FragmentHomeBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.free.setOnClickListener { main.startWorkout(null) }
        b.newRoutine.setOnClickListener { startActivity(Intent(requireContext(), RoutineActivity::class.java)) }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                combine(app.store.routines, app.store.workouts, app.store.exercises) { r, w, _ -> r to w }
                    .collect { (routines, workouts) -> render(routines, workouts.orEmpty()) }
            }
        }
    }

    private fun render(routines: List<Routine>, workouts: List<Workout>) {
        val now = System.currentTimeMillis()
        val done = workouts.filter { !it.running }

        // Séance en cours
        val running = workouts.firstOrNull { it.running }
        b.running.visibility = if (running != null) View.VISIBLE else View.GONE
        if (running != null) {
            b.runningName.text = running.name
            b.runningInfo.text = "Commencée il y a ${Fmt.clock((now - running.started) / 1000)}"
            b.resume.setOnClickListener { main.openWorkout(running.id) }
            b.running.setOnClickListener { main.openWorkout(running.id) }
        }

        // Régularité
        val dates = done.map { it.started }
        val week = Stats.thisWeek(dates, now)
        val streak = Stats.streak(dates, now)
        b.week.text = when (week) {
            0 -> "Pas encore de séance"
            else -> Fmt.count(week, "séance", "séances")
        }
        b.streak.text = when {
            dates.isEmpty() -> "Lance ta première séance ci-dessous."
            streak >= 2 -> "$streak semaines d'affilée avec au moins une séance"
            streak == 1 -> "Au moins une séance cette semaine ou la précédente"
            else -> "Dernière séance ${ago(dates.max(), now)}"
        }

        // Programmes
        b.routines.removeAllViews()
        b.noRoutine.visibility = if (routines.isEmpty()) View.VISIBLE else View.GONE
        val names = app.store.exercises.value.associate { it.id to it.name }
        routines.forEach { r ->
            val row = ItemRoutineBinding.inflate(layoutInflater, b.routines, false)
            row.name.text = r.name
            val last = done.firstOrNull { it.routine == r.id }
            row.info.text = listOfNotNull(
                Fmt.count(r.items.size, "exercice", "exercices") + (last?.let { " · dernière fois ${ago(it.started, now)}" } ?: ""),
                r.items.mapNotNull { names[it.exercise] }.joinToString(", ").takeIf { it.isNotEmpty() },
            ).joinToString("\n")
            row.root.setOnClickListener {
                startActivity(Intent(requireContext(), RoutineActivity::class.java).putExtra(RoutineActivity.EXTRA_ID, r.id))
            }
            row.start.setOnClickListener { main.startWorkout(r) }
            b.routines.addView(row.root)
        }

        // Muscles des 7 derniers jours
        viewLifecycleOwner.lifecycleScope.launch {
            val muscles = withContext(Dispatchers.IO) {
                Stats.recentMuscles(app.store.musclesSince(now - 7 * 86_400_000L), now)
            }
            val bb = _b ?: return@launch
            bb.muscles.removeAllViews()
            muscles.forEach { (m, t) ->
                bb.muscles.addView(Chip(requireContext()).apply { text = "$m · ${ago(t, now)}"; isClickable = false })
            }
            bb.musclesEmpty.visibility = if (muscles.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    companion object {
        /** « aujourd'hui », « hier », « il y a 3 j ». */
        fun ago(t: Long, now: Long): String {
            val days = (Stats.dayIndex(now) - Stats.dayIndex(t)).toInt()
            return when {
                days <= 0 -> "aujourd'hui"
                days == 1 -> "hier"
                days < 7 -> "il y a $days j"
                days < 60 -> "il y a ${days / 7} sem."
                else -> "il y a ${days / 30} mois"
            }
        }
    }
}

package fr.seances.ui

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.seances.App
import fr.seances.R
import fr.seances.data.DoneSet
import fr.seances.data.ExType
import fr.seances.data.Exercise
import fr.seances.databinding.ActivityExerciseBinding
import fr.seances.stats.Fmt
import fr.seances.stats.Stats
import fr.seances.workout.WorkoutActivity
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Fiche d'un exercice : records, courbe de progression, historique des séances. */
class ExerciseActivity : AppCompatActivity() {
    private lateinit var b: ActivityExerciseBinding
    private val app get() = App.instance
    private var exercise: Exercise? = null
    private var history: List<DoneSet> = emptyList()
    private var metric: Stats.Metric? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityExerciseBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        b.edit.setOnClickListener {
            val e = exercise ?: return@setOnClickListener
            Dialogs.editExercise(this, e) { updated ->
                lifecycleScope.launch { withContext(Dispatchers.IO) { app.store.saveExercise(updated) }; load() }
            }
        }
        b.remove.setOnClickListener { remove() }
        load()
    }

    private fun load() {
        val id = intent.getLongExtra(EXTRA_ID, 0)
        lifecycleScope.launch {
            val (e, h) = withContext(Dispatchers.IO) { app.store.exercise(id) to app.store.history(id) }
            if (e == null) { finish(); return@launch }
            exercise = e
            history = h
            render(e)
        }
    }

    private fun render(e: Exercise) {
        b.title.text = e.name
        b.subtitle.text = listOfNotNull(
            e.muscle, e.type.label,
            if (e.type == ExType.STRETCH && e.perSide) "de chaque côté" else null,
            if (e.rest > 0) "repos ${Fmt.duration(e.rest)}" else null,
        ).joinToString(" · ")

        // Records
        b.records.removeAllViews()
        val bests = Stats.bests(e.type, history)
        if (bests.isEmpty()) b.records.addView(text("Pas encore de série validée.", R.style.L_Secondary))
        bests.forEach { (label, value) ->
            b.records.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(4), 0, dp(4))
                addView(text(label, R.style.L_Secondary), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(text(value, R.style.L_Primary).apply { setTextColor(Accent.primary(context)) })
            })
        }

        // Courbe
        val metrics = Stats.metricsFor(e.type)
        if (metric !in metrics) metric = metrics.first()
        b.metrics.removeAllViews()
        metrics.forEach { m ->
            b.metrics.addView((layoutInflater.inflate(R.layout.chip_choice, b.metrics, false) as Chip).apply {
                id = View.generateViewId(); text = m.label; isCheckable = true; isChecked = m == metric
                setOnCheckedChangeListener { _, on -> if (on) { metric = m; chart(e) } }
            })
        }
        chart(e)

        // Historique, de la plus récente à la plus ancienne séance
        b.history.removeAllViews()
        val fmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
        history.groupBy { it.workout }.values.sortedByDescending { it.first().date }.take(60).forEach { sets ->
            b.history.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), dp(8))
                addView(text(fmt.format(Date(sets.first().date)), R.style.L_Small))
                addView(text(sets.joinToString("   ") { WorkoutActivity.describe(e.type, it.weight, it.reps, it.seconds) }, R.style.L_Primary))
            })
        }
        if (history.isEmpty()) b.history.addView(text("Cet exercice n'a pas encore été fait.", R.style.L_Secondary).apply { setPadding(dp(20), 0, dp(20), 0) })
    }

    private fun chart(e: Exercise) {
        val m = metric ?: return
        val pts = Stats.series(history, m, e.type)
        b.chart.show(pts) { v ->
            when (m) {
                Stats.Metric.MAX_REPS -> "${v.roundToInt()} rép."
                Stats.Metric.MAX_SECONDS -> Fmt.duration(v.roundToInt())
                Stats.Metric.VOLUME -> if (e.type == ExType.WEIGHT) Fmt.kg(v) else "${v.roundToInt()} rép."
                else -> Fmt.kg(v)
            }
        }
    }

    /** Un exercice déjà fait est masqué (son historique reste) ; sinon il est supprimé. */
    private fun remove() {
        val e = exercise ?: return
        lifecycleScope.launch {
            val used = withContext(Dispatchers.IO) { app.store.hasHistory(e.id) }
            MaterialAlertDialogBuilder(this@ExerciseActivity)
                .setTitle(if (used) "Masquer « ${e.name} » ?" else "Supprimer « ${e.name} » ?")
                .setMessage(
                    if (used) "Il n'apparaîtra plus dans la bibliothèque, mais son historique est conservé. Réglages › Réafficher les exercices masqués le fait revenir."
                    else "Il sera aussi retiré des programmes."
                )
                .setNegativeButton("Annuler", null)
                .setPositiveButton(if (used) "Masquer" else "Supprimer") { _, _ ->
                    lifecycleScope.launch {
                        withContext(Dispatchers.IO) { if (used) app.store.saveExercise(e.copy(hidden = true)) else app.store.deleteExercise(e.id) }
                        finish()
                    }
                }
                .show()
        }
    }

    private fun text(s: String, style: Int) = TextView(this).apply { text = s; setTextAppearance(style) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_ID = "id"
    }
}

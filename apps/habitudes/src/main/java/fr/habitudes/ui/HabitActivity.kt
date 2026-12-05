package fr.habitudes.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.GridLayout
import android.widget.PopupMenu
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.habitudes.App
import fr.habitudes.alarm.Notifier
import fr.habitudes.alarm.Scheduler
import fr.habitudes.data.Days
import fr.habitudes.data.Habit
import fr.habitudes.data.Habits
import fr.habitudes.data.Kind
import fr.habitudes.data.Moment
import fr.habitudes.databinding.ActivityHabitBinding
import fr.habitudes.databinding.ItemStatBinding
import fr.suite.core.ui.Accent

/** Fiche d'une habitude : séries, taux de réussite, mois à corriger au doigt, et l'année écoulée. */
class HabitActivity : AppCompatActivity() {
    private lateinit var b: ActivityHabitBinding
    private val db get() = App.instance.db
    private var id = 0L
    private var month = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityHabitBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        id = intent.getLongExtra(EXTRA_ID, 0)
        month = savedInstanceState?.getInt("month") ?: Days.monthStart(Days.today())
        b.back.setOnClickListener { finish() }
        b.menu.setOnClickListener { menu(it) }
        b.prev.setOnClickListener { month = Days.addMonths(month, -1); render() }
        b.next.setOnClickListener { month = Days.addMonths(month, 1); render() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("month", month)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val h = db.habit(id) ?: run { finish(); return }
        val hist = db.history(h.id)
        val today = Days.today()
        b.title.text = h.name
        b.info.text = buildList {
            add(Habits.frequencyLabel(h))
            if (h.kind == Kind.AMOUNT) add("objectif ${h.goal}${if (h.unit.isBlank()) "" else " " + h.unit} par jour")
            if (h.kind == Kind.AVOID) add("à éviter")
            if (h.moment != Moment.ANY) add(h.moment.label.lowercase())
            if (h.remindMin >= 0) add("rappel à ${Days.time(h.remindMin)}")
        }.joinToString(" · ").replaceFirstChar { it.uppercase() }
        b.archivedNote.visibility = if (h.archived) View.VISIBLE else View.GONE

        b.stats.removeAllViews()
        val streak = Habits.streak(h, hist, today)
        fun pct(v: Int?) = v?.let { "$it %" } ?: "–"
        listOf(
            Habits.streakLabel(h, streak) to "Série en cours",
            Habits.streakLabel(h, Habits.best(h, hist, today)) to "Meilleure série",
            pct(Habits.rate(h, hist, today, 30)) to "30 derniers jours",
            pct(Habits.rate(h, hist, today, 365)) to "Sur un an",
        ).forEach { (value, label) ->
            val s = ItemStatBinding.inflate(layoutInflater, b.stats, false)
            s.value.text = value
            s.label.text = label
            val lp = GridLayout.LayoutParams(s.root.layoutParams as android.view.ViewGroup.MarginLayoutParams)
            lp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            lp.width = 0
            b.stats.addView(s.root, lp)
        }
        val progress = Habits.progress(h, hist, today)
        b.progress.text = progress
        b.progress.visibility = if (progress == null) View.GONE else View.VISIBLE

        b.monthTitle.text = Days.monthTitle(month)
        b.next.isEnabled = month < Days.monthStart(today)
        b.next.alpha = if (b.next.isEnabled) 1f else 0.38f
        b.month.bind(h, hist, today, month)
        b.month.onDay = { day -> Tap.day(this, h, hist, day, today) { render() } }
        b.hint.text = when (h.kind) {
            Kind.CHECK -> "Touche un jour pour le cocher ou le décocher."
            Kind.AMOUNT -> "Touche un jour pour noter la quantité."
            Kind.AVOID -> "Touche un jour pour noter un écart (ou l'effacer)."
        }
        b.year.bind(h, hist, today)
    }

    private fun menu(anchor: View) {
        val h = db.habit(id) ?: return
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Modifier")
        m.menu.add(0, 2, 1, if (h.archived) "Reprendre le suivi" else "Archiver")
        m.menu.add(0, 3, 2, "Supprimer")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> startActivity(Intent(this, EditActivity::class.java).putExtra(EditActivity.EXTRA_ID, h.id))
                2 -> archive(h)
                3 -> delete(h)
            }
            true
        }
        m.show()
    }

    private fun archive(h: Habit) {
        db.save(h.copy(archived = !h.archived))
        if (!h.archived) Notifier.cancel(this, h.id)
        Scheduler.changed(this)
        if (!h.archived) finish() else render()
    }

    private fun delete(h: Habit) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer « ${h.name} » ?")
            .setMessage("Son historique sera effacé. Pour garder l'historique sans la suivre, archive-la plutôt.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                db.delete(h.id)
                Notifier.cancel(this, h.id)
                Scheduler.changed(this)
                finish()
            }
            .show()
    }

    companion object {
        const val EXTRA_ID = "id"
    }
}

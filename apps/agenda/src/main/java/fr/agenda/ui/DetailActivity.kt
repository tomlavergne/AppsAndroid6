package fr.agenda.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.agenda.App
import fr.agenda.data.Cal
import fr.agenda.data.CalInfo
import fr.agenda.data.Days
import fr.agenda.data.Draft
import fr.agenda.data.Rules
import fr.agenda.databinding.ActivityDetailBinding
import fr.suite.core.ui.Accent
import java.util.TimeZone
import kotlin.concurrent.thread

/** Un événement (une occurrence s'il se répète) : quand, où, rappels, agenda, notes ; modifier, supprimer. */
class DetailActivity : AppCompatActivity() {
    private lateinit var b: ActivityDetailBinding
    private var event: Draft? = null
    private var cal: CalInfo? = null
    private val id get() = intent.getLongExtra(EXTRA_ID, 0)
    private val begin get() = intent.getLongExtra(EXTRA_BEGIN, 0)
    private val end get() = intent.getLongExtra(EXTRA_END, 0)

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        b.edit.setOnClickListener { event?.let { startActivity(EditActivity.editIntent(this, it.id, occurrenceStart(it), occurrenceEnd(it))) } }
        b.delete.setOnClickListener { confirmDelete() }
        b.placeRow.setOnClickListener { event?.location?.takeIf { it.isNotBlank() }?.let(::openPlace) }
    }

    override fun onResume() {
        super.onResume()
        if (!Cal.granted(this)) { finish(); return }
        thread {
            val e = runCatching { Cal.event(this, id) }.getOrNull()
            val c = e?.let { ev -> runCatching { Cal.calendars(this).firstOrNull { it.id == ev.calendarId } }.getOrNull() }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (e == null) { finish(); return@runOnUiThread } // supprimé entre-temps
                event = e; cal = c
                show(e, c)
            }
        }
    }

    private fun occurrenceStart(e: Draft) = if (begin > 0) begin else e.start
    private fun occurrenceEnd(e: Draft) = if (begin > 0 && end >= begin) end else e.end

    private fun show(e: Draft, c: CalInfo?) {
        b.title.text = e.title.ifBlank { "(Sans titre)" }
        b.color.setBackgroundColor(if (e.color != 0) e.color else c?.color ?: CalColors.DEFAULT)
        b.`when`.text = whenLabel(occurrenceStart(e), occurrenceEnd(e), e.allDay)
        b.repeat.text = Rules.label(e.rrule)
        b.repeat.isVisible = e.rrule != null
        b.place.text = e.location
        b.placeRow.isVisible = e.location.isNotBlank()
        b.reminders.text = e.reminders.joinToString("\n") { Rules.reminderLabel(it, e.allDay) }
        b.remindersRow.isVisible = e.reminders.isNotEmpty()
        b.calendar.text = c?.let { if (it.ours) it.name else "${it.name} (${it.accountName})" } ?: "Agenda inconnu"
        b.notes.text = e.description
        b.notesRow.isVisible = e.description.isNotBlank()
        val writable = c?.writable == true
        b.edit.isVisible = writable
        b.delete.isVisible = writable
    }

    /** Ouvre le lieu dans Carte (ou une autre app de cartes). */
    private fun openPlace(place: String) {
        val uri = Uri.parse("geo:0,0?q=" + Uri.encode(place))
        val carte = Intent(Intent.ACTION_VIEW, uri).setPackage("fr.carte")
        try {
            startActivity(carte)
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, "Aucune app de cartes", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun confirmDelete() {
        val e = event ?: return
        val c = cal ?: return
        if (e.rrule == null) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Supprimer cet événement ?")
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Supprimer") { _, _ -> background { Cal.delete(this, e.id, c.id) } }
                .show()
            return
        }
        val choices = arrayOf("Cet événement seulement", "Tous les événements de la série")
        var pick = 0
        MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer l'événement répété")
            .setSingleChoiceItems(choices, 0) { _, i -> pick = i }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                background { if (pick == 0) Cal.deleteOccurrence(this, e.id, c.id, occurrenceStart(e)) else Cal.delete(this, e.id, c.id) }
            }
            .show()
    }

    private fun background(action: () -> Unit) {
        thread {
            val ok = runCatching(action).isSuccess
            runOnUiThread {
                if (!ok) Toast.makeText(this, "Suppression impossible", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_BEGIN = "begin"
        private const val EXTRA_END = "end"

        fun intent(ctx: Context, id: Long, begin: Long, end: Long): Intent =
            Intent(ctx, DetailActivity::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_BEGIN, begin).putExtra(EXTRA_END, end)
                .setData(Uri.parse("agenda://event/$id/$begin")) // une notification par occurrence

        /** « Vendredi 4 décembre · 14:00 – 15:30 », « Du 4 déc. au 6 déc. »… */
        fun whenLabel(start: Long, end: Long, allDay: Boolean): String {
            val today = Days.today()
            if (allDay) {
                val utc = TimeZone.getTimeZone("UTC")
                val s = Days.dayOf(start, utc)
                val e = maxOf(s, Days.dayOf(end - 1, utc))
                return if (s == e) Days.relative(s, today) + "\nToute la journée"
                else "Du ${Days.long(s, today)}\nau ${Days.long(e, today)}"
            }
            val s = Days.dayOf(start)
            val e = Days.dayOf(maxOf(start, end - 1))
            val st = Days.time(Days.minuteOf(start))
            val et = Days.time(Days.minuteOf(end))
            return if (s == e) "${Days.relative(s, today)}\n$st – $et"
            else "Du ${Days.long(s, today)}, $st\nau ${Days.long(e, today)}, $et"
        }
    }
}

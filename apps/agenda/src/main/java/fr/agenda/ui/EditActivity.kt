package fr.agenda.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.agenda.App
import fr.agenda.R
import fr.agenda.data.Cal
import fr.agenda.data.CalInfo
import fr.agenda.data.Days
import fr.agenda.data.Draft
import fr.agenda.data.Freq
import fr.agenda.data.Rule
import fr.agenda.data.Rules
import fr.agenda.databinding.ActivityEditBinding
import fr.suite.core.ui.Accent
import java.util.Calendar
import java.util.TimeZone
import kotlin.concurrent.thread

/** Nouvel événement, ou modification (d'une occurrence ou de toute la série). */
class EditActivity : AppCompatActivity() {
    private lateinit var b: ActivityEditBinding
    private val prefs get() = App.instance.prefs
    private val utc = TimeZone.getTimeZone("UTC")

    private var original: Draft? = null
    private var calendars: List<CalInfo> = emptyList()
    private var calendarId = 0L
    private var allDay = false
    private var startDay = Days.today()
    private var startMin = 9 * 60
    private var endDay = Days.today()
    private var endMin = 10 * 60
    private var rule = Rule()
    private var reminders = mutableListOf<Int>()
    private var loaded = false

    private val eventId get() = intent.getLongExtra(EXTRA_ID, 0)
    private val occBegin get() = intent.getLongExtra(EXTRA_BEGIN, 0)
    private val occEnd get() = intent.getLongExtra(EXTRA_END, 0)

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityEditBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        if (!Cal.granted(this)) { finish(); return }
        b.close.setOnClickListener { leave() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() = leave() })
        b.save.setOnClickListener { save() }
        b.allDayRow.setOnClickListener { b.allDay.toggle() }
        b.allDay.setOnCheckedChangeListener { _, on -> allDay = on; render() }
        b.startDate.setOnClickListener { pickDate(startDay) { d -> val len = Days.between(startDay, endDay); startDay = d; endDay = Days.add(d, len); render() } }
        b.endDate.setOnClickListener { pickDate(endDay) { d -> endDay = d; fixEnd(); render() } }
        b.startTime.setOnClickListener {
            pickTime(startMin) { m ->
                val dur = duration()
                startMin = m
                setEndFromDuration(dur)
                render()
            }
        }
        b.endTime.setOnClickListener { pickTime(endMin) { m -> endMin = m; fixEnd(); render() } }
        b.repeatRow.setOnClickListener { pickRule() }
        b.calendarRow.setOnClickListener { pickCalendar() }
        b.addReminder.setOnClickListener { addReminder() }

        if (savedInstanceState != null) restore(savedInstanceState)
        thread {
            val cals = runCatching { Cal.calendars(this).filter { it.writable } }.getOrDefault(emptyList())
            val e = if (eventId > 0 && savedInstanceState == null) runCatching { Cal.event(this, eventId) }.getOrNull() else null
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                calendars = cals
                if (cals.isEmpty()) { Toast.makeText(this, "Aucun agenda où écrire", Toast.LENGTH_LONG).show(); finish(); return@runOnUiThread }
                if (savedInstanceState == null) {
                    if (eventId > 0) {
                        if (e == null) { finish(); return@runOnUiThread }
                        fill(e)
                    } else fillNew()
                } else if (eventId > 0) {
                    thread { val o = runCatching { Cal.event(this, eventId) }.getOrNull(); runOnUiThread { original = o } }
                }
                loaded = true
                render()
                if (eventId == 0L && savedInstanceState == null) b.title.requestFocus()
            }
        }
    }

    private fun fillNew() {
        val day = intent.getIntExtra(EXTRA_DAY, Days.today())
        var minute = intent.getIntExtra(EXTRA_MINUTE, -1)
        if (minute < 0) minute = if (day == Days.today()) minOf(23 * 60, (Days.minuteOf(System.currentTimeMillis()) / 60 + 1) * 60) else 9 * 60
        startDay = day; startMin = minute
        endDay = day; endMin = minute + 60
        if (endMin >= 1440) { endDay = Days.add(day, 1); endMin -= 1440 }
        calendarId = calendars.firstOrNull { it.id == prefs.lastCalendar }?.id
            ?: calendars.firstOrNull { it.ours }?.id ?: calendars.first().id
        reminders = if (prefs.defaultReminder >= 0) mutableListOf(prefs.defaultReminder) else mutableListOf()
    }

    private fun fill(e: Draft) {
        original = e
        val start = if (occBegin > 0) occBegin else e.start
        val end = if (occBegin > 0 && occEnd >= occBegin) occEnd else e.end
        allDay = e.allDay
        if (allDay) {
            startDay = Days.dayOf(start, utc)
            endDay = maxOf(startDay, Days.dayOf(end - 1, utc))
        } else {
            startDay = Days.dayOf(start); startMin = Days.minuteOf(start)
            endDay = Days.dayOf(end); endMin = Days.minuteOf(end)
        }
        rule = Rules.parse(e.rrule)
        reminders = e.reminders.toMutableList()
        calendarId = e.calendarId
        b.title.setText(e.title)
        b.place.setText(e.location)
        b.notes.setText(e.description)
        b.allDay.isChecked = allDay
    }

    private fun duration() = Days.between(startDay, endDay) * 1440 + endMin - startMin

    private fun setEndFromDuration(dur: Int) {
        val total = startMin + maxOf(dur, 0)
        endDay = Days.add(startDay, total / 1440)
        endMin = total % 1440
    }

    /** La fin ne précède jamais le début. */
    private fun fixEnd() {
        if (endDay < startDay) endDay = startDay
        if (!allDay && endDay == startDay && endMin < startMin) setEndFromDuration(60)
    }

    private fun render() {
        if (b.allDay.isChecked != allDay) b.allDay.isChecked = allDay
        val today = Days.today()
        b.startDate.text = Days.long(startDay, today).replaceFirstChar { it.uppercase() }
        b.endDate.text = Days.long(endDay, today).replaceFirstChar { it.uppercase() }
        b.startTime.text = Days.time(startMin)
        b.endTime.text = Days.time(endMin)
        b.startTime.isVisible = !allDay
        b.endTime.isVisible = !allDay
        b.repeat.text = Rules.label(rule)
        val cal = calendars.firstOrNull { it.id == calendarId }
        b.calendar.text = cal?.let { if (it.ours) it.name else "${it.name} (${it.accountName})" } ?: "Choisir un agenda"
        b.calendarColor.setBackgroundColor(cal?.color ?: CalColors.DEFAULT)
        b.reminders.removeAllViews()
        reminders.sorted().forEach { m ->
            val row = LayoutInflater.from(this).inflate(R.layout.item_reminder, b.reminders, false)
            row.findViewById<TextView>(R.id.label).text = Rules.reminderLabel(m, allDay)
            row.setOnClickListener { reminders.remove(m); render() }
            row.contentDescription = "Retirer le rappel ${Rules.reminderLabel(m, allDay)}"
            b.reminders.addView(row)
        }
        b.addReminder.isVisible = reminders.size < 5
    }

    // ------------------------------------------------------------------ choix

    private fun pickDate(day: Int, then: (Int) -> Unit) {
        val d = DatePickerDialog(this, { _, y, m, dom -> then(Days.of(y, m + 1, dom)) }, Days.year(day), Days.month(day) - 1, Days.dom(day))
        d.datePicker.firstDayOfWeek = Calendar.MONDAY
        d.show()
    }

    private fun pickTime(min: Int, then: (Int) -> Unit) {
        TimePickerDialog(this, { _, h, m -> then(h * 60 + m) }, min / 60, min % 60, true).show()
    }

    private fun pickRule() {
        val freqs = Freq.entries
        val labels = freqs.map { it.label }.toMutableList()
        if (rule.custom != null) labels += "Garder la répétition personnalisée"
        MaterialAlertDialogBuilder(this)
            .setTitle("Répéter")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i >= freqs.size) return@setItems
                val f = freqs[i]
                if (f == Freq.NONE) { rule = Rule(); render(); return@setItems }
                MaterialAlertDialogBuilder(this)
                    .setTitle(f.label)
                    .setItems(arrayOf("Sans fin", "Jusqu'à une date…")) { _, j ->
                        if (j == 0) { rule = Rule(f); render() }
                        else pickDate(Days.addMonths(startDay, 3)) { d -> rule = Rule(f, untilDay = maxOf(d, startDay)); render() }
                    }
                    .show()
            }
            .show()
    }

    private fun pickCalendar() {
        if (calendars.size < 2) return
        val labels = calendars.map { if (it.ours) it.name else "${it.name} (${it.accountName})" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Agenda")
            .setSingleChoiceItems(labels, calendars.indexOfFirst { it.id == calendarId }) { d, i ->
                calendarId = calendars[i].id
                render()
                d.dismiss()
            }
            .show()
    }

    private fun addReminder() {
        val choices = Rules.REMINDERS.filter { it !in reminders }
        MaterialAlertDialogBuilder(this)
            .setTitle("Rappel")
            .setItems(choices.map { Rules.reminderLabel(it, allDay) }.toTypedArray()) { _, i -> reminders.add(choices[i]); render() }
            .show()
    }

    // ------------------------------------------------------------------ enregistrement

    private fun draft(): Draft {
        val (start, end) = if (allDay) Days.at(startDay, 0, utc) to Days.at(Days.add(endDay, 1), 0, utc)
        else Days.at(startDay, startMin) to Days.at(endDay, endMin)
        return Draft(
            id = eventId, calendarId = calendarId, title = b.title.text.toString().trim(), location = b.place.text.toString().trim(),
            description = b.notes.text.toString().trim(), allDay = allDay, start = start, end = maxOf(end, start),
            tz = original?.tz?.takeIf { !it.equals("UTC", true) } ?: TimeZone.getDefault().id,
            rrule = Rules.build(rule, allDay), reminders = reminders.sorted(),
        )
    }

    private fun save() {
        if (!loaded) return
        val d = draft()
        if (d.title.isEmpty()) { b.title.error = "Donne un titre"; b.title.requestFocus(); return }
        val o = original
        if (o != null && o.rrule != null && occBegin > 0) {
            var pick = 0
            MaterialAlertDialogBuilder(this)
                .setTitle("Modifier l'événement répété")
                .setSingleChoiceItems(arrayOf("Cet événement seulement", "Tous les événements de la série"), 0) { _, i -> pick = i }
                .setNegativeButton("Annuler", null)
                .setPositiveButton("Enregistrer") { _, _ ->
                    if (pick == 0) write { Cal.saveOccurrence(this, o.id, occBegin, d.copy(calendarId = o.calendarId)) }
                    else write {
                        // Toute la série : même décalage que l'occurrence modifiée.
                        val series = if (d.rrule == null) d else {
                            val start = o.start + (d.start - occBegin)
                            d.copy(start = start, end = start + (d.end - d.start))
                        }
                        Cal.save(this, series, o)
                    }
                }
                .show()
            return
        }
        write { Cal.save(this, d, o) }
    }

    private fun write(action: () -> Unit) {
        b.save.isEnabled = false
        prefs.lastCalendar = calendarId
        thread {
            val r = runCatching(action)
            runOnUiThread {
                if (r.isSuccess) { setResult(RESULT_OK); finish() }
                else {
                    b.save.isEnabled = true
                    Toast.makeText(this, "Enregistrement impossible", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun leave() {
        val typed = eventId == 0L && (b.title.text.isNotBlank() || b.notes.text.isNotBlank() || b.place.text.isNotBlank())
        if (!typed) { finish(); return }
        MaterialAlertDialogBuilder(this)
            .setMessage("Abandonner ce nouvel événement ?")
            .setNegativeButton("Continuer", null)
            .setPositiveButton("Abandonner") { _, _ -> finish() }
            .show()
    }

    // ------------------------------------------------------------------ rotation

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putLong("cal", calendarId); out.putBoolean("allDay", allDay)
        out.putInt("sd", startDay); out.putInt("sm", startMin); out.putInt("ed", endDay); out.putInt("em", endMin)
        out.putString("rule", Rules.build(rule, allDay)); out.putIntArray("rem", reminders.toIntArray())
    }

    private fun restore(s: Bundle) {
        calendarId = s.getLong("cal"); allDay = s.getBoolean("allDay")
        startDay = s.getInt("sd"); startMin = s.getInt("sm"); endDay = s.getInt("ed"); endMin = s.getInt("em")
        rule = Rules.parse(s.getString("rule")); reminders = s.getIntArray("rem")?.toMutableList() ?: mutableListOf()
    }

    companion object {
        private const val EXTRA_ID = "id"
        private const val EXTRA_BEGIN = "begin"
        private const val EXTRA_END = "end"
        private const val EXTRA_DAY = "day"
        private const val EXTRA_MINUTE = "minute"

        fun newIntent(ctx: Context, day: Int, minute: Int): Intent =
            Intent(ctx, EditActivity::class.java).putExtra(EXTRA_DAY, day).putExtra(EXTRA_MINUTE, minute)

        fun editIntent(ctx: Context, id: Long, begin: Long, end: Long): Intent =
            Intent(ctx, EditActivity::class.java).putExtra(EXTRA_ID, id).putExtra(EXTRA_BEGIN, begin).putExtra(EXTRA_END, end)
    }
}

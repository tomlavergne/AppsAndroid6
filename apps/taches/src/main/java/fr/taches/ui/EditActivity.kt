package fr.taches.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import fr.taches.App
import fr.taches.alarm.Scheduler
import fr.taches.data.Repeat
import fr.taches.data.Task
import fr.taches.data.Tasks
import fr.taches.databinding.ActivityEditBinding
import fr.suite.core.ui.Accent

/**
 * Fiche d'une tâche : titre, note, liste, échéance, rappel, répétition.
 * Ouverte aussi par les autres apps de la suite (« fr.taches.action.ADD », titre et texte préremplis).
 */
class EditActivity : AppCompatActivity() {
    private lateinit var b: ActivityEditBinding
    private val db get() = App.instance.db
    private var original: Task? = null

    // Réglages en cours (enregistrés seulement avec « Enregistrer »).
    private var listId = 0L
    private var dueDay = 0
    private var remindMin = -1
    private var repeat = Repeat.NONE

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityEditBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        val lists = db.lists()
        val id = intent.getLongExtra(EXTRA_ID, 0)
        original = if (id != 0L) db.task(id) else null
        if (id != 0L && original == null) {
            Toast.makeText(this, "Cette tâche n'existe plus.", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val o = original
        if (savedInstanceState != null) {
            listId = savedInstanceState.getLong("list")
            dueDay = savedInstanceState.getInt("due")
            remindMin = savedInstanceState.getInt("remind")
            repeat = Repeat.of(savedInstanceState.getString("repeat"))
        } else if (o != null) {
            listId = o.listId; dueDay = o.dueDay; remindMin = o.remindMin; repeat = o.repeat
            b.name.setText(o.title)
            b.note.setText(o.note)
        } else {
            listId = intent.getLongExtra(EXTRA_LIST, 0)
            dueDay = intent.getIntExtra(EXTRA_DUE, 0)
            b.name.setText(intent.getStringExtra(Intent.EXTRA_TITLE).orEmpty().take(500))
            b.note.setText(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        }
        if (lists.none { it.id == listId }) listId = lists.first().id

        b.heading.text = if (o == null) "Nouvelle tâche" else "Tâche"
        b.back.setOnClickListener { leave() }
        b.save.setOnClickListener { save() }
        b.listRow.setOnClickListener { chooseList() }
        b.dueRow.setOnClickListener { chooseDay() }
        b.dueClear.setOnClickListener { dueDay = 0; remindMin = -1; repeat = Repeat.NONE; show() }
        b.remindRow.setOnClickListener { chooseTime() }
        b.remindClear.setOnClickListener { remindMin = -1; show() }
        b.repeatRow.setOnClickListener { chooseRepeat() }
        b.delete.visibility = if (o == null) View.GONE else View.VISIBLE
        b.delete.setOnClickListener { delete() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        if (savedInstanceState == null && o == null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            b.name.requestFocus()
            b.name.setSelection(b.name.text.length)
        }
        // Sélecteurs restés ouverts pendant une rotation : on les rebranche.
        @Suppress("UNCHECKED_CAST")
        (supportFragmentManager.findFragmentByTag(TAG_DAY) as? MaterialDatePicker<Long>)?.let { attachDay(it) }
        (supportFragmentManager.findFragmentByTag(TAG_TIME) as? MaterialTimePicker)?.let { attachTime(it) }
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("list", listId)
        outState.putInt("due", dueDay)
        outState.putInt("remind", remindMin)
        outState.putString("repeat", repeat.name)
    }

    private val today get() = Tasks.today(System.currentTimeMillis())

    private fun show() {
        b.listValue.text = db.lists().firstOrNull { it.id == listId }?.name
        b.dueValue.text = if (dueDay == 0) "Aucune" else Tasks.dueLabel(dueDay, today).let {
            if (it.startsWith("En retard") || it == "Hier") Tasks.date(dueDay, today) + " (en retard)" else it
        }
        b.dueClear.visibility = if (dueDay == 0) View.GONE else View.VISIBLE
        b.remindValue.text = if (remindMin < 0) "Aucun" else Tasks.time(remindMin)
        b.remindClear.visibility = if (remindMin < 0) View.GONE else View.VISIBLE
        b.repeatValue.text = Tasks.repeatLabel(repeat, 1)
    }

    // --- Choix ---

    private fun chooseList() {
        val lists = db.lists()
        MaterialAlertDialogBuilder(this)
            .setTitle("Liste")
            .setSingleChoiceItems(lists.map { it.name }.toTypedArray(), lists.indexOfFirst { it.id == listId }) { d, i ->
                listId = lists[i].id; show(); d.dismiss()
            }
            .show()
    }

    private fun chooseDay() {
        val d = if (dueDay == 0) today else dueDay
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText("Échéance")
            .setSelection(Tasks.epochDay(d) * DAY_MS)
            .build()
        attachDay(picker)
        picker.show(supportFragmentManager, TAG_DAY)
    }

    /** Le sélecteur renvoie minuit UTC du jour choisi. */
    private fun attachDay(p: MaterialDatePicker<Long>) {
        p.addOnPositiveButtonClickListener { ms ->
            dueDay = Tasks.fromEpochDay(Math.floorDiv(ms, DAY_MS))
            show()
        }
    }

    private fun chooseTime() {
        val start = if (remindMin >= 0) remindMin else 9 * 60
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(start / 60)
            .setMinute(start % 60)
            .setTitleText("Rappel")
            .build()
        attachTime(picker)
        picker.show(supportFragmentManager, TAG_TIME)
    }

    private fun attachTime(p: MaterialTimePicker) {
        p.addOnPositiveButtonClickListener {
            remindMin = p.hour * 60 + p.minute
            // Pas d'échéance : aujourd'hui, ou demain si l'heure est passée.
            if (dueDay == 0) {
                val now = System.currentTimeMillis()
                dueDay = if (Tasks.at(today, remindMin) > now) today else Tasks.addDays(today, 1)
            }
            show()
            askNotificationsIfNeeded()
        }
    }

    private fun chooseRepeat() {
        val all = Repeat.entries
        MaterialAlertDialogBuilder(this)
            .setTitle("Répétition")
            .setSingleChoiceItems(all.map { it.label }.toTypedArray(), all.indexOf(repeat)) { d, i ->
                repeat = all[i]
                if (repeat != Repeat.NONE && dueDay == 0) dueDay = today
                show()
                d.dismiss()
            }
            .show()
    }

    /** Android 13+ : sans cette autorisation, les rappels ne s'affichent pas. */
    private fun askNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // --- Enregistrement ---

    private fun build(): Task {
        val o = original ?: Task(created = System.currentTimeMillis())
        var t = o.copy(
            listId = listId,
            title = b.name.text.toString().trim().replace('\n', ' '),
            note = b.note.text.toString().trim(),
            dueDay = dueDay,
            remindMin = if (dueDay == 0) -1 else remindMin,
            repeat = if (dueDay == 0) Repeat.NONE else repeat,
            repeatEvery = 1,
            anchor = when {
                dueDay == 0 -> 0
                dueDay != o.dueDay || o.anchor == 0 -> Tasks.dom(dueDay)
                else -> o.anchor
            },
        )
        if (original != null && listId != o.listId) t = t.copy(position = Int.MAX_VALUE / 2)
        // Échéance ou heure changée : le rappel repart de zéro (un rappel déjà passé n'est pas montré).
        if (t.dueDay != o.dueDay || t.remindMin != o.remindMin || original == null) {
            val at = Tasks.reminder(t.copy(snoozeAt = 0))
            t = t.copy(snoozeAt = 0, notified = if (at in 1..System.currentTimeMillis()) at else 0)
        }
        return t
    }

    private fun changed(): Boolean {
        val o = original ?: return b.name.text.isNotBlank() || b.note.text.isNotBlank()
        val t = build()
        return t.title != o.title || t.note != o.note || t.listId != o.listId || t.dueDay != o.dueDay ||
            t.remindMin != o.remindMin || t.repeat != o.repeat
    }

    private fun save() {
        val t = build()
        if (t.title.isEmpty()) {
            Toast.makeText(this, "Écris d'abord la tâche.", Toast.LENGTH_SHORT).show()
            b.name.requestFocus()
            return
        }
        val id = db.save(t)
        Scheduler.changed(this, id)
        if (original == null && callingActivity == null && intent.action == ACTION_ADD) {
            val list = db.lists().firstOrNull { it.id == t.listId }?.name.orEmpty()
            Toast.makeText(this, "Tâche ajoutée dans « $list »", Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    private fun leave() {
        if (!changed()) { finish(); return }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (original == null) "Abandonner la tâche ?" else "Abandonner les modifications ?")
            .setPositiveButton("Abandonner") { _, _ -> finish() }
            .setNegativeButton("Continuer", null)
            .setNeutralButton("Enregistrer") { _, _ -> save() }
            .show()
    }

    private fun delete() {
        val o = original ?: return
        db.delete(o.id)
        Scheduler.changed(this, o.id)
        Toast.makeText(this, "Tâche supprimée", Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_LIST = "list"
        const val EXTRA_DUE = "due"
        const val ACTION_ADD = "fr.taches.action.ADD"
        private const val TAG_DAY = "day"
        private const val TAG_TIME = "time"
        private const val DAY_MS = 24 * 3600 * 1000L
    }
}

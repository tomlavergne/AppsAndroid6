package fr.habitudes.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import fr.habitudes.App
import fr.habitudes.R
import fr.habitudes.alarm.Scheduler
import fr.habitudes.data.Days
import fr.habitudes.data.Freq
import fr.habitudes.data.Habit
import fr.habitudes.data.Kind
import fr.habitudes.data.Moment
import fr.habitudes.databinding.ActivityEditBinding
import fr.suite.core.ui.Accent

/** Créer ou modifier une habitude : nom, type, fréquence, moment, rappel. */
class EditActivity : AppCompatActivity() {
    private lateinit var b: ActivityEditBinding
    private val db get() = App.instance.db
    private var original: Habit? = null
    private var times = 3
    private var remindMin = 8 * 60
    private val dayChips = mutableListOf<Chip>()
    private val momentChips = mutableMapOf<Moment, Chip>()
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
        val o = intent.getLongExtra(EXTRA_ID, 0).takeIf { it != 0L }?.let { db.habit(it) }
        original = o
        b.title.text = if (o == null) "Nouvelle habitude" else "Modifier"

        Days.LETTERS.forEachIndexed { i, letter ->
            val chip = Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                text = letter
                isCheckable = true
                contentDescription = Days.weekdayName(i)
                setEnsureMinTouchTargetSize(false)
            }
            dayChips += chip
            b.days.addView(chip)
        }
        Moment.entries.forEach { m ->
            val chip = Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                text = m.label
                isCheckable = true
            }
            momentChips[m] = chip
            b.moment.addView(chip)
        }

        val h = o ?: Habit(name = "", created = Days.today())
        if (savedInstanceState == null) {
            b.name.setText(h.name)
            b.kind.check(when (h.kind) { Kind.CHECK -> R.id.kindCheck; Kind.AMOUNT -> R.id.kindAmount; Kind.AVOID -> R.id.kindAvoid })
            b.goal.setText(if (h.kind == Kind.AMOUNT) h.goal.toString() else "")
            b.unit.setText(h.unit)
            b.freq.check(when (h.freq) { Freq.DAILY -> R.id.freqDaily; Freq.DAYS -> R.id.freqDays; Freq.WEEKLY -> R.id.freqWeekly; Freq.MONTHLY -> R.id.freqMonthly })
            dayChips.forEachIndexed { i, c -> c.isChecked = (h.days shr i) and 1 == 1 }
            momentChips[h.moment]?.isChecked = true
            times = h.times
            b.remind.isChecked = h.remindMin >= 0
            if (h.remindMin >= 0) remindMin = h.remindMin
        } else {
            times = savedInstanceState.getInt("times", 3)
            remindMin = savedInstanceState.getInt("remind", remindMin)
        }

        b.close.setOnClickListener { leave() }
        b.save.setOnClickListener { save() }
        b.kind.setOnCheckedStateChangeListener { _, _ -> show() }
        b.freq.setOnCheckedChangeListener { _, _ -> show() }
        b.timesMinus.setOnClickListener { times--; show() }
        b.timesPlus.setOnClickListener { times++; show() }
        b.remind.setOnCheckedChangeListener { _, on -> if (on) askNotificationsIfNeeded(); show() }
        b.remindTime.setOnClickListener { pickTime() }
        (supportFragmentManager.findFragmentByTag(TAG_TIME) as? MaterialTimePicker)?.let { attachTime(it) }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        if (savedInstanceState == null && o == null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            b.name.requestFocus()
        }
        show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("times", times)
        outState.putInt("remind", remindMin)
    }

    private val kind get() = when (b.kind.checkedChipId) { R.id.kindAmount -> Kind.AMOUNT; R.id.kindAvoid -> Kind.AVOID; else -> Kind.CHECK }
    private val freq get() = when (b.freq.checkedRadioButtonId) {
        R.id.freqDays -> Freq.DAYS; R.id.freqWeekly -> Freq.WEEKLY; R.id.freqMonthly -> Freq.MONTHLY; else -> Freq.DAILY
    }

    private fun show() {
        val k = kind
        val f = freq
        b.kindHint.text = when (k) {
            Kind.CHECK -> "Tu coches les jours où c'est fait."
            Kind.AMOUNT -> "Tu notes une quantité ; le jour est réussi quand l'objectif est atteint."
            Kind.AVOID -> "Tu notes seulement les écarts : chaque jour sans écart compte dans la série."
        }
        b.amountBox.isVisible = k == Kind.AMOUNT
        b.freqBox.isVisible = k != Kind.AVOID
        b.days.isVisible = f == Freq.DAYS
        b.timesBox.isVisible = f == Freq.WEEKLY || f == Freq.MONTHLY
        val max = if (f == Freq.WEEKLY) 6 else 30
        times = times.coerceIn(1, max)
        b.times.text = times.toString()
        b.timesMinus.isEnabled = times > 1
        b.timesPlus.isEnabled = times < max
        b.timesLabel.text = if (f == Freq.WEEKLY) "fois par semaine" else "fois par mois"
        b.remindTime.isVisible = b.remind.isChecked
        b.remindTime.text = Days.time(remindMin)
        b.remindHint.text = when {
            !b.remind.isChecked -> ""
            k == Kind.AVOID -> "Une notification chaque jour pour t'encourager."
            f == Freq.DAYS -> "Les jours prévus, sauf si c'est déjà fait."
            f == Freq.WEEKLY || f == Freq.MONTHLY -> "Chaque jour, tant que l'objectif de la période n'est pas atteint."
            else -> "Chaque jour, sauf si c'est déjà fait."
        }
        b.remindHint.isVisible = b.remind.isChecked
    }

    private fun pickTime() {
        val p = MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(remindMin / 60).setMinute(remindMin % 60)
            .setTitleText("Heure du rappel")
            .build()
        attachTime(p)
        p.show(supportFragmentManager, TAG_TIME)
    }

    private fun attachTime(p: MaterialTimePicker) {
        p.addOnPositiveButtonClickListener { remindMin = p.hour * 60 + p.minute; show() }
    }

    private fun askNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun build(): Habit? {
        val name = b.name.text.toString().trim()
        if (name.isEmpty()) { b.name.error = "Donne-lui un nom"; return null }
        val k = kind
        var f = freq
        var mask = dayChips.foldIndexed(0) { i, acc, c -> if (c.isChecked) acc or (1 shl i) else acc }
        if (f == Freq.DAYS && mask == 0) { f = Freq.DAILY; mask = Habit.ALL_DAYS }
        if (f == Freq.DAYS && mask == Habit.ALL_DAYS) f = Freq.DAILY
        val goal = if (k == Kind.AMOUNT) (b.goal.text.toString().toIntOrNull() ?: 0) else 1
        if (k == Kind.AMOUNT && goal < 1) { b.goal.error = "Au moins 1"; return null }
        val base = original ?: Habit(name = name, created = Days.today())
        return base.copy(
            name = name, kind = k, goal = goal,
            unit = if (k == Kind.AMOUNT) b.unit.text.toString().trim() else "",
            freq = if (k == Kind.AVOID) Freq.DAILY else f,
            days = if (f == Freq.DAYS) mask else Habit.ALL_DAYS,
            times = times,
            moment = momentChips.entries.firstOrNull { it.value.isChecked }?.key ?: Moment.ANY,
            remindMin = if (b.remind.isChecked) remindMin else -1,
        )
    }

    private fun save() {
        val h = build() ?: return
        val id = db.save(h)
        App.instance.prefs.lastCheck = System.currentTimeMillis()
        Scheduler.changed(this, h.copy(id = id))
        finish()
    }

    /** Quitter sans enregistrer : on demande seulement si quelque chose a été changé. */
    private fun leave() {
        val h = build()
        val o = original
        val changed = if (o == null) b.name.text.toString().isNotBlank() else h != o
        if (!changed) { finish(); return }
        MaterialAlertDialogBuilder(this)
            .setTitle("Abandonner les modifications ?")
            .setNegativeButton("Continuer", null)
            .setPositiveButton("Abandonner") { _, _ -> finish() }
            .show()
    }

    companion object {
        const val EXTRA_ID = "id"
        private const val TAG_TIME = "time"
    }
}

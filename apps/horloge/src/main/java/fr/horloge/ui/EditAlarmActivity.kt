package fr.horloge.ui

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.horloge.App
import fr.horloge.alarm.Notifs
import fr.horloge.alarm.Scheduler
import fr.horloge.data.Alarm
import fr.horloge.data.Alarms
import fr.horloge.databinding.ActivityEditAlarmBinding
import fr.suite.core.ui.Accent
import fr.suite.core.ui.R as UiR
import java.util.Calendar

/** Nouveau réveil ou modification : heure, jours, nom, sonnerie, vibreur, volume progressif, rappel. */
class EditAlarmActivity : AppCompatActivity() {
    private lateinit var b: ActivityEditAlarmBinding
    private val store get() = App.instance.store
    private var original: Alarm? = null
    private var days = 0
    private var ringtone: String? = null
    private var snooze = 10
    private val dayViews = mutableListOf<TextView>()

    /** Sonneries d'alarme du téléphone (sélecteur d'Android). */
    private val pickTone = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode != RESULT_OK) return@registerForActivityResult
        @Suppress("DEPRECATION")
        val uri = r.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        ringtone = uri?.takeIf { it != RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) }?.toString()
        showTone()
    }

    /** Un fichier audio : l'accès est gardé pour pouvoir le jouer plus tard, au moment du réveil. */
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        ringtone = uri.toString()
        showTone()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(store.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityEditAlarmBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        original = intent.getIntExtra(EXTRA_ID, -1).takeIf { it >= 0 }?.let { store.alarm(it) }
        val a = original ?: Alarm(
            id = -1,
            hour = intent.getIntExtra(AlarmClock.EXTRA_HOUR, 7).coerceIn(0, 23),
            minute = intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).coerceIn(0, 59),
            days = requestDays(intent),
            label = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty(),
            vibrate = intent.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true),
        )
        b.title.text = if (original == null) "Nouveau réveil" else "Modifier le réveil"
        b.back.setOnClickListener { finish() }
        b.save.setOnClickListener { save() }

        setup(b.hour, 23) { it.toString() }
        setup(b.minute, 59) { "%02d".format(it) }
        if (savedInstanceState == null) {
            b.hour.value = a.hour
            b.minute.value = a.minute
            b.label.setText(a.label)
            b.vibrate.isChecked = a.vibrate
            b.progressive.isChecked = a.progressive
        }
        days = savedInstanceState?.getInt("days") ?: a.days
        ringtone = if (savedInstanceState != null) savedInstanceState.getString("ringtone") else a.ringtone
        snooze = savedInstanceState?.getInt("snooze") ?: a.snooze

        buildDays()
        showTone()
        showSnooze()
        b.toneRow.setOnClickListener { chooseTone() }
        b.vibrateRow.setOnClickListener { b.vibrate.toggle() }
        b.progressiveRow.setOnClickListener { b.progressive.toggle() }
        b.snoozeRow.setOnClickListener { chooseSnooze() }
        b.delete.visibility = if (original == null) View.GONE else View.VISIBLE
        b.delete.setOnClickListener { delete() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("days", days)
        outState.putString("ringtone", ringtone)
        outState.putInt("snooze", snooze)
    }

    private fun setup(p: NumberPicker, max: Int, label: (Int) -> String) {
        p.minValue = 0
        p.maxValue = max
        p.displayedValues = Array(max + 1) { label(it) }
        p.wrapSelectorWheel = true
        p.descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
    }

    // --- Jours ---

    private fun buildDays() {
        val d = resources.displayMetrics.density
        val size = (36 * d).toInt()
        val gap = (2 * d).toInt()
        b.days.removeAllViews()
        dayViews.clear()
        Alarms.DAY_SHORT.forEachIndexed { i, letter ->
            val v = TextView(this).apply {
                text = letter
                gravity = Gravity.CENTER
                textSize = 16f
                contentDescription = arrayOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")[i]
                setOnClickListener { days = days xor (1 shl i); showDays() }
            }
            b.days.addView(v, LinearLayout.LayoutParams(size, size).apply { marginStart = gap; marginEnd = gap })
            dayViews += v
        }
        showDays()
    }

    private fun showDays() {
        val on = MaterialColors.getColor(b.days, androidx.appcompat.R.attr.colorPrimary)
        val onText = MaterialColors.getColor(b.days, com.google.android.material.R.attr.colorOnPrimary)
        val off = ContextCompat.getColor(this, UiR.color.surface_high)
        val offText = ContextCompat.getColor(this, UiR.color.on_bg)
        dayViews.forEachIndexed { i, v ->
            val sel = days and (1 shl i) != 0
            v.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (sel) on else off)
            }
            v.setTextColor(if (sel) onText else offText)
            v.isSelected = sel
        }
        b.daysLabel.text = Alarms.daysLabel(days)
    }

    // --- Sonnerie ---

    private fun chooseTone() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Sonnerie")
            .setItems(arrayOf("Sonneries du téléphone…", "Fichier audio…", "Sonnerie de réveil par défaut")) { _, w ->
                when (w) {
                    0 -> runCatching {
                        pickTone.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Sonnerie du réveil")
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                                ringtone?.let { Uri.parse(it) } ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)))
                    }.onFailure { toast("Aucun sélecteur de sonnerie sur ce téléphone") }
                    1 -> runCatching { pickFile.launch(arrayOf("audio/*")) }.onFailure { toast("Impossible d'ouvrir les fichiers") }
                    else -> { ringtone = null; showTone() }
                }
            }
            .show()
    }

    private fun showTone() {
        b.toneName.text = toneName(this, ringtone)
    }

    // --- Rappel ---

    private val snoozeChoices = intArrayOf(5, 10, 15, 20, 30)

    private fun chooseSnooze() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Durée du rappel")
            .setSingleChoiceItems(snoozeChoices.map { "$it minutes" }.toTypedArray(), snoozeChoices.indexOf(snooze)) { d, w ->
                snooze = snoozeChoices[w]
                showSnooze()
                d.dismiss()
            }
            .show()
    }

    private fun showSnooze() {
        b.snoozeValue.text = "$snooze minutes"
    }

    // --- Enregistrer, supprimer ---

    private fun save() {
        val now = System.currentTimeMillis()
        val a = Alarm(
            id = original?.id ?: store.newId(),
            hour = b.hour.value,
            minute = b.minute.value,
            days = days,
            enabled = true,
            label = b.label.text?.toString().orEmpty().trim(),
            ringtone = ringtone,
            vibrate = b.vibrate.isChecked,
            progressive = b.progressive.isChecked,
            snooze = snooze,
            snoozedUntil = 0,
        )
        store.save(a)
        Notifs.cancelSnooze(this, a.id)
        Scheduler.reschedule(this)
        toast("Réveil réglé : sonne " + Alarms.inLabel(Alarms.next(a, now) - now))
        finish()
    }

    private fun delete() {
        val a = original ?: return
        MaterialAlertDialogBuilder(this)
            .setMessage("Supprimer le réveil de ${Alarms.time(a.hour, a.minute)} ?")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                store.delete(a.id)
                Notifs.cancelSnooze(this, a.id)
                Scheduler.reschedule(this)
                finish()
            }
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    companion object {
        private const val EXTRA_ID = "id"

        fun intent(ctx: Context, id: Int?) = Intent(ctx, EditAlarmActivity::class.java).apply { if (id != null) putExtra(EXTRA_ID, id) }

        /** Demande d'une autre app (SET_ALARM) : l'écran s'ouvre prérempli, on confirme avec Enregistrer. */
        fun fromRequest(ctx: Context, request: Intent) = Intent(ctx, EditAlarmActivity::class.java).apply {
            request.extras?.let { putExtras(it) }
            removeExtra(EXTRA_ID)
        }

        /** Jours de AlarmClock.EXTRA_DAYS (Calendar.SUNDAY…SATURDAY) vers nos bits (lundi = bit 0). */
        private fun requestDays(i: Intent): Int {
            val list = runCatching { i.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS) }.getOrNull() ?: return 0
            return list.filter { it in Calendar.SUNDAY..Calendar.SATURDAY }.fold(0) { acc, d -> acc or (1 shl ((d + 5) % 7)) }
        }

        /** Nom lisible d'une sonnerie. */
        fun toneName(ctx: Context, uri: String?): String {
            if (uri == null) {
                val def = runCatching {
                    RingtoneManager.getActualDefaultRingtoneUri(ctx, RingtoneManager.TYPE_ALARM)
                        ?.let { RingtoneManager.getRingtone(ctx, it)?.getTitle(ctx) }
                }.getOrNull()
                return if (def.isNullOrBlank()) "Par défaut" else "Par défaut ($def)"
            }
            val u = Uri.parse(uri)
            val name = runCatching {
                if (u.authority == "media" || u.authority == "settings") {
                    RingtoneManager.getRingtone(ctx, u)?.getTitle(ctx)
                } else {
                    ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    }?.substringBeforeLast('.')
                }
            }.getOrNull()
            return name?.takeIf { it.isNotBlank() } ?: "Sonnerie choisie"
        }
    }
}

package fr.messages.ui

import android.content.Context
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import androidx.fragment.app.FragmentManager
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import fr.messages.data.Sim
import java.util.Calendar
import java.util.TimeZone

object Dialogs {
    /** Date puis heure ; [onPicked] reçoit l'heure choisie en ms (forcément dans le futur). */
    fun pickDateTime(fm: FragmentManager, initial: Long = System.currentTimeMillis() + 3600_000L, onPicked: (Long) -> Unit) {
        val init = Calendar.getInstance().apply { timeInMillis = initial }
        // Le sélecteur de date travaille en UTC : on lui donne minuit UTC du jour voulu.
        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(init.get(Calendar.YEAR), init.get(Calendar.MONTH), init.get(Calendar.DAY_OF_MONTH))
        }
        val date = MaterialDatePicker.Builder.datePicker()
            .setTitleText("Date d'envoi")
            .setSelection(utc.timeInMillis)
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointForward.now()).build())
            .build()
        date.addOnPositiveButtonClickListener { day ->
            val d = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = day }
            val time = MaterialTimePicker.Builder()
                .setTimeFormat(TimeFormat.CLOCK_24H)
                .setHour(init.get(Calendar.HOUR_OF_DAY)).setMinute(init.get(Calendar.MINUTE))
                .setTitleText("Heure d'envoi")
                .build()
            time.addOnPositiveButtonClickListener {
                val at = Calendar.getInstance().apply {
                    clear(); set(d.get(Calendar.YEAR), d.get(Calendar.MONTH), d.get(Calendar.DAY_OF_MONTH), time.hour, time.minute)
                }.timeInMillis
                onPicked(maxOf(at, System.currentTimeMillis() + 60_000L))
            }
            time.show(fm, "time")
        }
        date.show(fm, "date")
    }

    fun pickSim(ctx: Context, sims: List<Sim>, current: Int, withDefault: Boolean, onPicked: (Int) -> Unit) {
        val labels = (if (withDefault) listOf("Selon les réglages d'Android") else emptyList()) +
            sims.map { "${it.short} · ${it.label}" + if (it.number.isNotBlank()) " (${it.number})" else "" }
        val ids = (if (withDefault) listOf(-1) else emptyList()) + sims.map { it.subId }
        MaterialAlertDialogBuilder(ctx)
            .setTitle("SIM d'envoi")
            .setSingleChoiceItems(labels.toTypedArray(), ids.indexOf(current).coerceAtLeast(0)) { d, i -> d.dismiss(); onPicked(ids[i]) }
            .show()
    }

    /** Champ texte dans une boîte de dialogue. */
    fun input(ctx: Context, title: String, initial: String, multiline: Boolean, ok: String, onOk: (String) -> Unit) {
        val d = ctx.resources.displayMetrics.density
        val field = EditText(ctx).apply {
            setText(initial)
            setSelection(initial.length)
            inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            else InputType.TYPE_CLASS_PHONE
        }
        val box = FrameLayout(ctx).apply { setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0); addView(field) }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton(ok) { _, _ -> onOk(field.text.toString()) }
            .show()
        field.requestFocus()
    }
}

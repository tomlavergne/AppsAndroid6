package fr.agenda.ui

import android.Manifest
import android.app.ProgressDialog
import android.os.Bundle
import android.text.InputType
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import fr.agenda.App
import fr.agenda.R
import fr.agenda.data.Cal
import fr.agenda.data.CalInfo
import fr.agenda.data.Rules
import fr.agenda.data.Sources
import fr.agenda.databinding.ActivityCalendarsBinding
import fr.agenda.databinding.ItemCalendarBinding
import fr.agenda.databinding.ItemDayBinding
import fr.agenda.databinding.ItemSettingBinding
import fr.agenda.sync.Subscriptions
import fr.suite.core.ui.Accent
import kotlin.concurrent.thread

/** Agendas du téléphone (affichés ou non, couleur, nom), abonnements, et réglages de l'affichage. */
class CalendarsActivity : AppCompatActivity() {
    private lateinit var b: ActivityCalendarsBinding
    private val prefs get() = App.instance.prefs
    private var calendars: List<CalInfo> = emptyList()

    private val contacts = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        prefs.birthdays = ok
        if (!ok) Toast.makeText(this, "Sans accès aux contacts, les anniversaires ne peuvent pas s'afficher", Toast.LENGTH_LONG).show()
        render()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityCalendarsBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        if (savedInstanceState == null && intent.action == ACTION_SUBSCRIBE) b.root.post { subscribe() }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        thread {
            val list = if (Cal.granted(this)) runCatching { Cal.calendars(this) }.getOrDefault(emptyList()) else emptyList()
            runOnUiThread { if (!isDestroyed) { calendars = list; render() } }
        }
    }

    // ------------------------------------------------------------------ écran

    private fun header(text: String) {
        val v = ItemDayBinding.inflate(layoutInflater, b.content, false)
        v.label.text = text
        b.content.addView(v.root)
    }

    private fun setting(icon: Int, name: String, sub: String?, checked: Boolean?, onClick: () -> Unit) {
        val v = ItemSettingBinding.inflate(layoutInflater, b.content, false)
        v.icon.setImageResource(icon)
        v.name.text = name
        v.sub.text = sub
        v.sub.isVisible = !sub.isNullOrEmpty()
        v.toggle.isVisible = checked != null
        v.toggle.isChecked = checked == true
        v.root.setOnClickListener { onClick() }
        b.content.addView(v.root)
    }

    private fun render() {
        b.content.removeAllViews()
        val groups = calendars.groupBy { if (it.ours) (if (it.subscription) "Abonnements" else "Sur ce téléphone") else it.accountName }
        val order = listOf("Sur ce téléphone", "Abonnements") + groups.keys.filter { it != "Sur ce téléphone" && it != "Abonnements" }.sorted()
        for (g in order) {
            val list = groups[g] ?: continue
            header(g)
            list.forEach { calendarRow(it) }
        }
        setting(R.drawable.ic_add, "Nouvel agenda", null, null) { newCalendar() }
        setting(R.drawable.ic_link, "S'abonner à une adresse", "Emploi du temps, club, matchs… (lien .ics ou webcal)", null) { subscribe() }

        header("Affichage")
        setting(R.drawable.ic_flag, "Jours fériés", "Les 11 jours fériés français", prefs.holidays) { prefs.holidays = !prefs.holidays; render() }
        setting(R.drawable.ic_cake, "Anniversaires des contacts", "Ceux enregistrés dans Contacts", prefs.birthdays && Sources.contactsGranted(this)) {
            if (prefs.birthdays && Sources.contactsGranted(this)) { prefs.birthdays = false; render() }
            else if (Sources.contactsGranted(this)) { prefs.birthdays = true; render() }
            else contacts.launch(Manifest.permission.READ_CONTACTS)
        }
        if (Sources.hasTasks(this)) {
            setting(R.drawable.ic_task, "Tâches", "Les tâches à échéance, à leur jour", prefs.tasks) { prefs.tasks = !prefs.tasks; render() }
        }

        header("Rappels")
        setting(R.drawable.ic_bell, "Notifications des rappels", "À couper si une autre app d'agenda les montre déjà", prefs.notify) { prefs.notify = !prefs.notify; render() }
        val def = prefs.defaultReminder
        setting(R.drawable.ic_time, "Rappel d'un nouvel événement", if (def < 0) "Aucun" else Rules.reminderLabel(def), null) { pickDefaultReminder() }
    }

    private fun calendarRow(c: CalInfo) {
        val v = ItemCalendarBinding.inflate(layoutInflater, b.content, false)
        v.color.setBackgroundColor(c.color)
        v.name.text = c.name
        v.sub.text = when {
            c.subscription && c.error.isNotEmpty() -> "Échec de la mise à jour : ${c.error}"
            c.subscription && c.lastSync > 0 -> "Mis à jour " + DateUtils.getRelativeTimeSpanString(c.lastSync, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
            c.subscription -> "Pas encore mis à jour"
            !c.writable -> "Lecture seule"
            else -> null
        }
        v.sub.isVisible = !v.sub.text.isNullOrEmpty()
        v.visible.isChecked = c.visible
        v.visible.setOnCheckedChangeListener { _, on -> thread { runCatching { Cal.setVisible(this, c, on) } } }
        v.root.setOnClickListener { calendarMenu(c) }
        b.content.addView(v.root)
    }

    // ------------------------------------------------------------------ actions

    private fun field(hint: String, value: String, type: Int): Pair<TextInputLayout, TextInputEditText> {
        val box = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle)
        val edit = TextInputEditText(box.context)
        edit.setText(value)
        edit.inputType = type
        box.hint = hint
        box.addView(edit)
        return box to edit
    }

    private fun form(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val pad = (20 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad / 2, pad, 0)
        views.forEachIndexed { i, v -> addView(v, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = pad / 2 }) }
    }

    private fun background(label: String?, work: () -> String?) {
        @Suppress("DEPRECATION")
        val wait = label?.let { ProgressDialog(this).apply { setMessage(it); setCancelable(false); show() } }
        thread {
            val msg = try { work() } catch (e: Exception) { Subscriptions.message(e) }
            runOnUiThread {
                wait?.dismiss()
                if (isDestroyed) return@runOnUiThread
                msg?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
                reload()
            }
        }
    }

    private fun newCalendar() {
        val (box, edit) = field("Nom", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        MaterialAlertDialogBuilder(this)
            .setTitle("Nouvel agenda")
            .setView(form(box))
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Créer") { _, _ ->
                val name = edit.text.toString().trim().ifEmpty { "Agenda" }
                background(null) { Cal.create(this, name, CalColors.next(calendars.map { it.color })); null }
            }
            .show()
    }

    private fun subscribe() {
        val (ub, url) = field("Adresse (https:// ou webcal://)", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val (nb, name) = field("Nom", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        val d = MaterialAlertDialogBuilder(this)
            .setTitle("S'abonner à un agenda")
            .setMessage("L'agenda reste en lecture seule et se met à jour seul toutes les 6 heures en Wi-Fi.")
            .setView(form(ub, nb))
            .setNegativeButton("Annuler", null)
            .setPositiveButton("S'abonner", null)
            .show()
        d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val u = Subscriptions.normalize(url.text.toString())
            if (u == null) { ub.error = "Adresse invalide"; return@setOnClickListener }
            d.dismiss()
            val label = name.text.toString().trim().ifEmpty { android.net.Uri.parse(u).host ?: "Abonnement" }
            background("Téléchargement de l'agenda…") {
                val n = Subscriptions.subscribe(this, u, label, CalColors.next(calendars.map { it.color }))
                "$label : $n événement${if (n > 1) "s" else ""}"
            }
        }
    }

    private fun calendarMenu(c: CalInfo) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        if (c.subscription) actions += "Mettre à jour maintenant" to {
            background("Mise à jour…") { if (Subscriptions.refresh(this, c)) "${c.name} est à jour" else null }
        }
        if (c.ours) actions += "Renommer" to { rename(c) }
        actions += "Couleur" to { color(c) }
        if (c.subscription) actions += "Adresse : ${c.url}" to {}
        if (c.ours) actions += (if (c.subscription) "Se désabonner" else "Supprimer") to { confirmDelete(c) }
        MaterialAlertDialogBuilder(this)
            .setTitle(c.name)
            .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
            .show()
    }

    private fun rename(c: CalInfo) {
        val (box, edit) = field("Nom", c.name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        MaterialAlertDialogBuilder(this)
            .setTitle("Renommer")
            .setView(form(box))
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                val n = edit.text.toString().trim()
                if (n.isNotEmpty()) background(null) { Cal.edit(this, c, name = n); null }
            }
            .show()
    }

    private fun color(c: CalInfo) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Couleur")
            .setItems(CalColors.ALL.map { it.second }.toTypedArray()) { _, i -> background(null) { Cal.edit(this, c, color = CalColors.ALL[i].first); null } }
            .show()
    }

    private fun confirmDelete(c: CalInfo) {
        MaterialAlertDialogBuilder(this)
            .setTitle(if (c.subscription) "Se désabonner de ${c.name} ?" else "Supprimer ${c.name} ?")
            .setMessage(if (c.subscription) "Ses événements disparaissent de l'agenda." else "Tous ses événements seront supprimés.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton(if (c.subscription) "Se désabonner" else "Supprimer") { _, _ -> background(null) { Cal.delete(this, c); null } }
            .show()
    }

    private fun pickDefaultReminder() {
        val choices = listOf(-1) + Rules.REMINDERS
        MaterialAlertDialogBuilder(this)
            .setTitle("Rappel d'un nouvel événement")
            .setSingleChoiceItems(choices.map { if (it < 0) "Aucun" else Rules.reminderLabel(it) }.toTypedArray(), choices.indexOf(prefs.defaultReminder)) { d, i ->
                prefs.defaultReminder = choices[i]
                d.dismiss()
                render()
            }
            .show()
    }

    companion object {
        const val ACTION_SUBSCRIBE = "fr.agenda.action.SUBSCRIBE"
    }
}

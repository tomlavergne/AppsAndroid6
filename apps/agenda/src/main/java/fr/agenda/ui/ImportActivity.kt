package fr.agenda.ui

import android.os.Bundle
import android.widget.RadioButton
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import fr.agenda.App
import fr.agenda.data.Cal
import fr.agenda.data.CalInfo
import fr.agenda.data.Ics
import fr.agenda.data.IcsEvent
import fr.agenda.databinding.ActivityImportBinding
import fr.suite.core.ui.Accent
import kotlin.concurrent.thread

/** Import d'un fichier .ics (choisi dans l'app, ou ouvert depuis un mail ou un téléchargement). */
class ImportActivity : AppCompatActivity() {
    private lateinit var b: ActivityImportBinding
    private var events: List<IcsEvent> = emptyList()
    private var calendars: List<CalInfo> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityImportBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.close.setOnClickListener { finish() }
        b.go.setOnClickListener { import() }
        val uri = intent.data
        if (uri == null) { finish(); return }
        if (!Cal.granted(this)) {
            b.summary.text = "Ouvre d'abord l'Agenda et autorise l'accès au calendrier, puis recommence l'import."
            return
        }
        thread {
            val r = runCatching {
                val text = contentResolver.openInputStream(uri)?.use { s ->
                    val bytes = s.readBytes()
                    if (bytes.size > 10 * 1024 * 1024) error("Fichier trop gros")
                    bytes.toString(Charsets.UTF_8)
                } ?: error("Fichier illisible")
                Ics.parse(text) to Cal.calendars(this).filter { it.writable }
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                r.onSuccess { (list, cals) -> show(list, cals) }
                    .onFailure { b.summary.text = (it as? Ics.Invalid)?.message ?: "Ce fichier n'a pas pu être lu." }
            }
        }
    }

    private fun show(list: List<IcsEvent>, cals: List<CalInfo>) {
        events = list
        calendars = cals
        if (list.isEmpty()) { b.summary.text = "Ce fichier ne contient aucun événement."; return }
        val first = list.minByOrNull { it.start }!!
        b.summary.text = if (list.size == 1) "1 événement : ${first.title}\n${DetailActivity.whenLabel(first.start, first.end, first.allDay)}"
        else "${list.size} événements, dont « ${first.title} »."
        b.pickLabel.isVisible = true
        val last = App.instance.prefs.lastCalendar
        cals.forEachIndexed { i, c ->
            val rb = RadioButton(this)
            rb.id = i + 1
            rb.text = if (c.ours) c.name else "${c.name} (${c.accountName})"
            rb.buttonTintList = android.content.res.ColorStateList.valueOf(c.color)
            b.calendars.addView(rb)
        }
        val pre = cals.indexOfFirst { it.id == last }.takeIf { it >= 0 } ?: cals.indexOfFirst { it.ours }.coerceAtLeast(0)
        if (cals.isNotEmpty()) b.calendars.check(pre + 1)
        b.go.isEnabled = cals.isNotEmpty()
        b.go.text = if (list.size == 1) "Importer l'événement" else "Importer les ${list.size} événements"
    }

    private fun import() {
        val cal = calendars.getOrNull(b.calendars.checkedRadioButtonId - 1) ?: return
        b.go.isEnabled = false
        thread {
            val r = runCatching { Cal.import(this, cal.id, events) }
            runOnUiThread {
                val msg = r.fold(
                    { n -> if (n == 0) "Déjà dans l'agenda : rien à ajouter" else "$n événement${if (n > 1) "s" else ""} ajouté${if (n > 1) "s" else ""} à ${cal.name}" },
                    { "Import impossible" },
                )
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                if (r.isSuccess) { App.instance.prefs.lastCalendar = cal.id; finish() } else b.go.isEnabled = true
            }
        }
    }
}

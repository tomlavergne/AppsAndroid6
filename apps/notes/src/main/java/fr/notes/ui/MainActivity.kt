package fr.notes.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.notes.App
import fr.notes.data.Note
import fr.notes.data.NoteText
import fr.notes.data.Shelf
import fr.notes.databinding.ActivityMainBinding
import fr.suite.core.ui.Accent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Écran principal : les notes (épinglées d'abord), la recherche, les nouvelles notes et listes. */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val db get() = App.instance.db
    private val adapter = NotesAdapter { open(it) }
    private var notes: List<Note> = emptyList()

    /** Retour de l'éditeur : la note est-elle partie à la corbeille ou aux archives ? (annulable) */
    private val edit = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val id = r.data?.getLongExtra(EditActivity.EXTRA_ID, 0) ?: 0
        val moved = r.data?.getStringExtra(EditActivity.EXTRA_MOVED)
        if (r.resultCode == RESULT_OK && id > 0 && moved != null) undoable(id, moved)
    }

    private val exportJson = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) write(uri) { NoteText.toJson(db.all()) }
    }
    private val exportText = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) write(uri) { NoteText.toText(db.all()) }
    }
    private val import = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFrom(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.newNote.setOnClickListener { create(checklist = false) }
        b.newList.setOnClickListener { create(checklist = true) }
        b.menu.setOnClickListener { menu(it) }
        b.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = show()
        })
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    /** Raccourcis de l'icône (appui long). */
    private fun handle(i: Intent) {
        when (i.action) {
            ACTION_NEW_NOTE -> create(checklist = false)
            ACTION_NEW_LIST -> create(checklist = true)
        }
    }

    private fun create(checklist: Boolean) =
        edit.launch(Intent(this, EditActivity::class.java).putExtra(EditActivity.EXTRA_CHECKLIST, checklist))

    private fun open(n: Note) = edit.launch(Intent(this, EditActivity::class.java).putExtra(EditActivity.EXTRA_ID, n.id))

    private fun reload() {
        notes = db.notes(Shelf.MAIN)
        show()
    }

    private fun show() {
        val q = b.search.text.toString()
        val found = notes.filter { NoteText.matches(it, q) }
        val pinned = found.filter { it.pinned }
        val others = found.filter { !it.pinned }
        adapter.rows = buildList {
            if (pinned.isNotEmpty()) {
                add(Row.Header("Épinglées"))
                pinned.forEach { add(Row.Item(it)) }
                if (others.isNotEmpty()) add(Row.Header("Autres"))
            }
            others.forEach { add(Row.Item(it)) }
        }
        b.empty.text = if (q.isBlank()) "Aucune note.\nTouche + pour en écrire une." else "Aucune note ne contient « ${q.trim()} »."
        b.empty.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun undoable(id: Long, moved: String) {
        val text = if (moved == EditActivity.MOVED_TRASH) "Note mise à la corbeille" else "Note archivée"
        Snackbar.make(b.root, text, UNDO_MS).setAction("Annuler") {
            db.note(id)?.let { db.save(it.copy(trashedAt = 0, archived = if (moved == EditActivity.MOVED_ARCHIVE) false else it.archived)) }
            reload()
        }.show()
    }

    private fun menu(anchor: View) {
        val p = PopupMenu(this, anchor)
        p.menu.add(0, 1, 0, "Archives")
        p.menu.add(0, 2, 1, "Corbeille")
        p.menu.add(0, 3, 2, "Exporter")
        p.menu.add(0, 4, 3, "Importer")
        p.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> startActivity(Intent(this, ShelfActivity::class.java).putExtra(ShelfActivity.EXTRA_SHELF, Shelf.ARCHIVE.name))
                2 -> startActivity(Intent(this, ShelfActivity::class.java).putExtra(ShelfActivity.EXTRA_SHELF, Shelf.TRASH.name))
                3 -> export()
                4 -> import.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
            }
            true
        }
        p.show()
    }

    private fun export() {
        if (db.all().isEmpty()) { Toast.makeText(this, "Aucune note à exporter.", Toast.LENGTH_SHORT).show(); return }
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())
        MaterialAlertDialogBuilder(this)
            .setTitle("Exporter les notes")
            .setItems(arrayOf("Sauvegarde, à réimporter (JSON)", "Texte à lire ailleurs (.txt)")) { _, which ->
                if (which == 0) exportJson.launch("notes-$day.json") else exportText.launch("notes-$day.txt")
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun write(uri: Uri, content: () -> String) {
        Thread {
            val ok = runCatching {
                val text = content()
                contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) }
            }.isSuccess
            runOnUiThread {
                Toast.makeText(this, if (ok) "Notes exportées." else "L'export a échoué.", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    private fun importFrom(uri: Uri) {
        Thread {
            val added = runCatching {
                val text = contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                val fresh = NoteText.fresh(db.all(), NoteText.fromJson(text))
                db.insertAll(fresh)
                fresh.size
            }.getOrNull()
            runOnUiThread {
                val msg = when (added) {
                    null -> "Ce fichier n'est pas une sauvegarde de Notes."
                    0 -> "Ces notes sont déjà là."
                    1 -> "1 note importée."
                    else -> "$added notes importées."
                }
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                reload()
            }
        }.start()
    }

    companion object {
        /** Temps laissé pour « Annuler ». */
        private const val UNDO_MS = 6000
        const val ACTION_NEW_NOTE = "fr.notes.action.NEW_NOTE"
        const val ACTION_NEW_LIST = "fr.notes.action.NEW_LIST"
    }
}

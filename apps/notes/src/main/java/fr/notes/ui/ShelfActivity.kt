package fr.notes.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.notes.App
import fr.notes.data.Note
import fr.notes.data.NoteText
import fr.notes.data.Shelf
import fr.notes.databinding.ActivityShelfBinding
import fr.suite.core.ui.Accent

/** Archives ou corbeille. Une note archivée s'ouvre ; une note de la corbeille se restaure ou se supprime. */
class ShelfActivity : AppCompatActivity() {
    private lateinit var b: ActivityShelfBinding
    private val db get() = App.instance.db
    private lateinit var shelf: Shelf
    private val adapter = NotesAdapter { clicked(it) }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityShelfBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        shelf = runCatching { Shelf.valueOf(intent.getStringExtra(EXTRA_SHELF)!!) }.getOrDefault(Shelf.ARCHIVE)
        val trash = shelf == Shelf.TRASH
        b.title.text = if (trash) "Corbeille" else "Archives"
        b.back.setOnClickListener { finish() }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.info.text = "Les notes y restent ${NoteText.TRASH_DAYS} jours, puis sont supprimées."
        b.info.visibility = if (trash) View.VISIBLE else View.GONE
        b.emptyTrash.setOnClickListener { emptyTrash() }
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    private fun reload() {
        val now = System.currentTimeMillis()
        val notes = db.notes(shelf)
        adapter.rows = notes.map { n ->
            Row.Item(n, if (shelf == Shelf.TRASH) NoteText.daysLeft(n, now).let { if (it == 1) "Supprimée demain" else "Supprimée dans $it jours" } else null)
        }
        b.empty.text = if (shelf == Shelf.TRASH) "La corbeille est vide." else "Aucune note archivée."
        b.empty.visibility = if (notes.isEmpty()) View.VISIBLE else View.GONE
        b.emptyTrash.visibility = if (shelf == Shelf.TRASH && notes.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun clicked(n: Note) {
        if (shelf == Shelf.ARCHIVE) {
            startActivity(Intent(this, EditActivity::class.java).putExtra(EditActivity.EXTRA_ID, n.id))
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(NoteText.label(n).ifEmpty { "Note vide" })
            .setItems(arrayOf("Restaurer", "Supprimer définitivement")) { _, which ->
                if (which == 0) db.save(n.copy(trashedAt = 0)) else db.delete(n.id)
                reload()
            }
            .show()
    }

    private fun emptyTrash() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Vider la corbeille ?")
            .setMessage("Ses notes seront supprimées pour de bon.")
            .setPositiveButton("Vider") { _, _ -> db.emptyTrash(); reload() }
            .setNegativeButton("Annuler", null)
            .show()
    }

    companion object {
        const val EXTRA_SHELF = "shelf"
    }
}

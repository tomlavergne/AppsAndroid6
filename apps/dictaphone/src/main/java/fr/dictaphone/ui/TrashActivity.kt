package fr.dictaphone.ui

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.dictaphone.App
import fr.dictaphone.data.Rec
import fr.dictaphone.data.Trash
import fr.dictaphone.databinding.ActivityTrashBinding
import fr.suite.core.ui.Accent

/** Corbeille : restaurer, supprimer pour de bon, vider. Suppression automatique après 30 jours. */
class TrashActivity : AppCompatActivity() {
    private lateinit var b: ActivityTrashBinding
    private val db get() = App.instance.db
    private val adapter = RecAdapter(::clicked, { r, _ -> clicked(r) }) { r, now ->
        Trash.daysLeft(r.trashedAt, now).let { if (it == 1) "Supprimé demain" else "Supprimé dans $it jours" }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityTrashBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.back.setOnClickListener { finish() }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.info.text = "Les enregistrements y restent ${Trash.DAYS} jours, puis sont supprimés."
        b.info.visibility = View.VISIBLE
        b.empty.text = "La corbeille est vide."
        b.emptyTrash.setOnClickListener { emptyTrash() }
        reload()
    }

    private fun reload() {
        val list = db.list(trashed = true)
        adapter.items = list
        b.empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        b.emptyTrash.visibility = if (list.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun clicked(r: Rec) {
        MaterialAlertDialogBuilder(this)
            .setTitle(r.name)
            .setItems(arrayOf("Restaurer", "Supprimer définitivement")) { _, which ->
                if (which == 0) db.setTrashed(r.id, 0) else db.delete(r)
                reload()
            }
            .show()
    }

    private fun emptyTrash() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Vider la corbeille ?")
            .setMessage("Ses enregistrements seront supprimés pour de bon.")
            .setPositiveButton("Vider") { _, _ -> db.emptyTrash(); reload() }
            .setNegativeButton("Annuler", null)
            .show()
    }
}

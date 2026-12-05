package fr.fichiers.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.fichiers.App
import fr.fichiers.data.Entry
import fr.fichiers.data.Fmt
import fr.fichiers.data.Retention
import fr.fichiers.databinding.ActivityListBinding
import fr.fichiers.fs.TrashItem
import fr.suite.core.ui.Accent
import kotlin.concurrent.thread

/** Corbeille : restaurer, supprimer pour de bon, vider. Suppression automatique après 30 jours. */
class TrashActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding
    private val trash get() = App.instance.trash
    private var items: List<TrashItem> = emptyList()
    private val adapter = FileAdapter({ e -> clicked(e) }, { e -> clicked(e) })

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityListBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.title.text = "Corbeille"
        b.back.setOnClickListener { finish() }
        b.info.text = "Les éléments y restent ${Retention.DAYS} jours, puis sont supprimés."
        b.action.text = "Vider"
        b.action.setOnClickListener { emptyAll() }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        adapter.subtitle = { e ->
            val t = items.firstOrNull { it.stored == e.path }
            if (t == null) "" else {
                val days = Retention.daysLeft(t.trashedAt, System.currentTimeMillis())
                "${Fmt.size(t.size)} · ${if (days == 1) "supprimé demain" else "supprimé dans $days jours"} · de ${t.original.substringBeforeLast('/').substringAfterLast('/')}"
            }
        }
        reload()
    }

    private fun reload() {
        b.loading.isVisible = true
        thread {
            val list = runCatching { trash.list() }.getOrDefault(emptyList())
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                b.loading.isVisible = false
                items = list
                adapter.submit(list.map { Entry(it.stored, it.name, it.dir, it.size, it.trashedAt) })
                b.empty.text = "La corbeille est vide."
                b.empty.isVisible = list.isEmpty()
                b.action.isVisible = list.isNotEmpty()
            }
        }
    }

    private fun clicked(e: Entry) {
        val t = items.firstOrNull { it.stored == e.path } ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(t.name)
            .setMessage("Venait de ${t.original.substringBeforeLast('/')}")
            .setNeutralButton("Annuler", null)
            .setNegativeButton("Supprimer") { _, _ -> confirm("Supprimer « ${t.name} » pour de bon ?") { trash.delete(t) } }
            .setPositiveButton("Restaurer") { _, _ ->
                thread {
                    val where = trash.restore(t)
                    runOnUiThread {
                        Toast.makeText(this, if (where != null) "Restauré dans ${where.substringBeforeLast('/').substringAfterLast('/')}" else "Restauration impossible", Toast.LENGTH_SHORT).show()
                        reload()
                    }
                }
            }
            .show()
    }

    private fun emptyAll() = confirm("Vider la corbeille ?", "Ses ${items.size} éléments seront supprimés pour de bon.") { trash.empty() }

    private fun confirm(title: String, msg: String? = null, action: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(msg)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ -> thread { runCatching(action); runOnUiThread { reload() } } }
            .show()
    }
}

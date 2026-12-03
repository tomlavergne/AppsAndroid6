package fr.galerie.ui

import android.os.Bundle
import android.view.View
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.galerie.data.Trash
import fr.galerie.data.TrashIndex
import fr.galerie.data.TrashItem
import fr.galerie.databinding.ActivityTrashBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Corbeille : restaurer, ou supprimer pour de bon. Vidée d'elle-même au bout de 30 jours. */
class TrashActivity : BaseActivity() {
    private lateinit var b: ActivityTrashBinding
    private lateinit var adapter: GridAdapter
    private var items: List<TrashItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityTrashBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(b.root)
        b.back.setOnClickListener { finish() }
        b.info.text = if (Trash.system) {
            "Android supprime définitivement les éléments au bout de 30 jours. Touche-les pour les choisir."
        } else {
            "Les éléments sont supprimés définitivement au bout de 30 jours. Touche-les pour les choisir. " +
                "La corbeille est effacée si Galerie est désinstallée."
        }
        adapter = GridAdapter(onOpen = {}, onSelection = { keys ->
            b.actions.visibility = if (keys.isEmpty()) View.GONE else View.VISIBLE
            b.restore.text = if (keys.size > 1) "Restaurer (${keys.size})" else "Restaurer"
        })
        adapter.alwaysSelecting = true
        val columns = app.prefs.columns
        b.grid.layoutManager = GridLayoutManager(this, columns).apply { spanSizeLookup = adapter.spans(columns) }
        adapter.setColumns(b.grid, columns)
        b.grid.adapter = adapter

        b.restore.setOnClickListener { act(chosen(), restore = true) }
        b.deleteForever.setOnClickListener { confirmDelete(chosen()) }
        b.emptyTrash.setOnClickListener { confirmDelete(items) }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun chosen() = items.filter { it.key in adapter.selected }

    private fun load() {
        val ctx = applicationContext
        lifecycleScope.launch {
            items = withContext(Dispatchers.IO) { runCatching { Trash.list(ctx) }.getOrDefault(emptyList()) }
            val now = System.currentTimeMillis()
            adapter.submit(items.mapIndexed { i, t ->
                val days = TrashIndex.daysLeft(t, now)
                GridRow.Cell(t.key, Thumb.of(t), t.video, if (days <= 1) "< 1 j" else "$days j", i)
            })
            b.empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            b.emptyTrash.isEnabled = items.isNotEmpty()
        }
    }

    private fun confirmDelete(list: List<TrashItem>) {
        if (list.isEmpty()) return
        val n = if (list.size == 1) "cet élément" else "ces ${list.size} éléments"
        MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer définitivement ?")
            .setMessage("Il ne sera plus possible de récupérer $n.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ -> act(list, restore = false) }
            .show()
    }

    private fun act(list: List<TrashItem>, restore: Boolean) {
        if (list.isEmpty()) return
        val ctx = applicationContext
        perform({ if (restore) Trash.restore(ctx, list) else Trash.deleteForever(ctx, list) }) { ok ->
            adapter.clearSelection()
            load()
            if (!ok) return@perform
            snack(
                when {
                    !restore -> if (list.size > 1) "${list.size} éléments supprimés définitivement" else "Supprimé définitivement"
                    list.size > 1 -> "${list.size} éléments restaurés"
                    else -> "Restauré"
                },
            )
        }
    }
}

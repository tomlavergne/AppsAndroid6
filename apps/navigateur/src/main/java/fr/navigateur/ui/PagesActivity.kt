package fr.navigateur.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.navigateur.R
import fr.navigateur.data.Days
import fr.navigateur.data.Page
import fr.navigateur.data.Url
import fr.navigateur.databinding.ItemPageBinding

/** Favoris ou historique : recherche, toucher pour ouvrir, appui long pour le reste. */
class PagesActivity : ListActivity() {
    private lateinit var mode: String
    private val adapter = Adapter()
    private var query = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        mode = intent.getStringExtra(EXTRA_MODE) ?: BOOKMARKS
        b.title.text = if (mode == BOOKMARKS) "Favoris" else "Historique"
        b.list.adapter = adapter
        b.searchBox.visibility = View.VISIBLE
        b.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString()?.trim().orEmpty(); refresh() }
        })
        if (mode == HISTORY) {
            b.action.visibility = View.VISIBLE
            b.action.contentDescription = "Effacer l'historique"
            b.action.setOnClickListener { clearHistory() }
        }
        refresh()
    }

    private fun refresh() {
        val now = System.currentTimeMillis()
        val pages = if (mode == BOOKMARKS) app.db.bookmarks(query) else app.db.history(query)
        adapter.rows = if (mode == BOOKMARKS) pages else buildList<Any> {
            var day = ""
            pages.forEach { p ->
                val d = Days.label(p.time, now)
                if (d != day) { add(d); day = d }
                add(p)
            }
        }
        adapter.notifyDataSetChanged()
        empty(
            pages.isEmpty(),
            when {
                query.isNotEmpty() -> "Aucun résultat"
                mode == BOOKMARKS -> "Aucun favori.\nAjoute une page avec ☆ dans le menu."
                else -> "L'historique est vide."
            },
        )
    }

    private fun open(p: Page, newTab: Boolean) {
        setResult(RESULT_OK, Intent().putExtra(EXTRA_URL, p.url).putExtra(EXTRA_NEW_TAB, newTab))
        finish()
    }

    private fun actions(p: Page) {
        val items = mutableListOf<Pair<String, () -> Unit>>(
            "Ouvrir dans un nouvel onglet" to { open(p, true) },
            "Copier le lien" to { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Lien", p.url)) },
        )
        if (mode == BOOKMARKS) {
            items += "Renommer" to { rename(p) }
            items += "Retirer des favoris" to { app.db.removeBookmark(p.url); refresh() }
        } else {
            items += "Supprimer de l'historique" to { app.db.removeHistory(p.url); refresh() }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(p.title.ifBlank { Url.display(p.url) })
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }
            .show()
    }

    private fun rename(p: Page) {
        val f = EditText(this).apply { setText(p.title); setSingleLine(); setSelection(text.length) }
        val pad = (24 * resources.displayMetrics.density).toInt()
        val box = android.widget.FrameLayout(this).apply { setPadding(pad, pad / 3, pad, 0); addView(f) }
        MaterialAlertDialogBuilder(this)
            .setTitle("Renommer le favori")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("OK") { _, _ -> app.db.renameBookmark(p.url, f.text.toString().trim().ifEmpty { p.url }); refresh() }
            .show()
    }

    private fun clearHistory() {
        val now = System.currentTimeMillis()
        val choices = arrayOf("La dernière heure", "Aujourd'hui", "Tout l'historique")
        MaterialAlertDialogBuilder(this)
            .setTitle("Effacer l'historique")
            .setItems(choices) { _, i ->
                app.db.clearHistory(
                    when (i) {
                        0 -> now - 3_600_000L
                        1 -> Days.startOfDay(now)
                        else -> 0
                    },
                )
                refresh()
            }
            .show()
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows = listOf<Any>()

        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Page) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return if (type == 0) object : RecyclerView.ViewHolder(ItemPageBinding.inflate(inf, parent, false).root) {}
            else object : RecyclerView.ViewHolder(inf.inflate(R.layout.item_header, parent, false)) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val r = rows[position]
            if (r !is Page) { (h.itemView as TextView).text = r.toString(); return }
            val v = ItemPageBinding.bind(h.itemView)
            v.icon.setImageResource(if (mode == BOOKMARKS) R.drawable.ic_star else R.drawable.ic_history)
            v.title.text = r.title.ifBlank { Url.display(r.url) }
            v.sub.text = Url.display(r.url)
            v.root.setOnClickListener { open(r, false) }
            v.root.setOnLongClickListener { actions(r); true }
        }
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_URL = "url"
        const val EXTRA_NEW_TAB = "new_tab"
        const val BOOKMARKS = "bookmarks"
        const val HISTORY = "history"
    }
}

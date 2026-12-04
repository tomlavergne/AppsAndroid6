package fr.navigateur.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.navigateur.R
import fr.navigateur.browser.Tab
import fr.navigateur.data.Url
import fr.navigateur.databinding.ItemPageBinding

/** Les onglets ouverts, normaux puis privés : toucher pour y aller, × pour fermer. */
class TabsActivity : ListActivity() {
    private val browser get() = app.browser
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b.title.text = "Onglets"
        b.list.adapter = adapter
        b.buttons.visibility = View.VISIBLE
        b.button1.text = "Nouvel onglet"
        b.button2.text = "Privé"
        b.button1.setOnClickListener { browser.newTab(); finish() }
        b.button2.setOnClickListener { browser.newTab(private = true); finish() }
        b.action.visibility = View.VISIBLE
        b.action.contentDescription = "Fermer des onglets"
        b.action.setOnClickListener { closeMany() }
        refresh()
    }

    private fun refresh() {
        val normal = browser.tabs.filter { !it.private }
        val priv = browser.tabs.filter { it.private }
        adapter.rows = buildList<Any> {
            addAll(normal)
            if (priv.isNotEmpty()) { add("Onglets privés"); addAll(priv) }
        }
        adapter.notifyDataSetChanged()
        val i = browser.current?.let { adapter.rows.indexOf(it) } ?: -1
        if (i >= 0) b.list.scrollToPosition(i)
    }

    private fun closeMany() {
        val choices = mutableListOf<Pair<String, () -> Unit>>()
        if (browser.tabs.any { it.private }) choices += "Fermer les onglets privés" to { browser.closeAll(true) }
        choices += "Fermer tous les onglets normaux" to { browser.closeAll(false) }
        MaterialAlertDialogBuilder(this)
            .setItems(choices.map { it.first }.toTypedArray()) { _, i -> choices[i].second(); refresh() }
            .show()
    }

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows = listOf<Any>()

        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Tab) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            return if (type == 0) object : RecyclerView.ViewHolder(ItemPageBinding.inflate(inf, parent, false).root) {}
            else object : RecyclerView.ViewHolder(inf.inflate(R.layout.item_header, parent, false)) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val r = rows[position]
            if (r !is Tab) { (h.itemView as TextView).text = r.toString(); return }
            val v = ItemPageBinding.bind(h.itemView)
            v.icon.setImageResource(if (r.private) R.drawable.ic_private else R.drawable.ic_globe)
            v.title.text = when {
                r.isHome -> "Nouvel onglet"
                r.title.isNotBlank() -> r.title
                else -> Url.display(r.url)
            }
            v.sub.text = if (r.isHome) "" else Url.display(r.url)
            v.sub.visibility = if (r.isHome) View.GONE else View.VISIBLE
            v.root.isActivated = r == browser.current
            v.root.alpha = 1f
            v.title.setTypeface(null, if (r == browser.current) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            v.action.visibility = View.VISIBLE
            v.action.contentDescription = "Fermer l'onglet"
            v.action.setOnClickListener { browser.close(r); refresh() }
            v.root.setOnClickListener { browser.select(r); finish() }
        }
    }
}

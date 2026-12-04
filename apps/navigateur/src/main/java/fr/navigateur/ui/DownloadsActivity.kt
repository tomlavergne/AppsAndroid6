package fr.navigateur.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.navigateur.R
import fr.navigateur.browser.Downloader
import fr.navigateur.data.Download
import fr.navigateur.data.Files
import fr.navigateur.databinding.ItemPageBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Fichiers téléchargés : toucher pour ouvrir, appui long pour partager ou supprimer. */
class DownloadsActivity : ListActivity() {
    private val adapter = Adapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b.title.text = "Téléchargements"
        b.list.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        adapter.items = app.db.downloads()
        adapter.notifyDataSetChanged()
        empty(adapter.items.isEmpty(), "Aucun téléchargement.")
    }

    private fun open(d: Download) {
        if (!d.done) return toast("Téléchargement en cours")
        if (!Downloader.exists(this, d)) return toast("Le fichier n'existe plus")
        val i = Downloader.openIntent(this, d.uri, d.mime) ?: return toast("Impossible d'ouvrir ce fichier")
        runCatching { startActivity(i) }.onFailure { toast("Aucune app pour ouvrir ce fichier") }
    }

    private fun actions(d: Download) {
        MaterialAlertDialogBuilder(this)
            .setTitle(d.name)
            .setItems(arrayOf("Partager", "Retirer de la liste", "Supprimer le fichier")) { _, i ->
                when (i) {
                    0 -> Downloader.shareUri(this, d.uri)?.let { u ->
                        val s = Intent(Intent.ACTION_SEND).setType(d.mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        runCatching { startActivity(Intent.createChooser(s, "Partager")) }
                    }
                    1 -> { app.db.removeDownload(d.id); refresh() }
                    else -> { Downloader.deleteFile(this, d); app.db.removeDownload(d.id); refresh() }
                }
            }
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private inner class Adapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items = listOf<Download>()
        private val date = SimpleDateFormat("d MMM yyyy · H:mm", Locale.FRANCE)

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int) =
            object : RecyclerView.ViewHolder(ItemPageBinding.inflate(LayoutInflater.from(parent.context), parent, false).root) {}

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val d = items[position]
            val v = ItemPageBinding.bind(h.itemView)
            v.icon.setImageResource(R.drawable.ic_download_menu)
            v.title.text = d.name
            v.sub.text = if (d.done) listOf(Files.size(d.size), date.format(Date(d.time))).filter { it.isNotEmpty() }.joinToString(" · ") else "En cours…"
            v.root.setOnClickListener { open(d) }
            v.root.setOnLongClickListener { actions(d); true }
        }
    }
}

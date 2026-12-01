package fr.lecture.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import fr.lecture.App
import fr.lecture.data.Book
import fr.lecture.databinding.ItemBookBinding
import kotlin.math.roundToInt

class BookAdapter(
    private val onClick: (Book) -> Unit,
    private val onLongClick: (Book) -> Unit,
    /** Largeur fixe d'une couverture (rangées horizontales de l'accueil), sinon celle de la grille. */
    private val widthDp: Int? = null,
) : ListAdapter<Book, BookAdapter.VH>(DIFF) {
    class VH(val b: ItemBookBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(ItemBookBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        widthDp?.let { vh.itemView.layoutParams.width = (it * parent.resources.displayMetrics.density).toInt() }
        return vh
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val book = getItem(position)
        h.b.bookTitle.text = book.title
        h.b.bookAuthor.text = when {
            book.status == Book.DONE -> "Terminé" + if (book.author.isNotEmpty()) " · ${book.author}" else ""
            book.status == Book.READING -> "${(book.percent * 100).roundToInt()} %" + if (book.author.isNotEmpty()) " · ${book.author}" else ""
            else -> book.author
        }
        h.b.placeholder.text = book.title
        h.b.progress.visibility = if (book.status == Book.READING) View.VISIBLE else View.INVISIBLE
        h.b.progress.progress = (book.percent * 1000).roundToInt()
        val badge = when {
            book.isProtected -> "DRM"
            book.status == Book.DONE -> "Lu"
            else -> null
        }
        h.b.badge.text = badge
        h.b.badge.visibility = if (badge != null) View.VISIBLE else View.GONE
        App.instance.covers.load(h.b.image, book.key) { found ->
            h.b.placeholder.visibility = if (found) View.INVISIBLE else View.VISIBLE
        }
        h.itemView.setOnClickListener { onClick(book) }
        h.itemView.setOnLongClickListener { onLongClick(book); true }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<Book>() {
            override fun areItemsTheSame(a: Book, b: Book) = a.key == b.key
            override fun areContentsTheSame(a: Book, b: Book) = a == b
        }
    }
}

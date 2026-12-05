package fr.musique.ui.common

import fr.suite.core.ui.Accent
import android.annotation.SuppressLint
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import fr.musique.App
import fr.musique.R
import fr.musique.data.Album
import fr.musique.data.Artist
import fr.musique.data.Folder
import fr.musique.data.Track

/** Lignes affichables dans toutes les listes de l'app. */
sealed class Row(val id: String) {
    class Section(val text: String) : Row("s:$text")
    class Empty(val text: String) : Row("e:$text")
    class PlayAll(val count: String) : Row("play")
    class TrackRow(
        val track: Track,
        /** Position dans la liste de lecture associée. */
        val index: Int,
        val subtitle: String,
        val playing: Boolean,
        val liked: Boolean,
        /** Titre en cours mais lecture en pause : indicateur figé. */
        val paused: Boolean = false,
        val number: Int? = null,
        val draggable: Boolean = false,
    ) : Row("t:$index:${track.path}") {
        val sig get() = "${track.artKey}|${track.title}|$subtitle|$playing|$paused|$liked|$number|$draggable"
    }
    class AlbumCell(val album: Album) : Row("a:${album.key}")
    class AlbumLine(val album: Album) : Row("al:${album.key}")
    class ArtistLine(val artist: Artist) : Row("ar:${artist.key}")
    class FolderLine(val folder: Folder) : Row("f:${folder.path}")
    /** Playlist (id ≥ 0) ou liste spéciale (titres likés, récents). */
    class PlaylistLine(val key: String, val name: String, val subtitle: String, val tracks: List<Track>, val icon: Int = 0) :
        Row("p:$key") {
        val sig get() = "$name|$subtitle|${tracks.take(4).joinToString { it.artKey }}"
    }
}

/** Actions des lignes ; chaque écran ne branche que ce qui le concerne. */
class RowActions(
    val onTrack: (Row.TrackRow) -> Unit = {},
    val onTrackMenu: (Row.TrackRow) -> Unit = {},
    /** Appui long sur un titre : démarre la sélection multiple là où elle existe, sinon ouvre le menu. */
    val onTrackLongClick: ((Row.TrackRow) -> Unit)? = null,
    val onAlbum: (Album) -> Unit = {},
    val onArtist: (Artist) -> Unit = {},
    val onFolder: (Folder) -> Unit = {},
    val onPlaylist: (String) -> Unit = {},
    val onPlayAll: (shuffle: Boolean) -> Unit = {},
    val onStartDrag: (RecyclerView.ViewHolder) -> Unit = {},
)

class RowsAdapter(private val actions: RowActions) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private val art = App.instance.art
    private var items: MutableList<Row> = mutableListOf()

    val currentList: List<Row> get() = items

    /** Identifiants des lignes sélectionnées (sélection multiple). */
    var selected: Set<String> = emptySet()
        private set

    fun setSelection(ids: Set<String>) {
        if (ids == selected) return
        val changed = (ids - selected) + (selected - ids)
        val wasSelecting = selected.isNotEmpty()
        selected = ids.toSet()
        // Entrée/sortie du mode : toutes les lignes changent (bouton ⋮) ; sinon seules les lignes touchées.
        if (wasSelecting != ids.isNotEmpty()) notifyItemRangeChanged(0, itemCount)
        else items.forEachIndexed { i, r -> if (r.id in changed) notifyItemChanged(i) }
    }
    fun getItem(position: Int) = items[position]
    override fun getItemCount() = items.size

    /**
     * Diff synchrone (permet le glisser-déposer sans désynchronisation). Si la liste change du tout au
     * tout (changement d'onglet ou de tri sur une grande liste), rafraîchissement direct, moins coûteux.
     */
    @SuppressLint("NotifyDataSetChanged")
    fun submitList(rows: List<Row>, done: (() -> Unit)? = null) {
        val old = items
        if (old.size > 300 && rows.size > 300 && old.first().id != rows.first().id) {
            items = rows.toMutableList()
            notifyDataSetChanged()
        } else {
            val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize() = old.size
                override fun getNewListSize() = rows.size
                override fun areItemsTheSame(o: Int, n: Int) = Diff.areItemsTheSame(old[o], rows[n])
                override fun areContentsTheSame(o: Int, n: Int) = Diff.areContentsTheSame(old[o], rows[n])
            }, false)
            items = rows.toMutableList()
            diff.dispatchUpdatesTo(this)
        }
        done?.invoke()
    }

    /** Déplacement pendant un glisser-déposer. */
    fun move(from: Int, to: Int) {
        items.add(to, items.removeAt(from))
        notifyItemMoved(from, to)
    }

    fun removeAt(position: Int) {
        items.removeAt(position)
        notifyItemRemoved(position)
    }

    override fun getItemViewType(position: Int) = when (getItem(position)) {
        is Row.Section -> 0
        is Row.Empty -> 1
        is Row.PlayAll -> 2
        is Row.TrackRow -> 3
        is Row.AlbumCell -> 4
        is Row.AlbumLine, is Row.ArtistLine, is Row.FolderLine, is Row.PlaylistLine -> 5
    }

    /** Pour une grille à 2 colonnes : seules les cellules d'album occupent une colonne. */
    val spanLookup = object : GridLayoutManager.SpanSizeLookup() {
        override fun getSpanSize(position: Int) =
            if (position < itemCount && getItem(position) is Row.AlbumCell) 1 else 2
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inf = LayoutInflater.from(parent.context)
        val layout = when (viewType) {
            0 -> R.layout.item_section
            1 -> R.layout.item_empty
            2 -> R.layout.item_play_row
            3 -> R.layout.item_track
            4 -> R.layout.item_album_cell
            else -> R.layout.item_line
        }
        return object : RecyclerView.ViewHolder(inf.inflate(layout, parent, false)) {}
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val v = holder.itemView
        when (val row = getItem(position)) {
            is Row.Section -> (v as TextView).text = row.text
            is Row.Empty -> (v as TextView).text = row.text
            is Row.PlayAll -> {
                v.findViewById<TextView>(R.id.count).text = row.count
                v.findViewById<View>(R.id.play).setOnClickListener { actions.onPlayAll(false) }
                v.findViewById<View>(R.id.shuffle).setOnClickListener { actions.onPlayAll(true) }
            }
            is Row.TrackRow -> {
                val t = row.track
                val title = v.findViewById<TextView>(R.id.title)
                title.text = t.title
                title.setTextColor(if (row.playing) Accent.primary(v.context) else ContextCompat.getColor(v.context, fr.suite.core.ui.R.color.on_bg))
                title.setTypeface(null, if (row.playing) Typeface.BOLD else Typeface.NORMAL)
                v.findViewById<TextView>(R.id.subtitle).text = row.subtitle
                val artView = v.findViewById<ImageView>(R.id.art)
                val number = v.findViewById<TextView>(R.id.number)
                if (row.number != null) {
                    artView.visibility = View.GONE
                    number.visibility = View.VISIBLE
                    number.text = if (row.number > 0) row.number.toString() else "–"
                    number.setTextColor(if (row.playing) Accent.primary(v.context) else ContextCompat.getColor(v.context, fr.suite.core.ui.R.color.muted))
                } else {
                    artView.visibility = View.VISIBLE
                    number.visibility = View.GONE
                    art.load(artView, t, 48)
                }
                v.findViewById<View>(R.id.liked).visibility = if (row.liked) View.VISIBLE else View.GONE
                val drag = v.findViewById<View>(R.id.drag)
                drag.visibility = if (row.draggable) View.VISIBLE else View.GONE
                drag.setOnTouchListener { _, e ->
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) actions.onStartDrag(holder)
                    false
                }
                val selecting = selected.isNotEmpty()
                val isSelected = row.id in selected
                // Fond : surlignage si sélectionné, sinon effet de toucher habituel (un sélecteur
                // pointant vers un attribut de thème n'est pas pris en charge sous Android 6).
                if (v.getTag(R.id.art_key) != isSelected) {
                    v.setTag(R.id.art_key, isSelected)
                    v.background = if (isSelected) ContextCompat.getDrawable(v.context, R.drawable.row_selected)
                    else ContextCompat.getDrawable(v.context, ripple(v))
                }
                v.findViewById<View>(R.id.check).visibility = if (isSelected) View.VISIBLE else View.GONE
                val bars = v.findViewById<EqBarsView>(R.id.playingBars)
                val showBars = row.playing && !isSelected
                bars.visibility = if (showBars) View.VISIBLE else View.GONE
                bars.animating = showBars && !row.paused
                artView.alpha = if (isSelected || showBars) 0.35f else 1f
                number.alpha = if (isSelected || showBars) 0f else 1f
                v.setOnClickListener { actions.onTrack(row) }
                v.setOnLongClickListener { (actions.onTrackLongClick ?: actions.onTrackMenu)(row); true }
                val menu = v.findViewById<MaterialButton>(R.id.menu)
                menu.visibility = if (selecting) View.INVISIBLE else View.VISIBLE
                menu.setOnClickListener { actions.onTrackMenu(row) }
            }
            is Row.AlbumCell -> {
                val a = row.album
                v.findViewById<TextView>(R.id.title).text = a.title
                v.findViewById<TextView>(R.id.subtitle).text = a.artist
                art.load(v.findViewById(R.id.art), a.art, 180)
                v.setOnClickListener { actions.onAlbum(a) }
            }
            is Row.AlbumLine -> line(v, row.album.title, "Album · ${row.album.artist}") {
                art.load(it, row.album.art, 56)
            }.setOnClickListener { actions.onAlbum(row.album) }
            is Row.ArtistLine -> line(
                v, row.artist.name,
                Fmt.count(row.artist.albumCount, "album", "albums") + " · " + Fmt.count(row.artist.tracks.size, "titre", "titres"),
            ) { art.load(it, row.artist.tracks.first(), 56, R.drawable.art_placeholder) }
                .setOnClickListener { actions.onArtist(row.artist) }
            is Row.FolderLine -> line(v, row.folder.name, row.folder.path.substringBeforeLast('/') + " · " +
                Fmt.count(row.folder.tracks.size, "titre", "titres")) {
                art.load(it, row.folder.tracks.first(), 56)
            }.setOnClickListener { actions.onFolder(row.folder) }
            is Row.PlaylistLine -> line(v, row.name, row.subtitle) { iv ->
                if (row.icon != 0) {
                    art.load(iv, null, 56, row.icon)
                } else {
                    art.loadMosaic(iv, row.tracks, 56)
                }
            }.setOnClickListener { actions.onPlaylist(row.key) }
        }
    }

    private var rippleRes = 0
    private fun ripple(v: View): Int {
        if (rippleRes == 0) {
            val tv = android.util.TypedValue()
            v.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
            rippleRes = tv.resourceId
        }
        return rippleRes
    }

    private fun line(v: View, title: String, subtitle: String, bindArt: (ImageView) -> Unit): View {
        v.findViewById<TextView>(R.id.title).text = title
        v.findViewById<TextView>(R.id.subtitle).text = subtitle
        bindArt(v.findViewById(R.id.art))
        return v
    }

    private object Diff : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(a: Row, b: Row) = a.id == b.id
        override fun areContentsTheSame(a: Row, b: Row): Boolean = when {
            a is Row.TrackRow && b is Row.TrackRow -> a.sig == b.sig
            a is Row.PlaylistLine && b is Row.PlaylistLine -> a.sig == b.sig
            a is Row.AlbumCell && b is Row.AlbumCell -> a.album.art.artKey == b.album.art.artKey && a.album.title == b.album.title && a.album.artist == b.album.artist
            a is Row.AlbumLine && b is Row.AlbumLine -> a.album.art.artKey == b.album.art.artKey && a.album.title == b.album.title
            a is Row.ArtistLine && b is Row.ArtistLine -> a.artist.tracks.size == b.artist.tracks.size && a.artist.albumCount == b.artist.albumCount && a.artist.tracks.first().artKey == b.artist.tracks.first().artKey
            a is Row.FolderLine && b is Row.FolderLine -> a.folder.tracks.size == b.folder.tracks.size && a.folder.tracks.first().artKey == b.folder.tracks.first().artKey
            a is Row.PlayAll && b is Row.PlayAll -> a.count == b.count
            a is Row.Empty && b is Row.Empty -> a.text == b.text
            a is Row.Section && b is Row.Section -> a.text == b.text
            else -> false
        }
    }
}

/** Ligne de titre standard : artiste · album. */
fun trackRows(
    tracks: List<Track>,
    playingPath: String?,
    liked: Set<String>,
    /** Lecture en cours (sinon l'indicateur du titre courant est figé). */
    isPlaying: Boolean,
    subtitle: (Track) -> String = { "${it.artist} · ${it.album}" },
    numbered: Boolean = false,
    draggable: Boolean = false,
): List<Row.TrackRow> = tracks.mapIndexed { i, t ->
    Row.TrackRow(
        t, i, subtitle(t), t.path == playingPath, t.path in liked,
        paused = t.path == playingPath && !isPlaying,
        number = if (numbered) t.trackNo else null,
        draggable = draggable,
    )
}

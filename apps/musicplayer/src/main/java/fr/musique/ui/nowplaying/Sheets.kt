package fr.musique.ui.nowplaying

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.musique.App
import fr.musique.MainActivity
import fr.musique.MainViewModel
import fr.musique.R
import fr.musique.databinding.ItemBandBinding
import fr.musique.databinding.SheetEqBinding
import fr.musique.databinding.SheetListBinding
import fr.musique.player.PlayerHub
import fr.musique.player.QueueEntry
import fr.musique.player.Sleep
import fr.suite.core.ui.Accent
import fr.musique.ui.common.Fmt
import fr.musique.ui.common.fillWidth
import kotlinx.coroutines.launch
import java.util.Locale

/** Feuille du bas ouverte en grand directement. */
abstract class ExpandedSheet : BottomSheetDialogFragment() {
    override fun onStart() {
        super.onStart()
        (dialog as? BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }
    }
}

// ==================================================================== minuteur

object SleepDialog {
    private val choices = listOf(
        "Désactivé" to 0L, "5 minutes" to 5L, "15 minutes" to 15L, "30 minutes" to 30L,
        "45 minutes" to 45L, "1 heure" to 60L, "1 h 30" to 90L, "Fin du titre" to -1L,
    )

    fun show(ctx: Context) {
        val current = PlayerHub.sleep.value
        val title = when (current) {
            Sleep.Off -> "Minuteur de sommeil"
            Sleep.EndOfTrack -> "Arrêt à la fin du titre"
            is Sleep.At -> "Arrêt dans " + Fmt.time(current.endElapsed - SystemClock.elapsedRealtime())
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setItems(choices.map { it.first }.toTypedArray()) { _, i ->
                val min = choices[i].second
                PlayerHub.sleep.value = when {
                    min == 0L -> Sleep.Off
                    min < 0 -> Sleep.EndOfTrack
                    else -> Sleep.At(SystemClock.elapsedRealtime() + min * 60_000)
                }
            }
            .show()
    }
}

// ==================================================================== file d'attente

class QueueSheet : ExpandedSheet() {
    private val vm: MainViewModel by activityViewModels()
    private var entries: MutableList<QueueEntry> = mutableListOf()
    private lateinit var touch: ItemTouchHelper

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val b = SheetListBinding.inflate(inflater, container, false)
        b.title.text = "File d'attente"
        b.action.visibility = View.VISIBLE
        b.action.text = "Vider"
        b.action.setOnClickListener { vm.player.clearUpcoming() }
        val adapter = QueueAdapter()
        b.list.layoutManager = LinearLayoutManager(requireContext())
        b.list.adapter = adapter
        b.list.layoutParams.height = (resources.displayMetrics.heightPixels * 0.7).toInt()

        var dragFrom = -1
        var dragTo = -1
        touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, ItemTouchHelper.START or ItemTouchHelper.END,
        ) {
            override fun isLongPressDragEnabled() = false
            override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                // Le titre en cours (position 0) reste en place.
                if (vh.bindingAdapterPosition <= 0) return 0
                // En aléatoire, l'ordre affiché n'est pas celui de la liste : suppression seulement.
                val drag = if (vm.player.state.value.shuffle) 0 else ItemTouchHelper.UP or ItemTouchHelper.DOWN
                return makeMovementFlags(drag, ItemTouchHelper.START or ItemTouchHelper.END)
            }

            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val from = vh.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (to <= 0) return false
                if (dragFrom < 0) dragFrom = from
                dragTo = to
                entries.add(to, entries.removeAt(from))
                adapter.notifyItemMoved(from, to)
                return true
            }

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val e = entries.removeAt(vh.bindingAdapterPosition)
                adapter.notifyItemRemoved(vh.bindingAdapterPosition)
                vm.player.removeAt(e.index)
            }

            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                if (dragFrom > 0 && dragTo > 0 && dragFrom != dragTo) {
                    // Hors aléatoire, position affichée k ↔ index courant + k dans la liste du lecteur.
                    val cur = vm.player.state.value.index
                    vm.player.move(cur + dragFrom, cur + dragTo)
                }
                dragFrom = -1
                dragTo = -1
            }
        })
        touch.attachToRecyclerView(b.list)

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.player.queue.collect { q ->
                    entries = q.toMutableList()
                    adapter.refresh()
                    b.subtitle.text = if (q.size > 1) Fmt.count(q.size - 1, "titre à venir", "titres à venir") else "Rien à venir"
                }
            }
        }
        return b.root
    }

    private inner class QueueAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        @SuppressLint("NotifyDataSetChanged")
        fun refresh() = notifyDataSetChanged()

        override fun getItemCount() = entries.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = object : RecyclerView.ViewHolder(
            LayoutInflater.from(parent.context).inflate(R.layout.item_track, parent, false)
        ) {}

        @SuppressLint("ClickableViewAccessibility")
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val e = entries[position]
            val v = holder.itemView
            val m = e.item.mediaMetadata
            val current = position == 0
            v.findViewById<TextView>(R.id.title).apply {
                text = m.title
                setTextColor(if (current) Accent.primary(context) else ContextCompat.getColor(context, fr.suite.core.ui.R.color.on_bg))
            }
            v.findViewById<TextView>(R.id.subtitle).text = if (current) "En cours · ${m.artist}" else m.artist
            App.instance.art.load(v.findViewById<ImageView>(R.id.art), vm.track(e.item.mediaId), 48)
            val drag = v.findViewById<View>(R.id.drag)
            drag.visibility = if (current || vm.player.state.value.shuffle) View.INVISIBLE else View.VISIBLE
            drag.setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) touch.startDrag(holder)
                false
            }
            v.findViewById<View>(R.id.menu).visibility = View.GONE
            v.setOnClickListener { vm.player.playIndex(e.index) }
        }
    }
}

// ==================================================================== actions d'un titre

class TrackActionsSheet : ExpandedSheet() {
    private val vm: MainViewModel by activityViewModels()
    private val main get() = requireActivity() as MainActivity

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        val b = SheetListBinding.inflate(inflater, container, false)
        val path = requireArguments().getString("path")!!
        val playlistId = requireArguments().getLong("playlist")
        val index = requireArguments().getInt("index")
        val t = vm.track(path) ?: run { dismiss(); return null }
        b.title.text = t.title
        b.subtitle.text = "${t.artist} · ${t.album}"
        b.art.visibility = View.VISIBLE
        vm.app.art.load(b.art, t, 52)
        b.list.visibility = View.GONE

        fun action(icon: Int, label: String, run: () -> Unit) {
            val tv = inflater.inflate(R.layout.item_action, b.actions, false) as TextView
            tv.text = label
            val d = ContextCompat.getDrawable(requireContext(), icon)!!.mutate()
            d.setTint(ContextCompat.getColor(requireContext(), fr.suite.core.ui.R.color.on_surface_variant))
            tv.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null)
            tv.setOnClickListener { dismiss(); run() }
            b.actions.addView(tv)
        }

        val liked = vm.userData.isLiked(path)
        action(if (liked) R.drawable.ic_heart else R.drawable.ic_heart_outline, if (liked) "Retirer des titres likés" else "J'aime") {
            vm.userData.toggleLike(path)
        }
        action(R.drawable.ic_play_next, "Lire ensuite") {
            vm.player.playNext(listOf(t)); main.snack("Sera lu juste après")
        }
        action(R.drawable.ic_queue, "Ajouter à la file d'attente") {
            vm.player.addToQueue(listOf(t)); main.snack("Ajouté à la file d'attente")
        }
        action(R.drawable.ic_playlist_add, "Ajouter à une playlist") { main.pickPlaylist(listOf(t.path)) }
        if (playlistId >= 0 && index >= 0) {
            action(R.drawable.ic_delete, "Retirer de cette playlist") {
                val p = vm.userData.playlists.value.firstOrNull { it.id == playlistId } ?: return@action
                val paths = p.paths.toMutableList()
                // L'index est celui des titres affichés (fichiers existants) : on retrouve l'élément correspondant.
                val shown = vm.tracksOf(p)
                if (index < shown.size) {
                    var k = -1
                    var seen = -1
                    for (i in paths.indices) {
                        if (vm.track(paths[i]) != null) seen++
                        if (seen == index) { k = i; break }
                    }
                    if (k >= 0) paths.removeAt(k)
                    vm.userData.setPlaylistTracks(playlistId, paths)
                }
            }
        }
        action(R.drawable.ic_album, "Voir l'album") { main.openAlbum(t) }
        action(R.drawable.ic_person, "Voir l'artiste") { main.openArtist(t) }
        action(R.drawable.ic_edit, "Modifier les infos") { main.editTags(listOf(t.path)) }
        return b.root
    }

    companion object {
        fun newInstance(path: String, playlistId: Long, index: Int) = TrackActionsSheet().apply {
            arguments = bundleOf("path" to path, "playlist" to playlistId, "index" to index)
        }
    }
}

// ==================================================================== égaliseur

class EqSheet : ExpandedSheet() {
    private val vm: MainViewModel by activityViewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val b = SheetEqBinding.inflate(inflater, container, false)
        val prefs = vm.prefs
        val fx = PlayerHub.fx
        b.enabled.isChecked = prefs.eqEnabled
        b.enabled.setOnCheckedChangeListener { _, on -> prefs.eqEnabled = on; PlayerHub.fx?.apply() }

        if (fx == null || !fx.available) {
            b.unavailable.visibility = View.VISIBLE
            b.presets.visibility = View.GONE
        } else {
            val range = fx.range
            val sliders = mutableListOf<com.google.android.material.slider.Slider>()
            val values = mutableListOf<TextView>()

            fun showLevels() {
                for (i in 0 until fx.bands) {
                    val lvl = (Math.round(fx.level(i) / 100f) * 100).coerceIn(range.first, range.last)
                    sliders[i].value = lvl.toFloat()
                    values[i].text = db(lvl)
                }
            }

            // Préréglages
            val custom = Chip(requireContext()).apply { text = "Personnalisé"; isCheckable = true; id = View.generateViewId() }
            b.presets.addView(custom)
            val presetChips = fx.presets.mapIndexed { i, name ->
                Chip(requireContext()).apply {
                    text = name
                    isCheckable = true
                    id = View.generateViewId()
                    setOnClickListener {
                        prefs.eqPreset = i
                        fx.apply()
                        showLevels()
                    }
                }.also { b.presets.addView(it) }
            }
            custom.setOnClickListener {
                prefs.eqPreset = -1
                prefs.eqLevels = (0 until fx.bands).map { fx.level(it) }
            }
            (presetChips.getOrNull(prefs.eqPreset) ?: custom).isChecked = true

            // Bandes
            for (i in 0 until fx.bands) {
                val row = ItemBandBinding.inflate(inflater, b.bands, true)
                val hz = fx.centerHz(i)
                row.freq.text = if (hz >= 1000) String.format(Locale.FRANCE, "%.1f kHz", hz / 1000f).replace(",0", "") else "$hz Hz"
                row.slider.valueFrom = range.first.toFloat()
                row.slider.valueTo = range.last.toFloat()
                row.slider.stepSize = 100f
                sliders += row.slider
                values += row.value
                row.slider.addOnChangeListener { _, v, fromUser ->
                    row.value.text = db(v.toInt())
                    if (!fromUser) return@addOnChangeListener
                    val levels = (0 until fx.bands).map { if (it == i) v.toInt() else fx.level(it) }
                    prefs.eqPreset = -1
                    prefs.eqLevels = levels
                    custom.isChecked = true
                    if (!prefs.eqEnabled) b.enabled.isChecked = true
                    fx.apply()
                }
            }
            // Les niveaux sont arrondis au pas de 100 mB du curseur.
            showLevels()
        }

        b.bass.fillWidth()
        b.bass.value = (prefs.bassBoost / 50 * 50).coerceIn(0, 1000).toFloat()
        b.bass.addOnChangeListener { _, v, fromUser ->
            if (!fromUser) return@addOnChangeListener
            prefs.bassBoost = v.toInt()
            if (!prefs.eqEnabled && v > 0) b.enabled.isChecked = true
            PlayerHub.fx?.apply()
        }
        return b.root
    }

    private fun db(mb: Int) = String.format(Locale.FRANCE, "%+.0f dB", mb / 100f)
}

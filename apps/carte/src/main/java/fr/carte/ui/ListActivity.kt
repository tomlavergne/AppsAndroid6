package fr.carte.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.carte.App
import fr.carte.R
import fr.carte.data.Geo
import fr.carte.data.Gpx
import fr.carte.data.Place
import fr.carte.data.Track
import fr.carte.share.Zones
import fr.carte.databinding.ActivityListBinding
import fr.carte.track.Recording
import fr.suite.core.ui.Accent
import kotlin.math.roundToInt

/** Lieux enregistrés, trajets ou zones hors ligne, selon [EXTRA_KIND]. */
class ListActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding
    private val db get() = App.instance.db
    private val kind get() = intent.getStringExtra(EXTRA_KIND) ?: PLACES
    private val adapter = RowAdapter(::open, ::menu)
    private val main = Handler(Looper.getMainLooper())
    private var exporting: Track? = null

    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument("application/gpx+xml")) { uri ->
        val t = exporting ?: return@registerForActivityResult
        exporting = null
        if (uri == null) return@registerForActivityResult
        Thread {
            val ok = runCatching {
                contentResolver.openOutputStream(uri)?.use { it.write(Gpx.write(t.name, db.points(t.id)).toByteArray(Charsets.UTF_8)) } ?: error("")
            }.isSuccess
            main.post { Toast.makeText(this, if (ok) "Trajet exporté" else "Export impossible", Toast.LENGTH_SHORT).show() }
        }.start()
    }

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
        b.back.setOnClickListener { finish() }
        b.heading.text = when (kind) { TRACKS -> "Trajets"; ZONES -> "Zones hors ligne"; else -> "Lieux enregistrés" }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        Zones.listen(zonesChanged)
        load()
    }

    override fun onPause() {
        Zones.unlisten(zonesChanged)
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun load() {
        when (kind) {
            TRACKS -> show(db.tracks().map { t -> Row(R.drawable.ic_track, t.name, trackDetail(t), t) },
                "Aucun trajet pour l'instant.\n\nSur la carte, le bouton ⟋ enregistre ton trajet, même écran éteint.")
            ZONES -> showZones()
            else -> show(db.places().map { p -> Row(icon(p.kind), p.name, label(p), p) },
                "Aucun lieu enregistré.\n\nSur la carte, appuie longuement sur un endroit ou cherche une adresse, puis touche le marque-page.")
        }
    }

    private fun show(rows: List<Row>, empty: String) {
        adapter.rows = rows
        b.empty.text = empty
        b.empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun trackDetail(t: Track): String {
        val date = DateUtils.formatDateTime(this, t.started, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
        if (t.ended == 0L) return if (Recording.trackId == t.id) "En cours · ${Geo.km(Recording.stats.distance)}" else "$date · interrompu"
        return listOfNotNull(date, Geo.km(t.distance), Geo.duration(t.movingMs), if (t.gain >= 1) "+${t.gain.roundToInt()} m" else null).joinToString(" · ")
    }

    // --- Zones ---

    private val zonesChanged: () -> Unit = { if (kind == ZONES) load() }

    private fun showZones() {
        val (cache, pinned) = App.instance.tiles.sizes()
        val rows = Zones.list().map { z ->
            val type = if (z.vector) "vectorielle" else "classique"
            val detail = when (z.state) {
                Zones.DONE -> "Prête hors ligne · carte $type"
                Zones.PAUSED -> "Interrompu (pas de réseau ?) · toucher pour reprendre"
                else -> "Téléchargement… ${(100.0 * z.done / z.total.coerceAtLeast(1)).roundToInt().coerceIn(0, 99)} % · carte $type"
            }
            Row(R.drawable.ic_download, z.name, detail, z)
        }
        val f = { n: Long -> Formatter.formatShortFileSize(this, n) }
        b.heading.text = "Zones hors ligne"
        show(rows, "Aucune zone téléchargée.\n\nSur la carte, affiche ta ville ou ta région, puis menu ☰ → « Télécharger cette zone ».")
        storage.text = "Carte stockée pour toute la suite : zones ${f(pinned)}, cache ${f(cache)} (au plus ${f(fr.carte.share.TileStore.LIMIT)})."
    }

    private val storage by lazy {
        android.widget.TextView(this).apply {
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, pad / 2)
            setTextColor(androidx.core.content.ContextCompat.getColor(this@ListActivity, fr.suite.core.ui.R.color.muted))
            (b.root as android.widget.LinearLayout).addView(this, 1)
        }
    }

    // --- Actions ---

    private fun open(r: Row) {
        when (val t = r.tag) {
            is Place -> startActivity(MainActivity.showPlace(this, t.id))
            is Track -> startActivity(MainActivity.showTrack(this, t.id))
            is Zones.Zone -> if (t.state == Zones.PAUSED) { Zones.resume(t.id); load() } else confirmDelete(t)
        }
    }

    private fun menu(r: Row, anchor: View) {
        val pm = PopupMenu(this, anchor)
        when (val t = r.tag) {
            is Place -> {
                pm.menu.add("Renommer…").setOnMenuItemClickListener { rename(t.name) { db.save(t.copy(name = it)); load() }; true }
                pm.menu.add("Supprimer").setOnMenuItemClickListener { db.deletePlace(t.id); load(); true }
            }
            is Track -> {
                pm.menu.add("Renommer…").setOnMenuItemClickListener { rename(t.name) { db.renameTrack(t.id, it); load() }; true }
                if (t.ended != 0L) {
                    pm.menu.add("Exporter en GPX…").setOnMenuItemClickListener { exporting = t; export.launch(Gpx.fileName(t.name)); true }
                    pm.menu.add("Supprimer").setOnMenuItemClickListener {
                        MaterialAlertDialogBuilder(this).setTitle("Supprimer ce trajet ?").setMessage(t.name)
                            .setPositiveButton("Supprimer") { _, _ -> db.deleteTrack(t.id); load() }
                            .setNegativeButton("Annuler", null).show()
                        true
                    }
                }
            }
            is Zones.Zone -> {
                if (t.state == Zones.PAUSED) pm.menu.add("Reprendre").setOnMenuItemClickListener { Zones.resume(t.id); load(); true }
                pm.menu.add("Supprimer").setOnMenuItemClickListener { confirmDelete(t); true }
            }
        }
        pm.show()
    }

    private fun confirmDelete(z: Zones.Zone) {
        MaterialAlertDialogBuilder(this).setTitle("Supprimer cette zone ?")
            .setMessage("« ${z.name} » ne sera plus disponible sans Internet.")
            .setPositiveButton("Supprimer") { _, _ -> Zones.delete(z.id) { load() } }
            .setNegativeButton("Annuler", null).show()
    }

    private fun rename(current: String, done: (String) -> Unit) {
        val input = EditText(this).apply { setText(current); setSelectAllOnFocus(true); isSingleLine = true }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = FrameLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        MaterialAlertDialogBuilder(this).setTitle("Renommer").setView(box)
            .setPositiveButton("OK") { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(done) }
            .setNegativeButton("Annuler", null).show()
        input.requestFocus()
    }

    companion object {
        private const val EXTRA_KIND = "kind"
        const val PLACES = "places"
        const val TRACKS = "tracks"
        const val ZONES = "zones"

        fun intent(ctx: Context, kind: String) = Intent(ctx, ListActivity::class.java).putExtra(EXTRA_KIND, kind)

        fun icon(kind: String) = when (kind) { Place.HOME -> R.drawable.ic_home; Place.WORK -> R.drawable.ic_work; else -> R.drawable.ic_place }

        fun label(p: Place) = when (p.kind) { Place.HOME -> "Maison"; Place.WORK -> "Travail"; else -> Geo.coords(p.lat, p.lon) }
    }
}

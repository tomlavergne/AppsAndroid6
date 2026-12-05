package fr.fichiers.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.fichiers.App
import fr.fichiers.R
import fr.fichiers.data.Entry
import fr.fichiers.data.Fmt
import fr.fichiers.databinding.ActivityListBinding
import fr.fichiers.fs.Fs
import fr.fichiers.fs.Job
import fr.fichiers.fs.Volume
import fr.fichiers.fs.Walk
import fr.suite.core.ui.Accent
import java.io.File
import kotlin.concurrent.thread

/** Faire de la place : plus gros fichiers, plus gros dossiers, doublons ; chacun s'ouvre ou va à la corbeille. */
class AnalyzeActivity : AppCompatActivity() {
    private lateinit var b: ActivityListBinding
    private var job: Job? = null
    private lateinit var volume: Volume
    private val removed = HashSet<String>()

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
        b.title.text = "Faire de la place"
        b.back.setOnClickListener { finish() }
        b.list.isVisible = false
        b.scroll.isVisible = true
        val vols = Fs.volumes(this)
        volume = vols.first()
        if (vols.size > 1) {
            b.action.isVisible = true
            b.action.setOnClickListener { v ->
                val m = PopupMenu(this, v)
                vols.forEachIndexed { i, vol -> m.menu.add(0, i, i, vol.name) }
                m.setOnMenuItemClickListener { volume = vols[it.itemId]; run(); true }
                m.show()
            }
        }
        run()
    }

    override fun onDestroy() {
        job?.cancelled = true
        super.onDestroy()
    }

    private fun run() {
        job?.cancelled = true
        val j = Job()
        job = j
        b.action.text = volume.name
        b.content.removeAllViews()
        b.loading.isVisible = true
        b.info.text = "Analyse de ${volume.name}…"
        val root = volume.path
        thread {
            val report = runCatching {
                Walk.analyze(root, j) { n -> runOnUiThread { if (!j.cancelled) b.info.text = "Analyse de ${volume.name} : ${Fmt.count(n, "fichier vu", "fichiers vus")}…" } }
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed || j.cancelled) return@runOnUiThread
                b.loading.isVisible = false
                if (report == null) { b.info.text = "Analyse impossible."; return@runOnUiThread }
                show(report)
            }
        }
    }

    private fun show(r: Walk.Report) {
        b.info.text = "${volume.name} : ${Fmt.size(volume.free)} libres sur ${Fmt.size(volume.total)} · ${Fmt.count(r.scanned, "fichier", "fichiers")}"
        val dupWaste = r.duplicates.sumOf { g -> g.drop(1).sumOf { it.size } }
        if (r.duplicates.isNotEmpty()) {
            header("Doublons · ${Fmt.size(dupWaste)} à gagner")
            r.duplicates.forEach { g ->
                note("${g.size} copies de « ${g[0].name} » (${Fmt.size(g[0].size)} chacune)")
                g.forEach { row(it, folder = true) }
            }
        }
        header("Plus gros fichiers")
        r.largest.forEach { row(it, folder = true) }
        header("Plus gros dossiers")
        r.folders.forEach { row(it, folder = false) }
    }

    private fun header(text: String) {
        val v = LayoutInflater.from(this).inflate(R.layout.item_header, b.content, false) as TextView
        v.text = text
        b.content.addView(v)
    }

    private fun note(text: String) {
        val dp = resources.displayMetrics.density
        b.content.addView(TextView(this).apply {
            this.text = text
            setTextColor(getColor(fr.suite.core.ui.R.color.muted))
            setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0)
        })
    }

    /** Une ligne : icône, nom, taille ; toucher pour ouvrir, voir le dossier ou mettre à la corbeille. */
    private fun row(e: Entry, folder: Boolean) {
        val v = LayoutInflater.from(this).inflate(R.layout.item_file, b.content, false)
        val icon = v.findViewById<ImageView>(R.id.icon)
        v.findViewById<TextView>(R.id.name).text = e.name
        val sub = v.findViewById<TextView>(R.id.sub)
        sub.text = if (folder) "${Fmt.size(e.size)} · ${e.path.substringBeforeLast('/').removePrefix(volume.path).ifEmpty { "/" }}" else Fmt.size(e.size)
        val fallback = { icon.scaleType = ImageView.ScaleType.CENTER_INSIDE; icon.setImageResource(FileAdapter.icon(e.kind)) }
        if (Thumbs.has(e)) Thumbs.load(icon, e, (44 * resources.displayMetrics.density).toInt(), fallback) else fallback()
        icon.clipToOutline = true
        v.setOnClickListener { actions(e, v) }
        b.content.addView(v)
    }

    private fun actions(e: Entry, row: View) {
        if (e.path in removed) return
        val m = PopupMenu(this, row)
        if (!e.dir) m.menu.add(0, 1, 0, "Ouvrir")
        m.menu.add(0, 2, 1, if (e.dir) "Ouvrir le dossier" else "Afficher dans le dossier")
        m.menu.add(0, 3, 2, "Mettre à la corbeille")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> Opener.open(this, File(e.path))
                2 -> startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_PATH, if (e.dir) e.path else e.path.substringBeforeLast('/')))
                3 -> MaterialAlertDialogBuilder(this)
                    .setTitle("Mettre « ${e.name} » à la corbeille ?")
                    .setMessage("Tu pourras le restaurer pendant 30 jours.")
                    .setNegativeButton("Annuler", null)
                    .setPositiveButton("Corbeille") { _, _ -> trash(e, row) }
                    .show()
            }
            true
        }
        m.show()
    }

    private fun trash(e: Entry, row: View) {
        thread {
            val r = runCatching { App.instance.trash.put(listOf(File(e.path))) }.getOrNull()
            runOnUiThread {
                if (r == null || r.failed.isNotEmpty()) { Toast.makeText(this, "Impossible ici : stockage en lecture seule", Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                removed += e.path
                row.alpha = 0.4f
                row.findViewById<TextView>(R.id.sub).text = "Mis à la corbeille"
            }
        }
    }
}

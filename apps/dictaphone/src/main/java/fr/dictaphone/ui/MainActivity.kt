package fr.dictaphone.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.PopupMenu
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.dictaphone.App
import fr.dictaphone.R
import fr.dictaphone.data.Fmt
import fr.dictaphone.data.Rec
import fr.dictaphone.databinding.ActivityMainBinding
import fr.dictaphone.rec.Media
import fr.dictaphone.rec.Recorder
import fr.dictaphone.rec.RecorderService
import fr.suite.core.ui.Accent
import kotlin.concurrent.thread

/** La liste des enregistrements et, en bas, le bouton rouge (avec la durée et la forme d'onde pendant l'enregistrement). */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val db get() = App.instance.db
    private val prefs get() = App.instance.prefs
    private val adapter = RecAdapter(::open, ::more)
    private var exporting: Rec? = null
    private var lastState = Recorder.State.IDLE

    private val mic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) start() else if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) micSettings()
    }
    private val notif = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument(Actions.MIME)) { uri ->
        val r = exporting ?: return@registerForActivityResult
        if (uri != null) Actions.exportTo(this, r, uri)
    }
    private val update: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.liveWave.live = true
        b.record.setOnClickListener {
            when (Recorder.state) {
                Recorder.State.IDLE -> askAndStart()
                Recorder.State.RECORDING, Recorder.State.PAUSED -> RecorderService.stop(this)
                Recorder.State.SAVING -> {}
            }
        }
        b.pause.setOnClickListener {
            if (Recorder.state == Recorder.State.RECORDING) RecorderService.pause(this)
            else if (Recorder.state == Recorder.State.PAUSED) RecorderService.resume(this)
        }
        b.menu.setOnClickListener { v ->
            val m = PopupMenu(this, v)
            m.menu.add("Corbeille")
            m.setOnMenuItemClickListener { startActivity(Intent(this, TrashActivity::class.java)); true }
            m.show()
        }
    }

    override fun onStart() {
        super.onStart()
        Recorder.listen(update)
        lastState = Recorder.state
        render()
    }

    override fun onStop() {
        super.onStop()
        Recorder.unlisten(update)
    }

    override fun onResume() {
        super.onResume()
        reload()
        if (!Recorder.active) {
            // Enregistrement interrompu (app arrêtée en plein enregistrement) : on le remet dans la liste.
            thread {
                val n = runCatching { Media.recover(this, Recorder.key) }.getOrDefault(0)
                if (n > 0) runOnUiThread {
                    reload()
                    snack(if (n == 1) "Un enregistrement interrompu a été récupéré" else "$n enregistrements interrompus ont été récupérés")
                }
            }
        }
    }

    private fun reload() {
        val list = db.list(trashed = false)
        adapter.items = list
        b.empty.isVisible = list.isEmpty() && !Recorder.active
    }

    // ------------------------------------------------------------------ enregistrement

    private fun askAndStart() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { start(); return }
        // Refusée pour de bon : seuls les réglages d'Android peuvent encore l'accorder.
        if (prefs.askedMic && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) { micSettings(); return }
        prefs.askedMic = true
        mic.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun start() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notif.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        RecorderService.start(this)
    }

    private fun micSettings() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Micro non autorisé")
            .setMessage("Pour enregistrer, autorise le micro dans les réglages d'Android (Autorisations).")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Réglages") { _, _ ->
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))) }
            }
            .show()
    }

    /** Met l'écran à jour selon l'enregistrement en cours. */
    private fun render() {
        val st = Recorder.state
        val active = st == Recorder.State.RECORDING || st == Recorder.State.PAUSED
        b.recInfo.isVisible = st != Recorder.State.IDLE
        b.pause.visibility = if (active) View.VISIBLE else View.INVISIBLE
        b.record.isEnabled = st != Recorder.State.SAVING
        b.record.setIconResource(if (st == Recorder.State.IDLE) R.drawable.ic_mic else R.drawable.ic_stop)
        b.record.contentDescription = if (st == Recorder.State.IDLE) "Enregistrer" else "Arrêter et garder"
        b.pause.setIconResource(if (st == Recorder.State.PAUSED) R.drawable.ic_mic else R.drawable.ic_pause)
        b.pause.contentDescription = if (st == Recorder.State.PAUSED) "Reprendre" else "Pause"
        b.timer.text = Fmt.duration(Recorder.elapsedMs)
        b.status.text = when (st) {
            Recorder.State.RECORDING -> "Enregistrement…"
            Recorder.State.PAUSED -> if (Recorder.byCall) "En pause : appel reçu" else "En pause"
            Recorder.State.SAVING -> "Enregistrement en cours de rangement…"
            Recorder.State.IDLE -> ""
        }
        b.liveWave.show(Recorder.levels, Recorder.levelCount)
        if (st == Recorder.State.IDLE && lastState != Recorder.State.IDLE) {
            reload()
            Recorder.saved?.let { r -> snack("« ${r.name} » enregistré", "Écouter") { open(r) } }
            Recorder.saved = null
        }
        if (st != lastState) b.empty.isVisible = adapter.items.isEmpty() && st == Recorder.State.IDLE
        lastState = st
        Recorder.message?.let { snack(it); Recorder.message = null }
    }

    private fun snack(text: String, action: String? = null, run: (() -> Unit)? = null) {
        val s = Snackbar.make(b.root, text, Snackbar.LENGTH_LONG).setAnchorView(b.panel)
        if (action != null && run != null) s.setAction(action) { run() }
        s.show()
    }

    // ------------------------------------------------------------------ liste

    private fun open(r: Rec) = startActivity(PlayerActivity.intent(this, r.id))

    private fun more(r: Rec, anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Renommer")
        m.menu.add(0, 2, 1, "Partager")
        m.menu.add(0, 3, 2, "Exporter…")
        m.menu.add(0, 4, 3, "Supprimer")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> Actions.rename(this, r) { reload() }
                2 -> Actions.share(this, r)
                3 -> { exporting = r; Actions.export(export, r) }
                4 -> trash(r)
            }
            true
        }
        m.show()
    }

    private fun trash(r: Rec) {
        db.setTrashed(r.id, System.currentTimeMillis())
        reload()
        snack("Mis à la corbeille", "Annuler") { db.setTrashed(r.id, 0); reload() }
    }
}

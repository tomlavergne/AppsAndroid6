package fr.outils.ui

import android.Manifest
import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.PopupMenu
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import fr.outils.data.Sound
import kotlin.math.roundToInt

/** Sonomètre : niveau sonore approché, minimum, moyenne, maximum. Rien n'est enregistré. */
class SoundActivity : ToolActivity() {
    private val meter by lazy { MeterView(this) }
    private val stats = Sound.Stats()
    @Volatile private var running = false
    private var thread: Thread? = null
    private var paused = false
    private var asked = false
    private lateinit var statsText: android.widget.TextView
    private lateinit var pauseButton: MaterialButton

    private val perm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { setup(); start() } else denied()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b.title.text = "Sonomètre"
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (granted(Manifest.permission.RECORD_AUDIO)) setup()
        else if (savedInstanceState == null) { asked = true; perm.launch(Manifest.permission.RECORD_AUDIO) } else denied()
    }

    private fun denied() {
        message("Le sonomètre a besoin du micro pour mesurer le bruit. Rien n'est enregistré.", "Autoriser") {
            if (shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) || !asked) { asked = true; perm.launch(Manifest.permission.RECORD_AUDIO) }
            else openAppSettings()
        }
    }

    private var ready = false

    private fun setup() {
        if (ready) return
        ready = true
        value("– dB")
        sub("")
        content(meter)
        b.footer.removeAllViews()
        statsText = footerText("")
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pauseButton = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle).apply {
            text = "Pause"
            setOnClickListener { paused = !paused; text = if (paused) "Reprendre" else "Pause"; if (paused) stop() else start() }
        }
        val reset = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonTonalStyle).apply {
            text = "Remettre à zéro"
            setOnClickListener { stats.reset(); meter.clear(); showStats() }
        }
        val lp = { LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (4 * dp).toInt(); marginEnd = (4 * dp).toInt() } }
        row.addView(pauseButton, lp()); row.addView(reset, lp())
        b.footer.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        footerText("Valeur approchée : le micro d'un téléphone n'est pas un appareil de mesure.")
        b.menu.visibility = View.VISIBLE
        b.menu.setOnClickListener { v ->
            val m = PopupMenu(this, v)
            m.menu.add("Étalonner")
            m.setOnMenuItemClickListener { calibrate(); true }
            m.show()
        }
        showStats()
    }

    override fun onResume() {
        super.onResume()
        if (ready && !paused) start()
    }

    override fun onPause() {
        stop()
        super.onPause()
    }

    @SuppressLint("MissingPermission") // vérifiée avant
    private fun start() {
        if (running || !granted(Manifest.permission.RECORD_AUDIO)) return
        running = true
        val offset = prefs.soundOffset
        thread = Thread({
            val rate = 44100
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            // Sans traitement (gain automatique) quand le téléphone le permet : mesure plus juste.
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            val raw = Build.VERSION.SDK_INT >= 24 && am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            val source = if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
            val rec = runCatching { AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8820) * 2) }.getOrNull()
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                rec?.release()
                runOnUiThread { message("Micro indisponible.") }
                running = false
                return@Thread
            }
            val buf = ShortArray(rate / 10)
            try {
                rec.startRecording()
                while (running) {
                    var n = 0
                    while (n < buf.size && running) {
                        val r = rec.read(buf, n, buf.size - n)
                        if (r <= 0) break
                        n += r
                    }
                    if (n == 0) { if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) break else continue }
                    val db = Sound.spl(Sound.rms(buf, n), offset)
                    runOnUiThread { if (running) show(db) }
                }
            } finally {
                runCatching { rec.stop() }
                rec.release()
            }
        }, "Sonometre").apply { start() }
    }

    private fun stop() {
        running = false
        thread?.join(500)
        thread = null
    }

    private var shownAt = 0L

    private fun show(db: Float) {
        stats.add(db)
        meter.add(db)
        val now = System.currentTimeMillis()
        if (now - shownAt < 250) return
        shownAt = now
        value("${db.roundToInt()} dB")
        sub(Sound.describe(db))
        showStats()
    }

    private fun showStats() {
        statsText.text = if (stats.empty) "Min – · Moy – · Max –"
        else "Min ${stats.min.roundToInt()} · Moy ${stats.avg.roundToInt()} · Max ${stats.max.roundToInt()} dB"
    }

    /** Décalage à ajuster avec un vrai sonomètre ou une source connue. */
    private fun calibrate() {
        val slider = Slider(this).apply {
            valueFrom = -20f; valueTo = 20f; stepSize = 1f
            value = (prefs.soundOffset - Sound.DEFAULT_OFFSET).roundToInt().toFloat().coerceIn(-20f, 20f)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (8 * dp).toInt(), (24 * dp).toInt(), 0)
            addView(slider)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Étalonner")
            .setMessage("Si tu connais le niveau réel (avec un vrai sonomètre), corrige l'écart ici, en dB.")
            .setView(box)
            .setNeutralButton("Par défaut") { _, _ -> prefs.soundOffset = Sound.DEFAULT_OFFSET; restart() }
            .setNegativeButton("Annuler", null)
            .setPositiveButton("OK") { _, _ -> prefs.soundOffset = Sound.DEFAULT_OFFSET + slider.value; restart() }
            .show()
    }

    private fun restart() {
        stats.reset(); meter.clear(); showStats()
        stop()
        if (!paused) start()
    }
}

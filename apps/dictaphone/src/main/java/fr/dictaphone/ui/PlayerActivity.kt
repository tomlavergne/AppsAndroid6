package fr.dictaphone.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.dictaphone.App
import fr.dictaphone.R
import fr.dictaphone.data.Files
import fr.dictaphone.data.Fmt
import fr.dictaphone.data.Rec
import fr.dictaphone.data.Trim
import fr.dictaphone.databinding.ActivityPlayerBinding
import fr.dictaphone.rec.Media
import fr.dictaphone.rec.Recorder
import fr.suite.core.ui.Accent
import kotlin.concurrent.thread

/** Écoute d'un enregistrement : forme d'onde, ±10 s, vitesse ; renommer, partager, exporter, couper, supprimer. */
class PlayerActivity : AppCompatActivity() {
    private lateinit var b: ActivityPlayerBinding
    private val db get() = App.instance.db
    private val prefs get() = App.instance.prefs
    private var rec: Rec? = null
    private var player: MediaPlayer? = null
    private var duration = 0L
    private var seeking = false
    private val main = Handler(Looper.getMainLooper())
    private val am by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private var focus: AudioFocusRequest? = null
    private var noisyRegistered = false

    private val export = registerForActivityResult(ActivityResultContracts.CreateDocument(Actions.MIME)) { uri ->
        val r = rec ?: return@registerForActivityResult
        if (uri != null) Actions.exportTo(this, r, uri)
    }

    private val ticker = object : Runnable {
        override fun run() {
            showPosition()
            if (player?.isPlaying == true) main.postDelayed(this, 50)
        }
    }

    /** Casque débranché : pause. */
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = pause()
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) main.post { pause() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        val r = db.get(intent.getLongExtra(EXTRA_ID, 0))
        if (r == null) { finish(); return }
        b.back.setOnClickListener { finish() }
        b.name.setOnClickListener { rename() }
        b.share.setOnClickListener { rec?.let { Actions.share(this, it) } }
        b.menu.setOnClickListener { menu(it) }
        b.play.setOnClickListener { if (player?.isPlaying == true) pause() else play() }
        b.back10.setOnClickListener { skip(-10_000) }
        b.fwd10.setOnClickListener { skip(10_000) }
        b.speed.setOnClickListener { nextSpeed() }
        b.trim.setOnClickListener { startTrim() }
        b.trimCancel.setOnClickListener { endTrim() }
        b.trimCopy.setOnClickListener { saveTrim(replace = false) }
        b.trimReplace.setOnClickListener { confirmReplace() }
        b.wave.onSeeking = { f -> seeking = true; b.position.text = Fmt.duration((f * duration).toLong()) }
        b.wave.onSeek = { f -> seeking = false; seekTo((f * duration).toLong()) }
        b.wave.onTrim = { _, _ -> showTrim() }
        load(r)
        if (savedInstanceState != null) {
            seekTo(savedInstanceState.getLong("pos"))
            if (savedInstanceState.getBoolean("trim")) {
                startTrim()
                b.wave.setTrim(savedInstanceState.getFloat("from"), savedInstanceState.getFloat("to"))
                showTrim()
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putLong("pos", player?.currentPosition?.toLong() ?: 0)
        out.putBoolean("trim", b.wave.trimming)
        out.putFloat("from", b.wave.trimFrom)
        out.putFloat("to", b.wave.trimTo)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        release()
        super.onDestroy()
    }

    /** Ouvre le fichier et affiche nom, date, forme d'onde. */
    private fun load(r: Rec) {
        rec = r
        release()
        b.name.text = r.name
        b.sub.text = "${Fmt.date(r.created, System.currentTimeMillis())} · ${Fmt.size(r.size)}"
        val wave = Files.readWave(this, r.key)
        b.wave.show(wave, wave.size)
        val mp = MediaPlayer()
        val ok = runCatching {
            mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            mp.setDataSource(Files.m4a(this, r.key).path)
            mp.prepare()
            mp.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
        }.isSuccess
        if (!ok) {
            mp.release()
            Toast.makeText(this, "Cet enregistrement ne peut pas être lu", Toast.LENGTH_LONG).show()
            duration = r.durationMs
        } else {
            player = mp
            duration = mp.duration.toLong().takeIf { it > 0 } ?: r.durationMs
            mp.setOnCompletionListener { stopped(); b.wave.progress = 1f; showPosition() }
        }
        b.total.text = Fmt.duration(duration)
        b.speed.text = speedLabel(prefs.speed)
        showPosition()
        stopped()
    }

    private fun release() {
        player?.let { runCatching { it.release() } }
        player = null
        abandonFocus()
        if (noisyRegistered) { runCatching { unregisterReceiver(noisy) }; noisyRegistered = false }
    }

    // ------------------------------------------------------------------ lecture

    private fun play() {
        val mp = player ?: return
        if (Recorder.state == Recorder.State.RECORDING) {
            Toast.makeText(this, "Un enregistrement est en cours", Toast.LENGTH_SHORT).show()
            return
        }
        if (!requestFocus()) return
        if (b.wave.trimming) {
            // En coupe : on écoute à partir de la poignée de début.
            val from = (b.wave.trimFrom * duration).toLong()
            if (mp.currentPosition < from || mp.currentPosition >= (b.wave.trimTo * duration).toLong()) mp.seekTo(from.toInt())
        } else if (mp.currentPosition >= duration - 100) mp.seekTo(0)
        val speed = prefs.speed
        // Régler la vitesse lance la lecture : on ne passe par là que si elle n'est pas normale.
        val started = if (speed != 1f) runCatching { mp.playbackParams = mp.playbackParams.setSpeed(speed) }.isSuccess else false
        if (!started) mp.start()
        if (!noisyRegistered) {
            ContextCompat.registerReceiver(this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_EXPORTED)
            noisyRegistered = true
        }
        b.play.setIconResource(R.drawable.ic_pause)
        b.play.contentDescription = "Pause"
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    private fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        stopped()
    }

    private fun stopped() {
        b.play.setIconResource(R.drawable.ic_play)
        b.play.contentDescription = "Lire"
        main.removeCallbacks(ticker)
        abandonFocus()
        if (noisyRegistered) { runCatching { unregisterReceiver(noisy) }; noisyRegistered = false }
    }

    private fun skip(ms: Long) {
        val mp = player ?: return
        seekTo((mp.currentPosition + ms).coerceIn(0, duration))
    }

    private fun seekTo(ms: Long) {
        val mp = player ?: return
        runCatching { mp.seekTo(ms.coerceIn(0, duration).toInt()) }
        b.wave.progress = if (duration > 0) ms.toFloat() / duration else 0f
        b.position.text = Fmt.duration(ms)
    }

    private fun showPosition() {
        val mp = player ?: return
        if (seeking) return
        val pos = mp.currentPosition.toLong()
        b.position.text = Fmt.duration(pos)
        b.wave.progress = if (duration > 0) pos.toFloat() / duration else 0f
        // En coupe : la lecture s'arrête à la poignée de fin.
        if (b.wave.trimming && mp.isPlaying && pos >= (b.wave.trimTo * duration).toLong()) pause()
    }

    private fun nextSpeed() {
        val i = SPEEDS.indexOfFirst { it == prefs.speed }
        val s = SPEEDS[(i + 1) % SPEEDS.size]
        prefs.speed = s
        b.speed.text = speedLabel(s)
        val mp = player ?: return
        if (mp.isPlaying) runCatching { mp.playbackParams = mp.playbackParams.setSpeed(s) }
    }

    private fun speedLabel(s: Float) = (if (s == s.toInt().toFloat()) "${s.toInt()}" else "$s".replace('.', ',')) + "×"

    @Suppress("DEPRECATION")
    private fun requestFocus(): Boolean {
        val granted = if (Build.VERSION.SDK_INT >= 26) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focus = req
            am.requestAudioFocus(req)
        } else {
            am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
        return granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    @Suppress("DEPRECATION")
    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= 26) focus?.let { am.abandonAudioFocusRequest(it) } else am.abandonAudioFocus(focusListener)
        focus = null
    }

    // ------------------------------------------------------------------ actions

    private fun rename() {
        val r = rec ?: return
        Actions.rename(this, r) { name -> rec = r.copy(name = name); b.name.text = name }
    }

    private fun menu(anchor: android.view.View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Renommer")
        m.menu.add(0, 2, 1, "Exporter…")
        m.menu.add(0, 3, 2, "Couper le début ou la fin")
        m.menu.add(0, 4, 3, "Supprimer")
        m.setOnMenuItemClickListener {
            val r = rec
            when (it.itemId) {
                1 -> rename()
                2 -> if (r != null) Actions.export(export, r)
                3 -> startTrim()
                4 -> if (r != null) {
                    pause()
                    db.setTrashed(r.id, System.currentTimeMillis())
                    Toast.makeText(this, "Mis à la corbeille", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
            true
        }
        m.show()
    }

    // ------------------------------------------------------------------ coupe

    private fun startTrim() {
        if (duration < Trim.MIN_MS * 2) { Toast.makeText(this, "Trop court pour être coupé", Toast.LENGTH_SHORT).show(); return }
        pause()
        b.wave.trimming = true
        b.wave.setTrim(0f, 1f)
        // Les commandes de lecture restent, pour écouter la partie gardée.
        b.trim.visibility = android.view.View.INVISIBLE
        b.trimPanel.isVisible = true
        showTrim()
    }

    private fun endTrim() {
        pause()
        b.wave.trimming = false
        b.trim.visibility = android.view.View.VISIBLE
        b.trimPanel.isVisible = false
        showPosition()
    }

    private fun trimRange(): Pair<Long, Long> =
        (b.wave.trimFrom * duration).toLong() to (b.wave.trimTo * duration).toLong()

    private fun showTrim() {
        val (from, to) = trimRange()
        b.trimLabel.text = "${Fmt.duration(from)} – ${Fmt.duration(to)}  (${Fmt.duration(to - from)})"
        val ok = Trim.valid(from, to, duration)
        b.trimCopy.isEnabled = ok
        b.trimReplace.isEnabled = ok
    }

    private fun confirmReplace() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Remplacer l'original ?")
            .setMessage("Les parties retirées seront perdues. « Copie » garde l'original intact.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Remplacer") { _, _ -> saveTrim(replace = true) }
            .show()
    }

    private fun saveTrim(replace: Boolean) {
        val r = rec ?: return
        val (from, to) = trimRange()
        if (!Trim.valid(from, to, duration)) return
        pause()
        if (replace) release() // le fichier va être remplacé
        b.trimCopy.isEnabled = false
        b.trimReplace.isEnabled = false
        thread {
            val res = runCatching { Media.trim(this, r, from, to, replace) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                res.onSuccess { nr ->
                    Toast.makeText(this, if (replace) "Enregistrement coupé" else "Copie « ${nr.name} » créée", Toast.LENGTH_SHORT).show()
                    endTrim()
                    load(nr)
                }.onFailure {
                    Toast.makeText(this, "Coupe impossible", Toast.LENGTH_SHORT).show()
                    if (replace) load(r) else showTrim()
                }
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "id"
        private val SPEEDS = floatArrayOf(1f, 1.25f, 1.5f, 2f, 0.75f)

        fun intent(ctx: Context, id: Long): Intent = Intent(ctx, PlayerActivity::class.java).putExtra(EXTRA_ID, id)
    }
}

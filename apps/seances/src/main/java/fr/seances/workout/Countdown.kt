package fr.seances.workout

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.seances.App
import fr.seances.databinding.DialogCountdownBinding
import fr.seances.stats.Fmt

/**
 * Minuteur guidé : une suite d'étapes (préparation, maintien, changement de côté…). Bip et
 * vibration à la fin de chaque maintien ; l'écran reste allumé.
 */
class Countdown(private val ctx: Context, steps: List<Step>, private val onClose: () -> Unit = {}) {
    /** [prep] : étape de préparation (pas de bip, pas de série validée). */
    class Step(val label: String, val seconds: Int, val prep: Boolean = false, val onDone: () -> Unit = {})

    private val steps = steps.filter { it.seconds > 0 }
    private val b = DialogCountdownBinding.inflate(LayoutInflater.from(ctx))
    private val handler = Handler(Looper.getMainLooper())
    private var index = -1
    private var endAt = 0L
    private var pausedLeft = -1L
    private lateinit var dialog: AlertDialog

    fun show() {
        if (steps.isEmpty()) return onClose()
        dialog = MaterialAlertDialogBuilder(ctx)
            .setView(b.root)
            .setCancelable(false)
            .setNegativeButton("Arrêter") { _, _ -> stop() }
            .setNeutralButton("Pause", null)
            .setPositiveButton("Passer", null)
            .show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { togglePause() }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { next(skipped = true) }
        next(skipped = false)
    }

    private fun next(skipped: Boolean) {
        if (index >= 0) {
            val s = steps[index]
            if (!s.prep) {
                if (!skipped) signal()
                s.onDone()
            }
        }
        index++
        if (index >= steps.size) { stop(); return }
        pausedLeft = -1
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).text = "Pause"
        endAt = SystemClock.elapsedRealtime() + steps[index].seconds * 1000L
        b.label.text = steps[index].label
        b.next.text = steps.getOrNull(index + 1)?.let { "Ensuite : ${it.label}" } ?: "Dernière étape"
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private val tick = object : Runnable {
        override fun run() {
            val left = if (pausedLeft >= 0) pausedLeft else endAt - SystemClock.elapsedRealtime()
            val total = steps[index].seconds * 1000L
            b.time.text = Fmt.clock(((left + 999) / 1000).coerceAtLeast(0))
            b.progress.progress = (1000 * (total - left.coerceIn(0, total)) / total).toInt()
            if (left <= 0 && pausedLeft < 0) { next(skipped = false); return }
            handler.postDelayed(this, 200)
        }
    }

    private fun togglePause() {
        val btn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        if (pausedLeft >= 0) {
            endAt = SystemClock.elapsedRealtime() + pausedLeft
            pausedLeft = -1
            btn.text = "Pause"
        } else {
            pausedLeft = (endAt - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            btn.text = "Reprendre"
        }
    }

    private fun signal() {
        val p = App.instance.prefs
        if (p.restVibrate) RestTimer.vibrate(ctx, longArrayOf(0, 300))
        if (p.restSound) RestTimer.beep()
    }

    private fun stop() {
        handler.removeCallbacks(tick)
        if (dialog.isShowing) dialog.dismiss()
        onClose()
    }

    companion object {
        /** Étapes guidées d'une série chronométrée : préparation de 5 s puis maintien (de chaque côté si besoin). */
        fun stepsFor(name: String, seconds: Int, perSide: Boolean, first: Boolean, onDone: () -> Unit): List<Step> = buildList {
            add(Step(if (first) "Prêt ? $name" else "Suivant : $name", if (first) 5 else 8, prep = true))
            if (perSide) {
                add(Step("$name — côté gauche", seconds, prep = false))
                add(Step("Changez de côté", 5, prep = true))
                add(Step("$name — côté droit", seconds, onDone = onDone))
            } else add(Step(name, seconds, onDone = onDone))
        }
    }
}

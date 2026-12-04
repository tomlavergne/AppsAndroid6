package fr.horloge.ui

import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.NumberPicker
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.horloge.App
import fr.horloge.R
import fr.horloge.alarm.Timer
import fr.horloge.data.Clocks
import fr.horloge.databinding.FragmentTimerBinding
import fr.horloge.databinding.ItemLapBinding
import fr.suite.core.ui.R as UiR
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Onglet Minuteur : le minuteur, ou le chronomètre avec ses tours (bascule en haut). */
class TimerFragment : TickFragment() {
    private var _b: FragmentTimerBinding? = null
    private val b get() = _b!!
    private val store get() = App.instance.store
    private val laps = LapAdapter()
    private var lapCount = -1

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        _b = FragmentTimerBinding.inflate(inflater, container, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.mode.check(if (store.showChrono) R.id.modeChrono else R.id.modeTimer)
        b.mode.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            store.showChrono = id == R.id.modeChrono
            restart()
        }

        // Minuteur
        setup(b.pickH, 23)
        setup(b.pickM, 59)
        setup(b.pickS, 59)
        showPickers(store.timerSet)
        mapOf(b.p1 to 1, b.p3 to 3, b.p5 to 5, b.p10 to 10, b.p15 to 15, b.p30 to 30).forEach { (v, min) ->
            v.setOnClickListener { showPickers(min * 60_000L) }
        }
        b.timerStart.setOnClickListener {
            val d = (b.pickH.value * 3600L + b.pickM.value * 60L + b.pickS.value) * 1000L
            if (d == 0L) return@setOnClickListener
            store.timerSet = d
            Timer.start(requireContext(), d)
            restart()
        }
        b.timerPause.setOnClickListener {
            if (Timer.state() == Timer.State.RUNNING) Timer.pause(requireContext()) else Timer.resume(requireContext())
            restart()
        }
        b.timerReset.setOnClickListener { Timer.reset(requireContext()); showPickers(store.timerSet); restart() }
        b.timerAdd.setOnClickListener { Timer.addMinute(requireContext()); restart() }

        // Chrono
        b.laps.layoutManager = LinearLayoutManager(requireContext())
        b.laps.adapter = laps
        b.chronoGo.setOnClickListener {
            if (store.chronoStart > 0) {
                store.chronoAccumulated = chronoElapsed()
                store.chronoStart = 0
            } else {
                store.chronoStart = SystemClock.elapsedRealtime()
            }
            restart()
        }
        b.chronoSide.setOnClickListener {
            if (store.chronoStart > 0) {
                store.laps = store.laps + chronoElapsed()
            } else {
                store.chronoAccumulated = 0
                store.laps = emptyList()
            }
            restart()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    private fun setup(p: NumberPicker, max: Int) {
        p.minValue = 0
        p.maxValue = max
        p.displayedValues = Array(max + 1) { "%02d".format(it) }
        p.descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
    }

    private fun showPickers(ms: Long) {
        val s = ms / 1000
        b.pickH.value = (s / 3600).toInt().coerceIn(0, 23)
        b.pickM.value = ((s % 3600) / 60).toInt()
        b.pickS.value = (s % 60).toInt()
    }

    /** Temps du chrono (après un redémarrage du téléphone, seul le temps cumulé reste). */
    private fun chronoElapsed(): Long {
        val start = store.chronoStart
        val now = SystemClock.elapsedRealtime()
        return store.chronoAccumulated + if (start in 1..now) now - start else 0
    }

    override fun interval(): Long = when {
        store.showChrono && store.chronoStart > 0 -> 40L
        !store.showChrono && Timer.state() == Timer.State.RUNNING -> 200L
        else -> 1000L
    }

    override fun tick() {
        val b = _b ?: return
        val chrono = store.showChrono
        b.timerPane.visibility = if (chrono) View.GONE else View.VISIBLE
        b.chronoPane.visibility = if (chrono) View.VISIBLE else View.GONE
        if (chrono) tickChrono() else tickTimer()
    }

    private fun tickTimer() {
        val state = Timer.state()
        b.timerSetup.visibility = if (state == Timer.State.IDLE) View.VISIBLE else View.GONE
        b.timerRun.visibility = if (state == Timer.State.IDLE) View.GONE else View.VISIBLE
        if (state == Timer.State.IDLE) return
        val left = Timer.left()
        val total = store.timerTotal.coerceAtLeast(left).coerceAtLeast(1)
        b.timerLeft.text = Clocks.timer(left)
        b.timerProgress.max = 1000
        b.timerProgress.setProgressCompat((left * 1000 / total).toInt(), false)
        val running = state == Timer.State.RUNNING
        b.timerEnd.text = if (running) {
            "Fin à " + SimpleDateFormat("H:mm", Locale.FRANCE).format(Date(store.timerEnd))
        } else {
            "En pause"
        }
        b.timerPause.setIconResource(if (running) R.drawable.ic_pause else R.drawable.ic_play)
        b.timerPause.contentDescription = if (running) "Pause" else "Reprendre"
    }

    private fun tickChrono() {
        val running = store.chronoStart > 0
        val elapsed = chronoElapsed()
        b.chronoTime.text = Clocks.chrono(elapsed)
        b.chronoGo.setIconResource(if (running) R.drawable.ic_pause else R.drawable.ic_play)
        b.chronoGo.contentDescription = if (running) "Pause" else "Démarrer"
        b.chronoSide.setIconResource(if (running) R.drawable.ic_flag else R.drawable.ic_reset)
        b.chronoSide.contentDescription = if (running) "Tour" else "Remettre à zéro"
        b.chronoSide.isEnabled = running || elapsed > 0
        b.chronoSide.alpha = if (b.chronoSide.isEnabled) 1f else 0.4f
        val splits = store.laps
        if (splits.size != lapCount) {
            lapCount = splits.size
            laps.splits = splits
            laps.stats = Clocks.laps(splits)
            laps.notifyDataSetChanged()
        }
    }

    private inner class LapAdapter : RecyclerView.Adapter<LapAdapter.H>() {
        var splits = emptyList<Long>()
        var stats = Clocks.laps(emptyList())

        inner class H(val v: ItemLapBinding) : RecyclerView.ViewHolder(v.root)

        override fun getItemCount() = splits.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int) = H(ItemLapBinding.inflate(layoutInflater, parent, false))

        override fun onBindViewHolder(h: H, pos: Int) {
            val i = splits.size - 1 - pos // le dernier tour en haut
            val ctx = h.v.root.context
            h.v.lap.text = "Tour ${i + 1}"
            h.v.duration.text = Clocks.chrono(stats.durations[i])
            h.v.total.text = Clocks.chrono(splits[i])
            val color = when (i) {
                stats.best -> ContextCompat.getColor(ctx, UiR.color.accent_green_p)
                stats.worst -> ContextCompat.getColor(ctx, UiR.color.error)
                else -> ContextCompat.getColor(ctx, UiR.color.on_bg)
            }
            h.v.duration.setTextColor(color)
            h.v.lap.setTextColor(color)
        }
    }
}

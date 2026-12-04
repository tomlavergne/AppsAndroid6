package fr.horloge.ui

import android.os.Handler
import android.os.Looper
import androidx.fragment.app.Fragment

/** Onglet qui se rafraîchit à intervalle régulier, seulement quand il est à l'écran. */
abstract class TickFragment : Fragment() {
    private val handler = Handler(Looper.getMainLooper())
    private val loop = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, interval())
        }
    }

    /** Intervalle en ms (relu à chaque fois : le chrono accélère quand il tourne). */
    protected abstract fun interval(): Long
    protected abstract fun tick()

    /** Relance tout de suite, par exemple après un changement d'état. */
    protected fun restart() {
        handler.removeCallbacks(loop)
        if (isResumed && !isHidden) handler.post(loop)
    }

    override fun onResume() {
        super.onResume()
        restart()
    }

    override fun onPause() {
        handler.removeCallbacks(loop)
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (hidden) handler.removeCallbacks(loop) else restart()
    }
}

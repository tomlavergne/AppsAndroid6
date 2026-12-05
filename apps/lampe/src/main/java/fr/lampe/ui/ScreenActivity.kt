package fr.lampe.ui

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import fr.lampe.databinding.ActivityScreenBinding

/** Écran blanc à pleine luminosité ; toucher change de teinte (blanc, chaud, rouge pour la nuit). */
class ScreenActivity : AppCompatActivity() {
    private lateinit var b: ActivityScreenBinding
    private var tint = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityScreenBinding.inflate(layoutInflater)
        setContentView(b.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        tint = savedInstanceState?.getInt("tint") ?: 0
        show()
        b.root.setOnClickListener { tint = (tint + 1) % TINTS.size; show() }
        b.hint.animate().alpha(0f).setStartDelay(2500).setDuration(800).start()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tint", tint)
    }

    private fun show() {
        b.root.setBackgroundColor(TINTS[tint])
        window.statusBarColor = TINTS[tint]
        window.navigationBarColor = TINTS[tint]
    }

    companion object {
        /** Blanc, blanc chaud, rouge (garde la vision de nuit). */
        private val TINTS = intArrayOf(Color.WHITE, Color.rgb(255, 214, 160), Color.rgb(200, 0, 0))
    }
}

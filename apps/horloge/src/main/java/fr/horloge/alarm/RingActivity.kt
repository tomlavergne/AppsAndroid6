package fr.horloge.alarm

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import fr.horloge.App
import fr.horloge.databinding.ActivityRingBinding
import fr.suite.core.ui.Accent
import kotlinx.coroutines.launch

/** Écran de sonnerie, par-dessus l'écran verrouillé : Rappel ou Arrêter. */
class RingActivity : AppCompatActivity() {
    private lateinit var b: ActivityRingBinding

    @Suppress("DEPRECATION") // drapeaux de fenêtre : seule façon avant Android 8.1
    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(App.instance.store.accent).style, true)
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        b = ActivityRingBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.stop.setOnClickListener { RingService.command(this, RingService.ACTION_STOP); leave() }
        b.snooze.setOnClickListener {
            val timer = App.instance.ringing.value?.timer == true
            RingService.command(this, if (timer) RingService.ACTION_ADD_MINUTE else RingService.ACTION_SNOOZE)
            leave()
        }
        // Retour ne doit pas faire taire un réveil par mégarde.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {}
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                App.instance.ringing.collect { r ->
                    if (r == null) { finish(); return@collect }
                    b.title.text = r.title
                    b.text.text = r.text
                    b.text.visibility = if (r.text.isEmpty()) android.view.View.GONE else android.view.View.VISIBLE
                    b.snooze.text = if (r.timer) "+1 min" else "Rappel\n${r.snooze} min"
                }
            }
        }
    }

    private fun leave() = finish()

    companion object {
        fun intent(ctx: Context) = Intent(ctx, RingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}

package fr.seances

import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.seances.data.Routine
import fr.seances.databinding.ActivityMainBinding
import fr.seances.ui.ExercisesFragment
import fr.seances.ui.HistoryFragment
import fr.seances.ui.HomeFragment
import fr.seances.ui.SettingsFragment
import fr.seances.workout.WorkoutActivity
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Écran principal : quatre onglets (Accueil, Historique, Exercices, Réglages). */
class MainActivity : AppCompatActivity() {
    /** Onglet qui veut traiter la touche Retour lui-même. */
    interface Tab {
        fun onBack(): Boolean = false
    }

    lateinit var b: ActivityMainBinding
        private set
    private val app get() = App.instance

    private val tabs = linkedMapOf(
        R.id.nav_home to "home",
        R.id.nav_history to "history",
        R.id.nav_exercises to "exercises",
        R.id.nav_settings to "settings",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        theme.applyStyle(Accent.of(app.prefs.accent).style, true)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(s.left, s.top, s.right, maxOf(s.bottom, ime.bottom))
            WindowInsetsCompat.CONSUMED
        }
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (id, tag) -> if (fm.findFragmentByTag(tag) == null) tx.add(R.id.tabs, createTab(id), tag) }
        tx.commitNow()
        b.bottomNav.setOnItemSelectedListener { showTab(it.itemId); true }
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_home
        b.bottomNav.selectedItemId = start
        showTab(start)
        onBackPressedDispatcher.addCallback(this, back)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    private fun createTab(id: Int): Fragment = when (id) {
        R.id.nav_history -> HistoryFragment()
        R.id.nav_exercises -> ExercisesFragment()
        R.id.nav_settings -> SettingsFragment()
        else -> HomeFragment()
    }

    private fun showTab(id: Int) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (tid, tag) ->
            val f = fm.findFragmentByTag(tag) ?: return@forEach
            if (tid == id) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
    }

    fun openTab(id: Int) {
        b.bottomNav.selectedItemId = id
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val current = supportFragmentManager.findFragmentByTag(tabs[b.bottomNav.selectedItemId])
            when {
                (current as? Tab)?.onBack() == true -> {}
                b.bottomNav.selectedItemId != R.id.nav_home -> openTab(R.id.nav_home)
                else -> {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        }
    }

    // ---------------------------------------------------------------- séances

    /**
     * Démarre une séance (programme, séance libre, ou répétition d'une séance passée). S'il y en
     * a déjà une en cours, on propose de la reprendre.
     */
    fun startWorkout(routine: Routine?, repeatFrom: Long = -1) {
        lifecycleScope.launch {
            val running = withContext(Dispatchers.IO) { app.store.runningWorkout() }
            if (running != null) {
                MaterialAlertDialogBuilder(this@MainActivity)
                    .setTitle("Une séance est en cours")
                    .setMessage("« ${running.name} » n'est pas terminée.")
                    .setPositiveButton("La reprendre") { _, _ -> openWorkout(running.id) }
                    .setNegativeButton("Annuler", null)
                    .setNeutralButton("L'abandonner") { _, _ ->
                        lifecycleScope.launch {
                            withContext(Dispatchers.IO) { app.store.deleteWorkout(running.id) }
                            startWorkout(routine, repeatFrom)
                        }
                    }
                    .show()
                return@launch
            }
            val id = withContext(Dispatchers.IO) {
                if (repeatFrom > 0) app.store.repeatWorkout(repeatFrom) else app.store.startWorkout(routine)
            }
            openWorkout(id)
        }
    }

    fun openWorkout(id: Long) {
        startActivity(Intent(this, WorkoutActivity::class.java).putExtra(WorkoutActivity.EXTRA_ID, id))
    }

    fun snack(text: String) = Snackbar.make(b.root, text, Snackbar.LENGTH_LONG).setAnchorView(b.bottomNav).show()
}

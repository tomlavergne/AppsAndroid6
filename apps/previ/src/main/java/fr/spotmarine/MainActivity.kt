package fr.spotmarine

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.result.contract.ActivityResultContracts
import fr.spotmarine.alerts.Notifier
import android.os.Bundle
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.spotmarine.data.Prefs
import fr.spotmarine.databinding.ActivityMainBinding
import fr.spotmarine.ui.alerts.AlertsFragment
import fr.spotmarine.ui.map.MapFragment
import fr.spotmarine.ui.map.VectorMapFragment
import fr.spotmarine.ui.settings.SettingsFragment
import fr.spotmarine.ui.spot.SpotFragment
import fr.spotmarine.ui.spots.FavoritesSheet
import fr.spotmarine.util.Fmt
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    val vm: MainViewModel by viewModels()
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private val tabs = linkedMapOf(
        R.id.nav_map to "map", R.id.nav_spot to "spot",
        R.id.nav_alerts to "alerts",
        R.id.nav_settings to "settings",
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        // Une session restaurée peut référencer un écran supprimé depuis (ex. l'ancien onglet Prévisions) :
        // on le remplace par un fragment vide, retiré juste après.
        supportFragmentManager.fragmentFactory = object : androidx.fragment.app.FragmentFactory() {
            override fun instantiate(cl: ClassLoader, className: String): Fragment = try {
                super.instantiate(cl, className)
            } catch (e: Fragment.InstantiationException) {
                Fragment()
            }
        }
        // Couleur d'accent choisie dans les réglages, appliquée par-dessus le thème
        theme.applyStyle(fr.suite.core.ui.Accent.of(Prefs(this).accent).style, true)
        super.onCreate(savedInstanceState)
        supportFragmentManager.fragments
            .filter { it.tag != null && it.tag !in tabs.values && it !is androidx.fragment.app.DialogFragment }
            .takeIf { it.isNotEmpty() }
            ?.let { stale -> supportFragmentManager.beginTransaction().apply { stale.forEach { remove(it) } }.commitNow() }
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val s = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }

        b.spotSelector.setOnClickListener {
            if (supportFragmentManager.findFragmentByTag("fav") == null) FavoritesSheet().show(supportFragmentManager, "fav")
        }

        // Crée les onglets absents (premier lancement, ou onglet ajouté par une mise à jour)
        val tx = supportFragmentManager.beginTransaction()
        tabs.forEach { (id, tag) ->
            if (supportFragmentManager.findFragmentByTag(tag) == null) tx.add(R.id.container, create(id), tag)
        }
        tx.commitNow()
        b.bottomNav.setOnItemSelectedListener { showTab(it.itemId); true }
        val start = intent.getIntExtra(EXTRA_TAB, savedInstanceState?.getInt("tab") ?: R.id.nav_spot)
        b.bottomNav.selectedItemId = start
        showTab(start)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.spot.collect { s ->
                    b.spotName.text = s.name
                    b.spotArea.text = s.area.ifBlank { "Spot" }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val tab = intent.getIntExtra(EXTRA_TAB, 0)
        if (tab != 0) b.bottomNav.selectedItemId = tab
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    override fun onResume() {
        super.onResume()
        updateAlertBadge()
    }

    private fun create(id: Int): Fragment = when (id) {
        R.id.nav_map -> if (vm.prefs.vectorMap) VectorMapFragment() else MapFragment()
        R.id.nav_alerts -> AlertsFragment()
        R.id.nav_settings -> SettingsFragment()
        else -> SpotFragment()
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

    /** Remplace la carte par l'autre moteur (vectoriel / raster) sans toucher aux autres onglets. */
    fun swapMap(select: Boolean = true) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        fm.findFragmentByTag("map")?.let { tx.remove(it) }
        val f = create(R.id.nav_map)
        tx.add(R.id.container, f, "map")
        if (b.bottomNav.selectedItemId != R.id.nav_map) tx.hide(f)
        tx.commitNow()
        if (select) b.bottomNav.selectedItemId = R.id.nav_map
    }

    fun openTab(id: Int) { b.bottomNav.selectedItemId = id }

    fun updateAlertBadge() {
        val now = Fmt.nowSec()
        val open = vm.prefs.rules.count { it.enabled && vm.prefs.ruleStatus(it.id).let { s -> s != 0L && s > now - 6 * 3600 } }
        if (open > 0) b.bottomNav.getOrCreateBadge(R.id.nav_alerts).number = open
        else b.bottomNav.removeBadge(R.id.nav_alerts)
    }

    fun snack(text: String) = Snackbar.make(b.container, text, Snackbar.LENGTH_LONG).setAnchorView(b.bottomNav).show()

    fun ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.canNotify(this)) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun cacheAll(onDone: (() -> Unit)? = null) {
        snack("Téléchargement en cours…")
        lifecycleScope.launch {
            val ok = vm.repo.cacheAll(vm.prefs.favorites, vm.prefs.model)
            snack("$ok/${vm.prefs.favorites.size} spots en cache (${Fmt.bytes(vm.repo.cacheBytes())})")
            onDone?.invoke()
        }
    }

    companion object {
        const val EXTRA_TAB = "tab"
    }
}

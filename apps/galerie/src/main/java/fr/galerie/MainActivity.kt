package fr.galerie

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import fr.galerie.databinding.ActivityMainBinding
import fr.galerie.ui.AlbumsFragment
import fr.galerie.ui.BaseActivity
import fr.galerie.ui.GridFragment

/** Écran principal : Photos et Albums. */
class MainActivity : BaseActivity() {
    private lateinit var b: ActivityMainBinding
    private var asked = false

    private val tabs = linkedMapOf(R.id.nav_photos to "photos", R.id.nav_albums to "albums")

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        checkAccess()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        fitSystemBars(b.root)
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        if (fm.findFragmentByTag("photos") == null) tx.add(R.id.tabs, GridFragment.create(GridFragment.ALL, "Photos", false), "photos")
        if (fm.findFragmentByTag("albums") == null) tx.add(R.id.tabs, AlbumsFragment(), "albums")
        tx.commitNow()
        b.bottomNav.setOnItemSelectedListener { showTab(it.itemId); true }
        b.bottomNav.setOnItemReselectedListener { }
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_photos
        b.bottomNav.selectedItemId = start
        showTab(start)
        b.gateButton.setOnClickListener { askOrOpenSettings() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (b.bottomNav.selectedItemId != R.id.nav_photos) {
                    b.bottomNav.selectedItemId = R.id.nav_photos
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        checkAccess()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    override fun snackAnchor(): View = b.bottomNav

    private fun showTab(id: Int) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (tid, tag) ->
            val f = fm.findFragmentByTag(tag) ?: return@forEach
            if (tid == id) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
    }

    /** Écran d'accueil tant que l'accès aux photos manque ; sinon chargement de la bibliothèque. */
    private fun checkAccess() {
        val ok = App.canRead(this)
        b.gate.visibility = if (ok) View.GONE else View.VISIBLE
        if (ok && app.library.value == null) app.reload()
        if (!App.canWrite(this) && !asked) {
            asked = true
            permissions.launch(App.permissions)
        }
    }

    private fun askOrOpenSettings() {
        // Refus définitif : Android ne montre plus la question, il faut passer par les réglages.
        if (asked && App.permissions.none { shouldShowRequestPermissionRationale(it) }) {
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        } else {
            asked = true
            permissions.launch(App.permissions)
        }
    }
}

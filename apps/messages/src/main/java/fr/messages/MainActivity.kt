package fr.messages

import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.google.android.material.snackbar.Snackbar
import fr.messages.data.DefaultApp
import fr.messages.databinding.ActivityMainBinding
import fr.messages.ui.ConversationsFragment
import fr.messages.ui.ScheduledFragment
import fr.messages.ui.SettingsFragment
import fr.suite.core.ui.Accent

/** Écran principal : trois onglets (Conversations, Programmés, Réglages) ; les archives sont dans Conversations. */
class MainActivity : AppCompatActivity() {
    /** Onglet qui veut traiter la touche Retour lui-même. */
    interface Tab {
        fun onBack(): Boolean = false
    }

    lateinit var b: ActivityMainBinding
        private set
    private val app get() = App.instance
    /** Autorisations déjà demandées depuis l'ouverture : on ne harcèle pas après un refus. */
    private var asked = false

    private val tabs = linkedMapOf(
        R.id.nav_conversations to "conversations",
        R.id.nav_scheduled to "scheduled",
        R.id.nav_settings to "settings",
    )

    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { checkAccess() }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        app.contacts.clear()
        app.touch()
        checkAccess()
    }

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
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_conversations
        b.bottomNav.selectedItemId = start
        showTab(start)
        b.gateButton.setOnClickListener { requestDefault() }
        onBackPressedDispatcher.addCallback(this, back)
    }

    override fun onResume() {
        super.onResume()
        checkAccess()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    /** Écran d'accueil tant que l'app n'est pas l'app SMS par défaut, puis demande des autorisations. */
    private fun checkAccess() {
        val isDefault = DefaultApp.isDefault(this)
        b.gate.visibility = if (isDefault) View.GONE else View.VISIBLE
        if (!isDefault) return
        val missing = DefaultApp.missing(this)
        if (missing.isNotEmpty() && !asked) {
            asked = true
            permissions.launch(missing.toTypedArray())
        }
    }

    fun requestDefault() {
        runCatching { role.launch(DefaultApp.requestIntent(this)) }.onFailure { snack("Impossible d'ouvrir le choix de l'app SMS") }
    }

    private fun createTab(id: Int): Fragment = when (id) {
        R.id.nav_scheduled -> ScheduledFragment()
        R.id.nav_settings -> SettingsFragment()
        else -> ConversationsFragment()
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
                b.bottomNav.selectedItemId != R.id.nav_conversations -> openTab(R.id.nav_conversations)
                else -> {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        }
    }

    fun snack(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
        val s = Snackbar.make(b.root, text, Snackbar.LENGTH_LONG).setAnchorView(b.bottomNav)
        if (action != null && onAction != null) s.setAction(action) { onAction() }
        s.show()
    }
}

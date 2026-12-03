package fr.telephone

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.CallLog
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.google.android.material.snackbar.Snackbar
import fr.telephone.call.Dialer
import fr.telephone.data.CallLogRepo
import fr.telephone.data.DefaultApp
import fr.telephone.databinding.ActivityMainBinding
import fr.telephone.notif.Notifier
import fr.telephone.ui.ContactsFragment
import fr.telephone.ui.DialpadSheet
import fr.telephone.ui.RecentsFragment
import fr.telephone.ui.SettingsFragment
import fr.suite.core.ui.Accent
import kotlinx.coroutines.launch

/** Écran principal : Récents, Contacts, Réglages, et le clavier en bouton flottant. */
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
        R.id.nav_recents to "recents",
        R.id.nav_contacts to "contacts",
        R.id.nav_settings to "settings",
    )

    private val role = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { checkAccess() }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        app.contacts.clear()
        app.observe()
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
            v.setPadding(s.left, s.top, s.right, s.bottom)
            WindowInsetsCompat.CONSUMED
        }
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (id, tag) -> if (fm.findFragmentByTag(tag) == null) tx.add(R.id.tabs, createTab(id), tag) }
        tx.commitNow()
        b.bottomNav.setOnItemSelectedListener { showTab(it.itemId); true }
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_recents
        b.bottomNav.selectedItemId = start
        showTab(start)
        b.gateButton.setOnClickListener { requestDefault() }
        b.dialpadFab.setOnClickListener { openDialpad() }
        onBackPressedDispatcher.addCallback(this, back)
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        app.observe()
        checkAccess()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", b.bottomNav.selectedItemId)
    }

    /** DIAL, tel:, journal d'appels, boutons des notifications. */
    private fun handle(intent: Intent) {
        when {
            intent.getStringExtra(EXTRA_SMS) != null -> {
                val number = intent.getStringExtra(EXTRA_SMS)!!
                intent.removeExtra(EXTRA_SMS)
                missedSeen()
                if (!Dialer.sms(this, number)) snack("Aucune app de messages")
            }
            intent.getBooleanExtra(EXTRA_MISSED, false) -> {
                intent.removeExtra(EXTRA_MISSED)
                openTab(R.id.nav_recents)
                (supportFragmentManager.findFragmentByTag("recents") as? RecentsFragment)?.showMissed()
            }
            intent.action == Intent.ACTION_VIEW && intent.type == CallLog.Calls.CONTENT_TYPE -> openTab(R.id.nav_recents)
            intent.action == Intent.ACTION_DIAL || intent.action == Intent.ACTION_VIEW || intent.action == Intent.ACTION_CALL_BUTTON -> {
                val number = intent.data?.takeIf { it.scheme == "tel" }?.schemeSpecificPart.orEmpty()
                intent.action = Intent.ACTION_MAIN
                openDialpad(number)
            }
        }
    }

    /** Appels manqués vus : plus de notification ni de pastille. */
    fun missedSeen() {
        Notifier.cancelMissed(this)
        Dialer.cancelMissedNotification(this)
        val ctx = applicationContext
        app.scope.launch { CallLogRepo.markMissedSeen(ctx) }
    }

    /** Écran d'accueil tant que l'app n'est pas le composeur par défaut, puis demande des autorisations. */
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
        runCatching { role.launch(DefaultApp.requestIntent(this)) }.onFailure { snack("Impossible d'ouvrir le choix de l'app de téléphone") }
    }

    fun call(number: String) {
        if (number.isBlank()) return
        if (!Dialer.call(this, number)) snack("Impossible d'appeler : autorisation « Téléphone » manquante")
    }

    fun openDialpad(number: String = "") {
        if (supportFragmentManager.findFragmentByTag("dialpad") != null) return
        DialpadSheet.newInstance(number).show(supportFragmentManager, "dialpad")
    }

    private fun createTab(id: Int): Fragment = when (id) {
        R.id.nav_contacts -> ContactsFragment()
        R.id.nav_settings -> SettingsFragment()
        else -> RecentsFragment()
    }

    private fun showTab(id: Int) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (tid, tag) ->
            val f = fm.findFragmentByTag(tag) ?: return@forEach
            if (tid == id) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
        if (id == R.id.nav_settings) b.dialpadFab.hide() else b.dialpadFab.show()
    }

    fun openTab(id: Int) {
        b.bottomNav.selectedItemId = id
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val current = supportFragmentManager.findFragmentByTag(tabs[b.bottomNav.selectedItemId])
            when {
                (current as? Tab)?.onBack() == true -> {}
                b.bottomNav.selectedItemId != R.id.nav_recents -> openTab(R.id.nav_recents)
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

    companion object {
        const val EXTRA_MISSED = "missed"
        const val EXTRA_SMS = "sms"

        fun missedIntent(ctx: Context): Intent = Intent(ctx, MainActivity::class.java)
            .putExtra(EXTRA_MISSED, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        fun smsIntent(ctx: Context, number: String): Intent = Intent(ctx, MainActivity::class.java)
            .putExtra(EXTRA_SMS, number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

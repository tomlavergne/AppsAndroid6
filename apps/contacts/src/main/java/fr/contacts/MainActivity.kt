package fr.contacts

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.contacts.data.AccountRef
import fr.contacts.data.Accounts
import fr.contacts.data.Repo
import fr.contacts.data.VCard
import fr.contacts.databinding.ActivityMainBinding
import fr.contacts.notif.BirthdayReminder
import fr.contacts.ui.ContactsFragment
import fr.contacts.ui.EditActivity
import fr.contacts.ui.GroupsFragment
import fr.contacts.ui.SettingsFragment
import fr.suite.core.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Écran principal : Contacts, Groupes, Réglages. */
class MainActivity : AppCompatActivity() {
    /** Onglet qui veut traiter la touche Retour lui-même. */
    interface Tab {
        fun onBack(): Boolean = false
    }

    lateinit var b: ActivityMainBinding
        private set
    private val app get() = App.instance
    private var asked = false

    private val tabs = linkedMapOf(
        R.id.nav_contacts to "contacts",
        R.id.nav_groups to "groups",
        R.id.nav_settings to "settings",
    )

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        app.observe()
        app.touch()
        checkAccess()
        lifecycleScope.launch(Dispatchers.IO) { runCatching { BirthdayReminder.schedule(applicationContext) } }
    }

    private val importFrom = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importVcf(it) } }

    private val exportTo = registerForActivityResult(ActivityResultContracts.CreateDocument("text/x-vcard")) { uri ->
        uri ?: return@registerForActivityResult
        val ctx = applicationContext
        snack("Export en cours…")
        app.scope.launch {
            val r = runCatching {
                val ids = Repo.list(ctx, false, false).map { it.id }
                val cards = Repo.export(ctx, ids)
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(VCard.write(cards).toByteArray()) }
                cards.size
            }
            withContext(Dispatchers.Main) { snack(r.fold({ "$it contacts exportés" }, { "Échec de l'export" })) }
        }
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
        val start = savedInstanceState?.getInt("tab") ?: R.id.nav_contacts
        b.bottomNav.selectedItemId = start
        showTab(start)
        b.gateButton.setOnClickListener { askOrOpenSettings() }
        b.fab.setOnClickListener {
            when (b.bottomNav.selectedItemId) {
                R.id.nav_groups -> (supportFragmentManager.findFragmentByTag("groups") as? GroupsFragment)?.create()
                else -> startActivity(Intent(this, EditActivity::class.java))
            }
        }
        onBackPressedDispatcher.addCallback(this, back)
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /** Fichier .vcf ouvert depuis une autre app : import. */
    private fun handle(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW && intent.data != null) {
            val uri = intent.data!!
            intent.action = Intent.ACTION_MAIN
            if (hasContacts()) importVcf(uri) else snack("Autorise d'abord l'accès aux contacts")
        }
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

    private fun hasContacts() = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        .all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private val wanted: Array<String> = buildList {
        add(Manifest.permission.READ_CONTACTS); add(Manifest.permission.WRITE_CONTACTS); add(Manifest.permission.GET_ACCOUNTS)
        add(Manifest.permission.READ_CALL_LOG); add(Manifest.permission.CALL_PHONE)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    /** Écran d'accueil tant que l'accès aux contacts manque ; demande les autres autorisations une fois. */
    private fun checkAccess() {
        b.gate.visibility = if (hasContacts()) View.GONE else View.VISIBLE
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty() && !asked) {
            asked = true
            permissions.launch(missing.toTypedArray())
        }
    }

    private fun askOrOpenSettings() {
        // Refus définitif : Android ne montre plus la question, il faut passer par les réglages.
        if (!shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) && asked) {
            runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        } else {
            asked = true
            permissions.launch(wanted)
        }
    }

    // --- Import et export ---

    fun pickImport() {
        runCatching { importFrom.launch(arrayOf("text/x-vcard", "text/vcard", "text/directory", "application/octet-stream", "text/plain")) }
            .onFailure { snack("Aucun gestionnaire de fichiers") }
    }

    fun pickExport() {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())
        runCatching { exportTo.launch("contacts-$date.vcf") }.onFailure { snack("Aucun gestionnaire de fichiers") }
    }

    private fun importVcf(uri: Uri) {
        val ctx = applicationContext
        lifecycleScope.launch {
            val (cards, accounts) = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openInputStream(uri)!!.use { VCard.read(String(it.readBytes(), Charsets.UTF_8)) } }.getOrNull() to
                    Accounts.writable(ctx)
            }
            if (cards.isNullOrEmpty()) { snack("Aucun contact lisible dans ce fichier"); return@launch }
            val default = accounts.firstOrNull { it.key == app.prefs.defaultAccount } ?: accounts.first()
            val label = if (cards.size == 1) "1 contact" else "${cards.size} contacts"
            fun run(account: AccountRef) {
                snack("Import de $label…")
                app.scope.launch {
                    val r = runCatching { Repo.import(ctx, cards, account) }
                    withContext(Dispatchers.Main) { snack(r.fold({ "$it contacts importés dans ${account.label()}" }, { "Échec de l'import" })) }
                }
            }
            val dlg = MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle("Importer $label ?")
                .setNegativeButton("Annuler", null)
            if (accounts.size > 1) {
                var chosen = accounts.indexOf(default)
                dlg.setSingleChoiceItems(accounts.map { it.label() }.toTypedArray(), chosen) { _, i -> chosen = i }
                    .setPositiveButton("Importer") { _, _ -> run(accounts[chosen]) }
            } else {
                dlg.setMessage("Ils seront ajoutés à ${default.label()}. Les contacts déjà présents ne sont pas remplacés : utilise « Doublons » ensuite si besoin.")
                    .setPositiveButton("Importer") { _, _ -> run(default) }
            }
            dlg.show()
        }
    }

    // --- Onglets ---

    private fun createTab(id: Int): Fragment = when (id) {
        R.id.nav_groups -> GroupsFragment()
        R.id.nav_settings -> SettingsFragment()
        else -> ContactsFragment()
    }

    private fun showTab(id: Int) {
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        tabs.forEach { (tid, tag) ->
            val f = fm.findFragmentByTag(tag) ?: return@forEach
            if (tid == id) tx.show(f) else tx.hide(f)
        }
        tx.commitAllowingStateLoss()
        when (id) {
            R.id.nav_settings -> b.fab.hide()
            R.id.nav_groups -> { b.fab.text = "Nouveau groupe"; b.fab.setIconResource(R.drawable.ic_add); b.fab.show() }
            else -> { b.fab.text = "Nouveau"; b.fab.setIconResource(R.drawable.ic_person_add); b.fab.show() }
        }
    }

    fun openTab(id: Int) {
        b.bottomNav.selectedItemId = id
    }

    /** Le bouton flottant s'efface pendant une sélection. */
    fun fabVisible(on: Boolean) {
        if (on && b.bottomNav.selectedItemId != R.id.nav_settings) b.fab.show() else b.fab.hide()
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val current = supportFragmentManager.findFragmentByTag(tabs[b.bottomNav.selectedItemId])
            when {
                (current as? Tab)?.onBack() == true -> {}
                b.bottomNav.selectedItemId != R.id.nav_contacts -> openTab(R.id.nav_contacts)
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

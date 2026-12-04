package fr.auth.ui

import android.app.KeyguardManager
import android.app.ProgressDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupMenu
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import fr.auth.App
import fr.auth.data.Account
import fr.auth.data.Backup
import fr.auth.data.Crypto
import fr.auth.data.OtpUri
import fr.auth.databinding.ActivityMainBinding
import fr.auth.vault.Vault
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Les comptes et leurs codes ; ouverture du coffre ; ajout, sauvegarde, import, transfert. */
class MainActivity : AppCompatActivity() {
    private lateinit var b: ActivityMainBinding
    private val prefs get() = App.instance.prefs
    private val main = Handler(Looper.getMainLooper())
    private val adapter = AccountAdapter(::copy, ::accountMenu)

    /** Demande de code du téléphone lancée automatiquement (une fois par retour dans l'app). */
    private var authAsked = false
    private var waitingAuth = false

    /** Comptes arrivés (lien, scan, import) pendant que le coffre était fermé. */
    private var pending: Pair<List<Account>, String>? = null

    /** Sauvegarde en attente du choix du fichier : comptes et mot de passe. */
    private var backupJob: Pair<List<Account>, String>? = null

    private val confirm = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        waitingAuth = false
        refresh()
    }
    private val scan = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringExtra(ScanActivity.EXTRA_TEXT)?.let { scanned(it) }
    }
    private val image = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) readImage(uri)
    }
    private val manual = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringExtra(AddActivity.EXTRA_TITLE)?.let { snack("$it ajouté") }
    }
    private val createBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val job = backupJob
        backupJob = null
        if (uri != null && job != null) writeBackup(uri, job.first, job.second)
    }
    private val openImport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) readImport(uri)
    }

    private val ticker = object : Runnable {
        override fun run() {
            adapter.tick()
            main.postDelayed(this, 1000 - System.currentTimeMillis() % 1000 + 5)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Screen.prepare(this)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        Screen.insets(b.root)
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        b.list.itemAnimator = null
        b.add.setOnClickListener { addMenu() }
        b.menu.setOnClickListener { mainMenu(it) }
        b.backupNow.setOnClickListener { askBackupPassword() }
        b.search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = show()
        })
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Lien otpauth ouvert depuis le navigateur ou une autre app. */
    private fun handle(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action != Intent.ACTION_VIEW) return
        scanned(data.toString())
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onPause() {
        super.onPause()
        main.removeCallbacks(ticker)
    }

    override fun onStop() {
        super.onStop()
        if (!waitingAuth) authAsked = false
    }

    // ------------------------------------------------------------------ coffre

    private fun refresh() {
        main.removeCallbacks(ticker)
        when (Vault.open(this)) {
            Vault.State.UNLOCKED -> unlocked()
            Vault.State.NO_LOCK -> lockPanel(
                "Pour protéger tes codes, Authentificateur se sert du verrouillage du téléphone.\n\n" +
                    "Règle d'abord un code, un schéma ou une empreinte.",
                "Régler le verrouillage", { openSecuritySettings() },
            )
            Vault.State.NEEDS_AUTH -> {
                lockPanel("Tes codes sont verrouillés.", "Déverrouiller", { askAuth() })
                if (!authAsked) askAuth()
            }
            Vault.State.INVALIDATED -> lockPanel(
                "Tes codes enregistrés ne sont plus lisibles : le verrouillage du téléphone a été retiré ou changé.\n\n" +
                    "Pour les retrouver, repars de zéro puis importe ta dernière sauvegarde.",
                "Réessayer", { refresh() },
                "Repartir de zéro" to { confirmReset() },
            )
        }
    }

    private fun lockPanel(text: String, action: String, onAction: () -> Unit, secondary: Pair<String, () -> Unit>? = null) {
        b.lockPanel.visibility = View.VISIBLE
        b.add.hide()
        b.menu.visibility = View.INVISIBLE
        b.search.visibility = View.GONE
        b.backupCard.visibility = View.GONE
        adapter.submit(emptyList())
        b.lockText.text = text
        b.lockAction.text = action
        b.lockAction.setOnClickListener { onAction() }
        b.lockSecondary.visibility = if (secondary == null) View.GONE else View.VISIBLE
        secondary?.let { (label, f) -> b.lockSecondary.text = label; b.lockSecondary.setOnClickListener { f() } }
    }

    private fun askAuth() {
        val km = getSystemService(KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val i = km?.createConfirmDeviceCredentialIntent("Authentificateur", "Confirme le verrouillage du téléphone pour voir tes codes.")
        if (i == null) { refresh(); return }
        authAsked = true
        waitingAuth = true
        confirm.launch(i)
    }

    private fun openSecuritySettings() {
        try {
            startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun confirmReset() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Repartir de zéro ?")
            .setMessage("Les codes enregistrés sur ce téléphone seront effacés pour de bon. Tu pourras ensuite importer une sauvegarde.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Effacer") { _, _ -> Vault.reset(this); refresh() }
            .show()
    }

    private fun unlocked() {
        b.lockPanel.visibility = View.GONE
        b.add.show()
        b.menu.visibility = View.VISIBLE
        pending?.let { (list, source) -> pending = null; addAll(list, source) }
        show()
        main.post(ticker)
    }

    // ------------------------------------------------------------------ liste

    private fun show() {
        if (!Vault.unlocked) return
        val all = Vault.accounts.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, Account::title).thenBy(String.CASE_INSENSITIVE_ORDER, Account::name))
        b.search.visibility = if (all.size >= SEARCH_FROM) View.VISIBLE else View.GONE
        val q = if (all.size >= SEARCH_FROM) fold(b.search.text.toString()) else ""
        val shown = if (q.isEmpty()) all else all.filter { fold(it.issuer + " " + it.name).contains(q) }
        adapter.submit(shown)
        b.empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        b.empty.text = if (all.isEmpty()) "Aucun compte pour l'instant.\n\nTouche + et scanne le QR code affiché par le site où tu actives la double authentification."
        else "Aucun compte ne correspond."
        b.backupCard.visibility = if (all.isNotEmpty() && prefs.needsBackup) View.VISIBLE else View.GONE
    }

    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").trim()

    private fun copy(a: Account) {
        App.instance.copy(fr.auth.data.Otp.code(a, System.currentTimeMillis()))
        snack("Code de ${a.title} copié")
    }

    private fun snack(text: String) = Snackbar.make(b.root, text, Snackbar.LENGTH_SHORT).setAnchorView(b.add.takeIf { it.isShown }).show()

    private fun alert(text: String?) {
        MaterialAlertDialogBuilder(this).setMessage(text ?: "Une erreur est survenue.").setPositiveButton("OK", null).show()
    }

    private fun accountMenu(a: Account, anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Renommer")
        m.menu.add(0, 2, 1, "Montrer le QR code")
        m.menu.add(0, 3, 2, "Supprimer")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> rename(a)
                2 -> startActivity(Intent(this, TransferActivity::class.java).putExtra(TransferActivity.EXTRA_ID, a.id))
                3 -> delete(a)
            }
            true
        }
        m.show()
    }

    private fun field(hint: String, value: String, type: Int): Pair<TextInputLayout, TextInputEditText> {
        val box = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle)
        val edit = TextInputEditText(box.context)
        edit.setText(value)
        edit.inputType = type
        edit.maxLines = 1
        box.hint = hint
        box.addView(edit)
        return box to edit
    }

    private fun form(vararg boxes: View): LinearLayout {
        val pad = (20 * resources.displayMetrics.density).toInt()
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            boxes.forEachIndexed { i, v ->
                addView(v, LinearLayout.LayoutParams(-1, -2).apply { if (i > 0) topMargin = pad / 2 })
            }
        }
    }

    private fun rename(a: Account) {
        val (ib, issuer) = field("Service", a.issuer, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        val (nb, name) = field("Compte", a.name, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        MaterialAlertDialogBuilder(this)
            .setTitle("Renommer")
            .setView(form(ib, nb))
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Enregistrer") { _, _ ->
                if (!Vault.unlocked) return@setPositiveButton
                val n = a.copy(issuer = issuer.text.toString().trim(), name = name.text.toString().trim())
                Vault.replace(this, Vault.accounts.map { if (it.id == a.id) n else it })
                prefs.lastChange = System.currentTimeMillis()
                show()
            }
            .show()
    }

    private fun delete(a: Account) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Supprimer ${a.title} ?")
            .setMessage("Sans ce code, tu ne pourras peut-être plus te connecter à ce compte. Désactive d'abord la double authentification sur le site, ou garde le compte dans une autre app.")
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Supprimer") { _, _ ->
                if (!Vault.unlocked) return@setPositiveButton
                Vault.replace(this, Vault.accounts.filter { it.id != a.id })
                show()
                snack("${a.title} supprimé")
            }
            .show()
    }

    // ------------------------------------------------------------------ ajout

    private fun addMenu() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Ajouter un compte")
            .setItems(arrayOf("Scanner un QR code", "QR code dans une image", "Saisir la clé", "Importer depuis une autre app")) { _, i ->
                when (i) {
                    0 -> scan.launch(Intent(this, ScanActivity::class.java))
                    1 -> image.launch("image/*")
                    2 -> manual.launch(Intent(this, AddActivity::class.java))
                    3 -> importHelp()
                }
            }
            .show()
    }

    private fun scanned(text: String) {
        try {
            addAll(OtpUri.parse(text, System.currentTimeMillis()), "")
        } catch (e: OtpUri.Invalid) {
            alert(e.message)
        }
    }

    private fun readImage(uri: Uri) {
        thread {
            val text = runCatching { Qr.fromImage(contentResolver, uri) }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (text == null) alert("Aucun QR code trouvé dans cette image. Essaie une capture où le QR code est bien net et entier.")
                else scanned(text)
            }
        }
    }

    /** Ajoute des comptes sans doublon (ou les garde pour après le déverrouillage). */
    private fun addAll(list: List<Account>, source: String) {
        if (!Vault.unlocked) {
            pending = list to source
            refresh()
            return
        }
        val (merged, added) = Backup.merge(Vault.accounts, list)
        if (added > 0) {
            Vault.replace(this, merged)
            prefs.lastChange = System.currentTimeMillis()
        }
        show()
        val from = if (source.isNotEmpty()) " depuis $source" else ""
        snack(
            when {
                list.isEmpty() -> "Aucun compte utilisable$from"
                added == 0 -> if (list.size == 1) "${list[0].title} est déjà dans la liste" else "Ces comptes sont déjà dans la liste"
                list.size == 1 -> "${list[0].title} ajouté"
                else -> "$added compte${if (added > 1) "s" else ""} ajouté${if (added > 1) "s" else ""}$from" +
                    (if (added < list.size) " (${list.size - added} déjà présent${if (list.size - added > 1) "s" else ""})" else "")
            },
        )
    }

    private fun importHelp() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Importer depuis une autre app")
            .setMessage(
                "• Google Authenticator : menu ⋮ › Transférer des comptes › Exporter, puis scanne ses QR codes avec ce téléphone.\n\n" +
                    "• Aegis : Réglages › Import et export › Exporter (chiffré ou non), puis choisis le fichier.\n\n" +
                    "• 2FAS : Réglages › Sauvegarde › Exporter vers un fichier, puis choisis le fichier.\n\n" +
                    "• Autres apps : un fichier texte de liens otpauth:// fonctionne aussi.",
            )
            .setNegativeButton("Annuler", null)
            .setNeutralButton("Scanner") { _, _ -> scan.launch(Intent(this, ScanActivity::class.java)) }
            .setPositiveButton("Choisir le fichier") { _, _ -> openImport.launch(arrayOf("*/*")) }
            .show()
    }

    private fun readImport(uri: Uri) {
        thread {
            val text = runCatching {
                contentResolver.openInputStream(uri)?.use { s ->
                    val bytes = s.readBytes()
                    if (bytes.size > MAX_FILE) null else bytes.toString(Charsets.UTF_8)
                }
            }.getOrNull()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (text == null) alert("Fichier illisible ou trop gros.") else importText(text, null)
            }
        }
    }

    /** Lit un fichier d'import ; demande le mot de passe s'il est chiffré. Le calcul tourne en arrière-plan. */
    private fun importText(text: String, password: String?) {
        val wait = if (password != null) busy("Déchiffrement…") else null
        thread {
            val r = runCatching { Backup.read(text, password, System.currentTimeMillis()) }
            runOnUiThread {
                wait?.dismiss()
                if (isDestroyed) return@runOnUiThread
                r.onSuccess { res ->
                    when (res) {
                        is Backup.Result.Ok -> addAll(res.accounts, res.source)
                        is Backup.Result.Locked -> askPassword("Fichier ${res.source} chiffré", null) { importText(text, it) }
                    }
                }.onFailure { e ->
                    when (e) {
                        is Crypto.BadPassword -> askPassword("Fichier chiffré", "Mot de passe incorrect") { importText(text, it) }
                        is Backup.Unknown -> alert(e.message)
                        else -> alert("Ce fichier est abîmé ou dans un format inconnu.")
                    }
                }
            }
        }
    }

    private fun askPassword(title: String, err: String?, then: (String) -> Unit) {
        val (box, edit) = field("Mot de passe", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        box.endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        box.error = err
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(form(box))
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Ouvrir") { _, _ -> then(edit.text.toString()) }
            .show()
    }

    @Suppress("DEPRECATION")
    private fun busy(text: String) = ProgressDialog(this).apply {
        setMessage(text)
        setCancelable(false)
        isIndeterminate = true
        show()
    }

    // ------------------------------------------------------------------ menu, sauvegarde, transfert

    private fun mainMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 1, 0, "Sauvegarder…")
        m.menu.add(0, 2, 1, "Importer un fichier…")
        m.menu.add(0, 3, 2, "Transférer vers un autre téléphone…")
        m.menu.add(0, 4, 3, "À propos")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> askBackupPassword()
                2 -> importHelp()
                3 -> transfer()
                4 -> about()
            }
            true
        }
        m.show()
    }

    private fun askBackupPassword() {
        if (!Vault.unlocked) return
        if (Vault.accounts.isEmpty()) { snack("Aucun compte à sauvegarder"); return }
        val pwType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val (b1, p1) = field("Mot de passe", "", pwType)
        val (b2, p2) = field("Encore une fois", "", pwType)
        b1.endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
        b1.helperText = "$MIN_PASSWORD caractères au moins. Sans lui, la sauvegarde est inutilisable : note-le."
        val d = MaterialAlertDialogBuilder(this)
            .setTitle("Sauvegarde chiffrée")
            .setView(form(b1, b2))
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Choisir où l'enregistrer", null)
            .show()
        d.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val pw = p1.text.toString()
            b1.error = null
            b2.error = null
            when {
                pw.length < MIN_PASSWORD -> b1.error = "$MIN_PASSWORD caractères au moins"
                pw != p2.text.toString() -> b2.error = "Les deux mots de passe sont différents"
                !Vault.unlocked -> d.dismiss()
                else -> {
                    d.dismiss()
                    backupJob = Vault.accounts to pw
                    val day = SimpleDateFormat("yyyy-MM-dd", Locale.FRANCE).format(Date())
                    try {
                        createBackup.launch("authentificateur-$day.json")
                    } catch (_: ActivityNotFoundException) {
                        backupJob = null
                        alert("Aucune app ne permet de choisir où enregistrer le fichier.")
                    }
                }
            }
        }
    }

    private fun writeBackup(uri: Uri, accounts: List<Account>, password: String) {
        val wait = busy("Chiffrement de la sauvegarde…")
        thread {
            val r = runCatching {
                val json = Backup.export(accounts, password)
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray(Charsets.UTF_8)) } ?: throw java.io.IOException()
            }
            runOnUiThread {
                wait.dismiss()
                if (isDestroyed) return@runOnUiThread
                if (r.isSuccess) {
                    prefs.lastBackup = System.currentTimeMillis()
                    show()
                    snack("Sauvegarde enregistrée (${accounts.size} compte${if (accounts.size > 1) "s" else ""})")
                } else {
                    alert("La sauvegarde n'a pas pu être écrite.")
                }
            }
        }
    }

    private fun transfer() {
        if (!Vault.unlocked) return
        if (Vault.accounts.isEmpty()) { snack("Aucun compte à transférer"); return }
        MaterialAlertDialogBuilder(this)
            .setTitle("Transférer vers un autre téléphone")
            .setMessage(
                "Des QR codes vont s'afficher : scanne-les avec l'autre téléphone (Authentificateur, Google Authenticator, Aegis…).\n\n" +
                    "Ils contiennent tes clés : ne les montre à personne d'autre et n'en fais pas de photo.",
            )
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Afficher") { _, _ -> startActivity(Intent(this, TransferActivity::class.java)) }
            .show()
    }

    private fun about() {
        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull().orEmpty()
        MaterialAlertDialogBuilder(this)
            .setTitle("Authentificateur $version")
            .setMessage(
                "Codes de double authentification (TOTP et Steam), sans compte ni Internet.\n\n" +
                    "Les clés sont chiffrées sur le téléphone et ne s'ouvrent qu'après son déverrouillage. " +
                    "Si tu retires le verrouillage du téléphone, Android efface la clé de chiffrement : garde une sauvegarde à jour.\n\n" +
                    "Lecture des QR codes : ZXing (licence Apache 2.0).",
            )
            .setPositiveButton("OK", null)
            .show()
    }

    companion object {
        private const val SEARCH_FROM = 6
        private const val MIN_PASSWORD = 8
        private const val MAX_FILE = 5 * 1024 * 1024
    }
}

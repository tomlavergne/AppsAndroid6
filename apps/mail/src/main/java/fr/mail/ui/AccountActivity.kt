package fr.mail.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.mail.App
import fr.mail.data.Account
import fr.mail.data.AuthKind
import fr.mail.data.Secrets
import fr.mail.databinding.ActivityAccountBinding
import fr.mail.mime.Text
import fr.mail.net.Autoconfig
import fr.mail.net.Imap
import fr.mail.net.Login
import fr.mail.net.MailException
import fr.mail.net.OAuth
import fr.mail.net.Provider
import fr.mail.net.Security
import fr.mail.net.Servers
import fr.mail.net.Smtp
import fr.mail.net.Tokens
import fr.mail.sync.Session
import fr.mail.sync.Sync
import fr.mail.sync.Work
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Ajout d'un compte (adresse + mot de passe, serveurs trouvés seuls ; ou connexion Google / Microsoft)
 * et modification d'un compte existant.
 */
class AccountActivity : AppCompatActivity() {
    private lateinit var b: ActivityAccountBinding
    private val app get() = App.instance
    private val db get() = app.db
    private var editing: Account? = null
    private var imapSec = Security.SSL
    private var smtpSec = Security.SSL
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        Ui.accent(this)
        super.onCreate(savedInstanceState)
        b = ActivityAccountBinding.inflate(layoutInflater)
        setContentView(b.root)
        Ui.insets(b.root)
        b.back.setOnClickListener { finish() }
        b.manualToggle.setOnClickListener { b.manual.visibility = if (b.manual.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
        b.imapSec.setOnClickListener { imapSec = flip(imapSec, b.imapPort.text.toString(), true); showSec() }
        b.smtpSec.setOnClickListener { smtpSec = flip(smtpSec, b.smtpPort.text.toString(), false); showSec() }
        b.go.setOnClickListener { if (editing == null) add() else save() }
        b.google.setOnClickListener { oauth(Provider.GOOGLE) }
        b.microsoft.setOnClickListener { oauth(Provider.MICROSOFT) }
        b.delete.setOnClickListener { delete() }
        b.email.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { hints() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) {}
        })
        showSec()
        val id = intent.getLongExtra("account", 0)
        if (id > 0) lifecycleScope.launch {
            val a = withContext(Dispatchers.IO) { db.account(id) } ?: run { finish(); return@launch }
            editing = a
            fill(a)
        } else hints()
        handleRedirect(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleRedirect(intent)
    }

    /** SSL ↔ STARTTLS, en changeant le port usuel s'il n'a pas été modifié. */
    private fun flip(s: Security, port: String, imap: Boolean): Security {
        val next = if (s == Security.SSL) Security.STARTTLS else Security.SSL
        val usual = if (imap) mapOf(Security.SSL to "993", Security.STARTTLS to "143") else mapOf(Security.SSL to "465", Security.STARTTLS to "587")
        if (port.isBlank() || port == usual[s]) (if (imap) b.imapPort else b.smtpPort).setText(usual[next])
        return next
    }

    private fun showSec() {
        b.imapSec.text = if (imapSec == Security.SSL) "SSL/TLS" else "STARTTLS"
        b.smtpSec.text = if (smtpSec == Security.SSL) "SSL/TLS" else "STARTTLS"
    }

    private fun fill(a: Account) {
        b.title.text = "Compte"
        b.intro.text = a.email
        b.email.setText(a.email)
        b.emailBox.visibility = View.GONE
        b.name.setText(a.name)
        b.go.text = "Enregistrer"
        b.delete.visibility = View.VISIBLE
        if (a.auth == AuthKind.PASSWORD) b.passwordBox.hint = "Nouveau mot de passe (vide : inchangé)"
        else b.passwordBox.visibility = View.GONE
        servers(a.servers)
        hints()
    }

    private fun servers(s: Servers) {
        b.user.setText(s.user)
        b.imapHost.setText(s.imapHost); b.imapPort.setText("${s.imapPort}"); imapSec = s.imapSec
        b.smtpHost.setText(s.smtpHost); b.smtpPort.setText("${s.smtpPort}"); smtpSec = s.smtpSec
        showSec()
    }

    private fun email() = (editing?.email ?: b.email.text.toString()).trim()

    /** Conseils et boutons selon le fournisseur (Gmail, Outlook). */
    private fun hints() {
        val email = email()
        val known = Autoconfig.known(email)
        val provider = known?.provider ?: editing?.servers?.provider ?: Provider.NONE
        val google = Session.oauth(Provider.GOOGLE) != null && provider == Provider.GOOGLE
        val ms = Session.oauth(Provider.MICROSOFT) != null && provider == Provider.MICROSOFT
        val isOAuth = editing?.auth == AuthKind.GOOGLE || editing?.auth == AuthKind.MICROSOFT
        b.google.visibility = if (google && (editing == null || editing?.auth == AuthKind.GOOGLE)) View.VISIBLE else View.GONE
        b.microsoft.visibility = if (ms && (editing == null || editing?.auth == AuthKind.MICROSOFT)) View.VISIBLE else View.GONE
        if (isOAuth) { b.google.text = "Se reconnecter avec Google"; b.microsoft.text = "Se reconnecter avec Microsoft" }
        val hint = when {
            isOAuth -> null
            provider == Provider.GOOGLE && !google -> "Gmail : utilise un mot de passe d'application (validation en deux étapes activée, puis https://myaccount.google.com/apppasswords), pas ton mot de passe habituel."
            provider == Provider.GOOGLE -> "Ou bien un mot de passe d'application Gmail dans le champ ci-dessus."
            provider == Provider.MICROSOFT && !ms -> "Outlook et Hotmail refusent les mots de passe pour les apps de messagerie : la connexion Microsoft n'est pas encore activée dans cette version."
            Text.domain(email) in setOf("yahoo.com", "yahoo.fr", "aol.com", "icloud.com", "me.com", "mac.com") -> "Ce fournisseur demande un mot de passe d'application, à créer dans les réglages de sécurité de ton compte."
            else -> null
        }
        b.hint.text = hint
        b.hint.visibility = if (hint == null) View.GONE else View.VISIBLE
        if (known != null && editing == null && b.imapHost.text.isNullOrBlank()) servers(known)
    }

    private fun status(text: String?, working: Boolean) {
        busy = working
        b.status.text = text
        b.status.visibility = if (text == null) View.GONE else View.VISIBLE
        b.progress.visibility = if (working) View.VISIBLE else View.GONE
        b.go.isEnabled = !working
        b.google.isEnabled = !working
        b.microsoft.isEnabled = !working
    }

    private fun manualServers(): Servers? {
        val ip = b.imapPort.text.toString().toIntOrNull()
        val sp = b.smtpPort.text.toString().toIntOrNull()
        val ih = b.imapHost.text.toString().trim()
        val sh = b.smtpHost.text.toString().trim()
        if (ih.isEmpty() || sh.isEmpty() || ip == null || sp == null) return null
        val provider = Autoconfig.providerOf(ih)
        return Servers(ih, ip, imapSec, sh, sp, smtpSec, b.user.text.toString().trim().ifEmpty { email() }, provider,
            editing?.servers?.savesSent ?: (provider != Provider.NONE))
    }

    /** Vérifie la réception et l'envoi ; lève une erreur lisible. */
    private suspend fun test(s: Servers, login: Login) {
        withContext(Dispatchers.Main) { status("Connexion à ${s.imapHost}…", true) }
        Imap(s.imapHost, s.imapPort, s.imapSec).use { it.login(login) }
        withContext(Dispatchers.Main) { status("Vérification de l'envoi (${s.smtpHost})…", true) }
        Smtp(s.smtpHost, s.smtpPort, s.smtpSec).use { it.login(login) }
    }

    private fun add() {
        if (busy) return
        val email = email()
        val password = b.password.text.toString()
        if (!Text.isEmail(email)) { b.emailBox.error = "Adresse incorrecte"; return }
        b.emailBox.error = null
        if (password.isEmpty()) { b.passwordBox.error = "Mot de passe nécessaire"; return }
        b.passwordBox.error = null
        val manual = b.manual.visibility == View.VISIBLE
        status("Recherche des serveurs…", true)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val candidates = if (manual) listOfNotNull(manualServers()).ifEmpty { throw MailException("Remplis les serveurs et les ports") }
                    else listOfNotNull(Autoconfig.lookup(email)) + Autoconfig.guesses(email)
                    var last: Exception? = null
                    for (s in candidates) {
                        try {
                            test(s, Login.Password(s.user, password))
                            return@runCatching s
                        } catch (e: MailException) {
                            // Identifiants refusés : inutile d'essayer d'autres serveurs.
                            if (e.auth) throw e
                            last = e
                        } catch (e: Exception) { last = e }
                    }
                    throw last ?: MailException("Serveurs introuvables")
                }
            }
            result.onSuccess { s -> create(email, s, AuthKind.PASSWORD, Secrets.encrypt(password), null) }
            result.onFailure { e ->
                status("Échec : ${Ui.error(e)}" + if (!manual) "\nVérifie le mot de passe, ou renseigne les serveurs à la main." else "", false)
                if (!manual && (e as? MailException)?.auth != true) b.manual.visibility = View.VISIBLE
            }
        }
    }

    private fun create(email: String, s: Servers, auth: AuthKind, secret: String, tokens: Tokens?) {
        status("Relève des messages…", true)
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val existing = db.accounts()
                    if (existing.any { it.email.equals(email, true) }) throw MailException("Ce compte est déjà sur le téléphone")
                    val a = Account(0, email, b.name.text.toString().trim(), s, auth, secret, existing.size)
                    val id = db.saveAccount(a)
                    tokens?.let { Session.remember(id, it) }
                    Work.schedulePeriodic()
                    db.account(id)!!
                }
            }
            r.onFailure { status(Ui.error(it), false); return@launch }
            val a = r.getOrThrow()
            // Première relève (sans attendre si elle est longue : la liste se remplit au fur et à mesure)
            app.scope.launch { runCatching { Sync.account(a) } }
            app.prefs.lastFolder = -1
            startActivity(Intent(this@AccountActivity, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        }
    }

    private fun save() {
        val a = editing ?: return
        if (busy) return
        val password = b.password.text.toString()
        val s = manualServers() ?: run { status("Remplis les serveurs et les ports", false); return }
        val changedServers = s != a.servers
        val name = b.name.text.toString().trim()
        if (password.isEmpty() && !changedServers) {
            lifecycleScope.launch(Dispatchers.IO) { db.saveAccount(a.copy(name = name)) }
            finish(); return
        }
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val login = if (a.auth == AuthKind.PASSWORD) Login.Password(s.user, password.ifEmpty { Secrets.decrypt(a.secret) })
                    else Session.login(db, a)
                    test(s, login)
                    val secret = if (a.auth == AuthKind.PASSWORD && password.isNotEmpty()) Secrets.encrypt(password) else a.secret
                    db.saveAccount(a.copy(name = name, servers = s, secret = secret))
                    Session.forget(a.id)
                }
            }
            r.onSuccess { fr.mail.sync.Notifier.clearAuth(app, a.id); Work.syncNow(); finish() }
            r.onFailure { status("Échec : ${Ui.error(it)}", false) }
        }
    }

    private fun delete() {
        val a = editing ?: return
        MaterialAlertDialogBuilder(this).setTitle("Retirer ${a.email} ?")
            .setMessage("Les messages restent sur le serveur ; seuls ceux gardés sur le téléphone, les brouillons non envoyés et la boîte d'envoi de ce compte sont effacés.")
            .setPositiveButton("Retirer") { _, _ ->
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) { db.deleteAccount(a.id); Session.forget(a.id); Work.schedulePeriodic() }
                    app.touch()
                    finish()
                }
            }.setNegativeButton("Annuler", null).show()
    }

    // ——— OAuth ———

    private fun oauth(p: Provider) {
        val email = email()
        if (!Text.isEmail(email)) { b.emailBox.error = "Saisis d'abord ton adresse"; return }
        val o = Session.oauth(p) ?: return
        val verifier = OAuth.verifier()
        val state = OAuth.state()
        getSharedPreferences("oauth", Context.MODE_PRIVATE).edit()
            .putString("verifier", verifier).putString("state", state).putString("email", email).putString("provider", p.name)
            .putString("name", b.name.text.toString()).putLong("account", editing?.id ?: 0).apply()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(o.authorize(email, verifier, state))).addCategory(Intent.CATEGORY_BROWSABLE))
            status("Connexion dans le navigateur… Reviens ici une fois connecté.", false)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Aucun navigateur pour se connecter", Toast.LENGTH_LONG).show()
        }
    }

    /** Retour du navigateur (via OAuthActivity) : code à échanger contre des jetons. */
    private fun handleRedirect(i: Intent) {
        val code = i.getStringExtra("code") ?: run {
            i.getStringExtra("error")?.let { status("Connexion annulée ou refusée ($it)", false) }
            return
        }
        i.removeExtra("code")
        val sp = getSharedPreferences("oauth", Context.MODE_PRIVATE)
        if (i.getStringExtra("state") != sp.getString("state", null)) { status("Réponse de connexion inattendue, recommence.", false); return }
        val provider = runCatching { Provider.valueOf(sp.getString("provider", "") ?: "") }.getOrNull() ?: return
        val email = sp.getString("email", "") ?: return
        val verifier = sp.getString("verifier", "") ?: return
        val accountId = sp.getLong("account", 0)
        sp.edit().clear().apply()
        if (b.name.text.isNullOrBlank()) b.name.setText(sp.getString("name", ""))
        b.email.setText(email)
        val o = Session.oauth(provider) ?: return
        status("Connexion à ${o.name()}…", true)
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val t = o.exchange(code, verifier, System.currentTimeMillis())
                    val refresh = t.refresh ?: throw MailException("${o.name()} n'a pas donné d'accès durable, recommence.")
                    val s = Autoconfig.known(email)?.takeIf { it.provider == provider } ?: defaults(provider, email)
                    test(s, Login.Token(s.user, t.access))
                    Triple(s, Secrets.encrypt(refresh), t)
                }
            }
            r.onFailure { status("Échec : ${Ui.error(it)}", false) }
            r.onSuccess { (s, secret, t) ->
                val auth = if (provider == Provider.GOOGLE) AuthKind.GOOGLE else AuthKind.MICROSOFT
                if (accountId > 0) {
                    withContext(Dispatchers.IO) {
                        db.account(accountId)?.let { a -> db.saveAccount(a.copy(secret = secret, auth = auth)); Session.remember(a.id, t) }
                    }
                    fr.mail.sync.Notifier.clearAuth(app, accountId)
                    Work.syncNow()
                    finish()
                } else create(email, s, auth, secret, t)
            }
        }
    }

    /** Domaine personnel hébergé chez Google ou Microsoft. */
    private fun defaults(p: Provider, email: String) = if (p == Provider.GOOGLE)
        Servers("imap.gmail.com", 993, Security.SSL, "smtp.gmail.com", 465, Security.SSL, email, Provider.GOOGLE, true)
    else Servers("outlook.office365.com", 993, Security.SSL, "smtp.office365.com", 587, Security.STARTTLS, email, Provider.MICROSOFT, true)

    companion object {
        fun edit(ctx: Context, id: Long) = Intent(ctx, AccountActivity::class.java).putExtra("account", id)
    }
}

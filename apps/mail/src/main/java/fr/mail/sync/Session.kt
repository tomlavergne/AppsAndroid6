package fr.mail.sync

import fr.mail.BuildConfig
import fr.mail.data.Account
import fr.mail.data.AuthKind
import fr.mail.data.Db
import fr.mail.data.Secrets
import fr.mail.net.Imap
import fr.mail.net.Login
import fr.mail.net.MailException
import fr.mail.net.OAuth
import fr.mail.net.Provider
import fr.mail.net.Smtp
import fr.mail.net.Tokens
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap

/** Connexions aux serveurs d'un compte, avec renouvellement des jetons OAuth. */
object Session {
    const val MICROSOFT_REDIRECT = "fr.mail://oauth/microsoft"
    val GOOGLE_REDIRECT get() = BuildConfig.GOOGLE_SCHEME + ":/oauth2redirect"

    /** Client OAuth du fournisseur, si son identifiant a été fourni à la compilation. */
    fun oauth(p: Provider): OAuth? = when (p) {
        Provider.GOOGLE -> BuildConfig.GOOGLE_CLIENT_ID.takeIf { it.isNotEmpty() }?.let { OAuth(p, it, GOOGLE_REDIRECT) }
        Provider.MICROSOFT -> BuildConfig.MICROSOFT_CLIENT_ID.takeIf { it.isNotEmpty() }?.let { OAuth(p, it, MICROSOFT_REDIRECT) }
        Provider.NONE -> null
    }

    fun oauth(kind: AuthKind): OAuth? = when (kind) {
        AuthKind.GOOGLE -> oauth(Provider.GOOGLE)
        AuthKind.MICROSOFT -> oauth(Provider.MICROSOFT)
        AuthKind.PASSWORD -> null
    }

    private val tokens = ConcurrentHashMap<Long, Tokens>()
    private val locks = ConcurrentHashMap<Long, Mutex>()

    /** Un seul échange à la fois par compte (relève, actions, envoi). */
    fun lock(accountId: Long): Mutex = locks.getOrPut(accountId) { Mutex() }

    /** Garde les jetons obtenus à la connexion (pas besoin de les renouveler tout de suite). */
    fun remember(accountId: Long, t: Tokens) { tokens[accountId] = t }

    fun forget(accountId: Long) { tokens.remove(accountId) }

    /** Identifiants du compte ; jeton OAuth renouvelé s'il expire dans moins de 2 minutes. */
    fun login(db: Db, a: Account): Login {
        if (a.auth == AuthKind.PASSWORD) return Login.Password(a.servers.user, Secrets.decrypt(a.secret))
        val now = System.currentTimeMillis()
        tokens[a.id]?.takeIf { it.expiresAt > now + 120_000 }?.let { return Login.Token(a.servers.user, it.access) }
        val o = oauth(a.auth) ?: throw MailException("Connexion ${if (a.auth == AuthKind.GOOGLE) "Google" else "Microsoft"} indisponible dans cette version", auth = true)
        val refresh = Secrets.decrypt(a.secret)
        if (refresh.isEmpty()) throw MailException("Reconnecte le compte ${a.email}", auth = true)
        val t = o.refresh(refresh, now)
        tokens[a.id] = t
        if (t.refresh != null && t.refresh != refresh) db.saveAccount(a.copy(secret = Secrets.encrypt(t.refresh)))
        return Login.Token(a.servers.user, t.access)
    }

    fun imap(db: Db, a: Account): Imap {
        val s = a.servers
        val imap = Imap(s.imapHost, s.imapPort, s.imapSec)
        try {
            imap.login(login(db, a))
        } catch (e: Exception) {
            runCatching { imap.close() }
            // Jeton refusé : on le jette, le prochain essai en redemandera un.
            if (e is MailException && e.auth) forget(a.id)
            throw e
        }
        return imap
    }

    fun smtp(db: Db, a: Account): Smtp {
        val s = a.servers
        val smtp = Smtp(s.smtpHost, s.smtpPort, s.smtpSec)
        try {
            smtp.login(login(db, a))
        } catch (e: Exception) {
            runCatching { smtp.close() }
            if (e is MailException && e.auth) forget(a.id)
            throw e
        }
        return smtp
    }
}

package fr.mail.net

import fr.mail.mime.Codec
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom

/** Jetons d'accès : [access] pour IMAP/SMTP (une heure environ), [refresh] pour en obtenir d'autres. */
data class Tokens(val access: String, val refresh: String?, val expiresAt: Long)

/**
 * Connexion OAuth 2 (Gmail, Outlook) sans bibliothèque : le navigateur ouvre la page du fournisseur,
 * qui renvoie vers l'app (schéma propre) avec un code ; échange code ↔ jetons protégé par PKCE.
 * Aucun secret client : l'app est un « client public ».
 */
class OAuth(
    val provider: Provider,
    private val clientId: String,
    val redirect: String,
) {
    private val authorizeUrl = if (provider == Provider.GOOGLE) "https://accounts.google.com/o/oauth2/v2/auth"
    else "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
    private val tokenUrl = if (provider == Provider.GOOGLE) "https://oauth2.googleapis.com/token"
    else "https://login.microsoftonline.com/common/oauth2/v2.0/token"
    private val scope = if (provider == Provider.GOOGLE) "https://mail.google.com/"
    else "https://outlook.office.com/IMAP.AccessAsUser.All https://outlook.office.com/SMTP.Send offline_access"

    /** Adresse de la page de connexion ; [verifier] et [state] sont à garder pour la suite. */
    fun authorize(email: String, verifier: String, state: String): String {
        val q = linkedMapOf(
            "client_id" to clientId,
            "redirect_uri" to redirect,
            "response_type" to "code",
            "scope" to scope,
            "state" to state,
            "code_challenge" to challenge(verifier),
            "code_challenge_method" to "S256",
            "login_hint" to email,
        )
        if (provider == Provider.GOOGLE) { q["access_type"] = "offline"; q["prompt"] = "consent" }
        return authorizeUrl + "?" + form(q)
    }

    fun exchange(code: String, verifier: String, now: Long): Tokens = token(
        mapOf("grant_type" to "authorization_code", "code" to code, "redirect_uri" to redirect, "code_verifier" to verifier, "client_id" to clientId),
        null, now,
    )

    fun refresh(refresh: String, now: Long): Tokens =
        token(mapOf("grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId), refresh, now)

    private fun token(params: Map<String, String>, oldRefresh: String?, now: Long): Tokens {
        val c = URL(tokenUrl).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 15_000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        try {
            c.outputStream.use { it.write(form(params).toByteArray(Charsets.UTF_8)) }
            val ok = c.responseCode in 200..299
            val body = (if (ok) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            if (!ok) throw MailException("Connexion refusée par ${name()} : " + error(body), auth = c.responseCode in 400..499)
            return parse(body, oldRefresh, now)
        } finally { c.disconnect() }
    }

    fun name() = if (provider == Provider.GOOGLE) "Google" else "Microsoft"

    companion object {
        private val rnd = SecureRandom()

        fun verifier(): String = Codec.base64Url(ByteArray(48).also { rnd.nextBytes(it) })
        fun state(): String = Codec.base64Url(ByteArray(16).also { rnd.nextBytes(it) })

        /** PKCE S256 : base64url(sha256(verifier)). */
        fun challenge(verifier: String): String =
            Codec.base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

        fun form(q: Map<String, String>) = q.entries.joinToString("&") { Codec.urlEncode(it.key) + "=" + Codec.urlEncode(it.value) }

        /** Réponse JSON du serveur de jetons ; le jeton de renouvellement est gardé s'il n'en donne pas de nouveau. */
        fun parse(json: String, oldRefresh: String?, now: Long): Tokens {
            val o = JSONObject(json)
            val access = o.optString("access_token").ifEmpty { throw MailException("Réponse sans jeton d'accès") }
            val refresh = o.optString("refresh_token").ifEmpty { oldRefresh }
            val expires = o.optLong("expires_in", 3600)
            return Tokens(access, refresh, now + expires * 1000)
        }

        fun error(json: String): String = runCatching {
            val o = JSONObject(json)
            o.optString("error_description").ifEmpty { o.optString("error") }
        }.getOrNull()?.lineSequence()?.firstOrNull()?.ifEmpty { null } ?: "erreur inconnue"
    }
}

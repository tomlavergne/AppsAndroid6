package fr.mail.net

import fr.mail.mime.Text
import java.net.HttpURLConnection
import java.net.URL

/** Connexion OAuth possible pour ce fournisseur. */
enum class Provider { NONE, GOOGLE, MICROSOFT }

/** Réglages de serveurs d'un compte. [user] : identifiant (souvent l'adresse). */
data class Servers(
    val imapHost: String, val imapPort: Int, val imapSec: Security,
    val smtpHost: String, val smtpPort: Int, val smtpSec: Security,
    val user: String,
    val provider: Provider = Provider.NONE,
    /** Le serveur range lui-même les messages envoyés (Gmail, Outlook) : pas de copie à ajouter. */
    val savesSent: Boolean = false,
)

/** Trouve les serveurs d'une adresse : fournisseurs connus, annuaire de Thunderbird, puis noms usuels. */
object Autoconfig {
    private fun s(imap: String, smtp: String, smtpPort: Int = 465, provider: Provider = Provider.NONE, savesSent: Boolean = false, local: Boolean = false) =
        { email: String ->
            Servers(imap, 993, Security.SSL, smtp, smtpPort, if (smtpPort == 465) Security.SSL else Security.STARTTLS,
                if (local) email.substringBefore('@') else email, provider, savesSent)
        }

    private val gmail = s("imap.gmail.com", "smtp.gmail.com", provider = Provider.GOOGLE, savesSent = true)
    private val outlook = s("outlook.office365.com", "smtp-mail.outlook.com", 587, Provider.MICROSOFT, savesSent = true)
    private val yahoo = s("imap.mail.yahoo.com", "smtp.mail.yahoo.com")
    private val orange = s("imap.orange.fr", "smtp.orange.fr")
    private val free = s("imap.free.fr", "smtp.free.fr")
    private val sfr = s("imap.sfr.fr", "smtp.sfr.fr")
    private val icloud = s("imap.mail.me.com", "smtp.mail.me.com", 587)
    private val gmx = s("imap.gmx.net", "mail.gmx.net")

    /** Fournisseurs courants en France, sans requête réseau. */
    val KNOWN: Map<String, (String) -> Servers> = mapOf(
        "gmail.com" to gmail, "googlemail.com" to gmail,
        "outlook.com" to outlook, "outlook.fr" to outlook, "hotmail.com" to outlook, "hotmail.fr" to outlook,
        "live.com" to outlook, "live.fr" to outlook, "msn.com" to outlook,
        "yahoo.com" to yahoo, "yahoo.fr" to yahoo, "ymail.com" to yahoo,
        "orange.fr" to orange, "wanadoo.fr" to orange,
        "free.fr" to free,
        "sfr.fr" to sfr, "neuf.fr" to sfr, "club-internet.fr" to sfr,
        "laposte.net" to s("imap.laposte.net", "smtp.laposte.net"),
        "icloud.com" to icloud, "me.com" to icloud, "mac.com" to icloud,
        "gmx.fr" to gmx, "gmx.com" to gmx, "gmx.de" to gmx, "gmx.net" to gmx,
        "aol.com" to s("imap.aol.com", "smtp.aol.com"),
        "mailo.com" to s("mail.mailo.com", "mail.mailo.com"),
        "posteo.de" to s("posteo.de", "posteo.de"), "posteo.net" to s("posteo.de", "posteo.de"),
        "disroot.org" to s("disroot.org", "disroot.org"),
        "mailfence.com" to s("imap.mailfence.com", "smtp.mailfence.com"),
    )

    fun known(email: String): Servers? = KNOWN[Text.domain(email)]?.invoke(email.trim())

    /** Fournisseur d'après les noms de serveurs (domaine personnel hébergé chez Google ou Microsoft). */
    fun providerOf(imapHost: String): Provider = when {
        imapHost.endsWith("gmail.com") || imapHost.endsWith("googlemail.com") -> Provider.GOOGLE
        imapHost.endsWith("office365.com") || imapHost.endsWith("outlook.com") -> Provider.MICROSOFT
        else -> Provider.NONE
    }

    /**
     * Fiche XML « clientConfig » (Thunderbird) → serveurs. Analyse par expressions : le format est
     * simple et la même fonction est testée sur le PC.
     */
    fun parse(xml: String, email: String): Servers? {
        fun block(tag: String, type: String): String? =
            Regex("<$tag[^>]*type=\"$type\"[^>]*>(.*?)</$tag>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
                .map { it.groupValues[1] }
                // Préférer SSL, puis STARTTLS ; jamais en clair
                .sortedBy { if (field(it, "socketType").equals("SSL", true)) 0 else 1 }
                .firstOrNull { field(it, "socketType").uppercase() in setOf("SSL", "STARTTLS") }
        val imap = block("incomingServer", "imap") ?: return null
        val smtp = block("outgoingServer", "smtp") ?: return null
        fun sec(b: String) = if (field(b, "socketType").equals("SSL", true)) Security.SSL else Security.STARTTLS
        fun user(b: String) = field(b, "username")
            .replace("%EMAILADDRESS%", email).replace("%EMAILLOCALPART%", email.substringBefore('@'))
            .replace("%EMAILDOMAIN%", Text.domain(email)).ifEmpty { email }
        val dom = Text.domain(email)
        fun host(b: String) = field(b, "hostname").replace("%EMAILDOMAIN%", dom)
        val imapHost = host(imap)
        return Servers(
            imapHost, field(imap, "port").toIntOrNull() ?: 993, sec(imap),
            host(smtp), field(smtp, "port").toIntOrNull() ?: 465, sec(smtp),
            user(imap), providerOf(imapHost), providerOf(imapHost) != Provider.NONE,
        )
    }

    private fun field(block: String, name: String) =
        Regex("<$name>\\s*([^<]*?)\\s*</$name>").find(block)?.groupValues?.get(1).orEmpty()

    /**
     * Recherche en ligne (bloquante) : configuration publiée par le domaine, puis annuaire de
     * Mozilla (seul le domaine est envoyé, jamais l'adresse complète).
     */
    fun lookup(email: String): Servers? {
        known(email)?.let { return it }
        val dom = Text.domain(email)
        val urls = listOf(
            "https://autoconfig.$dom/mail/config-v1.1.xml",
            "https://$dom/.well-known/autoconfig/mail/config-v1.1.xml",
            "https://autoconfig.thunderbird.net/v1.1/$dom",
        )
        for (u in urls) {
            val xml = runCatching { get(u) }.getOrNull() ?: continue
            parse(xml, email.trim())?.let { return it }
        }
        return null
    }

    /** Serveurs devinés (« imap.domaine », « smtp.domaine ») à essayer en dernier recours. */
    fun guesses(email: String): List<Servers> {
        val dom = Text.domain(email)
        val e = email.trim()
        return listOf(
            Servers("imap.$dom", 993, Security.SSL, "smtp.$dom", 465, Security.SSL, e),
            Servers("imap.$dom", 993, Security.SSL, "smtp.$dom", 587, Security.STARTTLS, e),
            Servers("mail.$dom", 993, Security.SSL, "mail.$dom", 465, Security.SSL, e),
            Servers("mail.$dom", 993, Security.SSL, "mail.$dom", 587, Security.STARTTLS, e),
        )
    }

    private fun get(url: String): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.instanceFollowRedirects = true
        return try {
            if (c.responseCode != 200) null else c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally { c.disconnect() }
    }
}

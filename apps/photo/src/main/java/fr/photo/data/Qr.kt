package fr.photo.data

/** Ce que contient un QR code, pour proposer la bonne action. Kotlin pur. */
sealed class QrContent {
    abstract val raw: String

    data class Url(override val raw: String, val url: String) : QrContent()
    data class Wifi(override val raw: String, val ssid: String, val password: String, val security: Security, val hidden: Boolean) : QrContent() {
        enum class Security { OPEN, WEP, WPA }
    }
    data class Phone(override val raw: String, val number: String) : QrContent()
    data class Sms(override val raw: String, val number: String, val body: String) : QrContent()
    data class Email(override val raw: String, val to: String, val subject: String, val body: String) : QrContent()
    data class Geo(override val raw: String, val lat: Double, val lon: Double, val query: String) : QrContent()
    data class Contact(override val raw: String, val name: String, val phones: List<String>, val emails: List<String>, val org: String) : QrContent()
    data class Text(override val raw: String) : QrContent()

    /** Intitulé de la fiche. */
    val title: String
        get() = when (this) {
            is Url -> "Lien"
            is Wifi -> "Réseau Wi-Fi"
            is Phone -> "Numéro de téléphone"
            is Sms -> "SMS"
            is Email -> "E-mail"
            is Geo -> "Lieu"
            is Contact -> "Contact"
            is Text -> "Texte"
        }
}

object Qr {
    fun parse(text: String): QrContent {
        val t = text.trim()
        val lower = t.lowercase()
        return when {
            lower.startsWith("wifi:") -> wifi(t) ?: QrContent.Text(t)
            lower.startsWith("http://") || lower.startsWith("https://") -> QrContent.Url(t, t)
            lower.startsWith("www.") && !t.contains(' ') -> QrContent.Url(t, "https://$t")
            lower.startsWith("tel:") -> QrContent.Phone(t, t.substring(4).trim())
            lower.startsWith("smsto:") || lower.startsWith("sms:") -> sms(t)
            lower.startsWith("mailto:") -> mailto(t)
            lower.startsWith("matmsg:") -> matmsg(t)
            lower.startsWith("geo:") -> geo(t) ?: QrContent.Text(t)
            lower.startsWith("begin:vcard") -> vcard(t)
            lower.startsWith("mecard:") -> mecard(t)
            else -> QrContent.Text(t)
        }
    }

    /**
     * Champs « CLÉ:valeur; » des formats WIFI:, MECARD: et MATMSG:, avec les échappements \; \, \: \\ \".
     * Une clé répétée (plusieurs numéros) donne plusieurs valeurs.
     */
    fun fields(body: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        var i = 0
        while (i < body.length) {
            val colon = body.indexOf(':', i)
            if (colon < 0) break
            val key = body.substring(i, colon).trim().uppercase()
            val v = StringBuilder()
            var j = colon + 1
            while (j < body.length && body[j] != ';') {
                if (body[j] == '\\' && j + 1 < body.length) { v.append(body[j + 1]); j += 2 } else { v.append(body[j]); j++ }
            }
            if (key.isNotEmpty()) out.getOrPut(key) { mutableListOf() } += v.toString()
            i = j + 1
            while (i < body.length && body[i] == ';') i++
        }
        return out
    }

    private fun Map<String, List<String>>.one(k: String) = this[k]?.firstOrNull().orEmpty()

    private fun wifi(t: String): QrContent.Wifi? {
        val f = fields(t.substring(5))
        val ssid = f.one("S").let { unquote(it) }
        if (ssid.isEmpty()) return null
        val type = f.one("T").uppercase()
        val pass = unquote(f.one("P"))
        val sec = when {
            type == "WEP" -> QrContent.Wifi.Security.WEP
            type.startsWith("WPA") || type == "SAE" -> QrContent.Wifi.Security.WPA
            type == "NOPASS" || pass.isEmpty() -> QrContent.Wifi.Security.OPEN
            else -> QrContent.Wifi.Security.WPA
        }
        return QrContent.Wifi(t, ssid, if (sec == QrContent.Wifi.Security.OPEN) "" else pass, sec, f.one("H").equals("true", true))
    }

    /** Certains générateurs entourent le nom ou le mot de passe de guillemets. */
    private fun unquote(s: String) = if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s.substring(1, s.length - 1) else s

    private fun sms(t: String): QrContent.Sms {
        val rest = t.substringAfter(':')
        val number = rest.substringBefore(':').substringBefore('?').trim()
        val body = when {
            rest.contains(':') -> rest.substringAfter(':')
            rest.contains("?body=") -> decode(rest.substringAfter("?body="))
            else -> ""
        }
        return QrContent.Sms(t, number, body)
    }

    private fun mailto(t: String): QrContent.Email {
        val rest = t.substring(7)
        val to = decode(rest.substringBefore('?'))
        val q = if (rest.contains('?')) rest.substringAfter('?') else ""
        val params = q.split('&').filter { it.contains('=') }.associate { it.substringBefore('=').lowercase() to decode(it.substringAfter('=')) }
        return QrContent.Email(t, to, params["subject"].orEmpty(), params["body"].orEmpty())
    }

    private fun matmsg(t: String): QrContent.Email {
        val f = fields(t.substring(7))
        return QrContent.Email(t, f.one("TO"), f.one("SUB"), f.one("BODY"))
    }

    private fun geo(t: String): QrContent.Geo? {
        val rest = t.substring(4)
        val coords = rest.substringBefore('?').split(',')
        val lat = coords.getOrNull(0)?.trim()?.toDoubleOrNull() ?: return null
        val lon = coords.getOrNull(1)?.trim()?.toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        val query = if (rest.contains("q=")) decode(rest.substringAfter("q=").substringBefore('&')) else ""
        return QrContent.Geo(t, lat, lon, query)
    }

    private fun mecard(t: String): QrContent.Contact {
        val f = fields(t.substring(7))
        val name = f.one("N").split(',').filter { it.isNotBlank() }.reversed().joinToString(" ").trim()
        return QrContent.Contact(t, name, f["TEL"].orEmpty(), f["EMAIL"].orEmpty(), f.one("ORG"))
    }

    /** vCard : FN (ou N), TEL, EMAIL, ORG ; lignes repliées (commençant par une espace) recollées. */
    private fun vcard(t: String): QrContent.Contact {
        val lines = t.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split('\n')
        var fn = ""
        var n = ""
        var org = ""
        val phones = mutableListOf<String>()
        val emails = mutableListOf<String>()
        for (line in lines) {
            val key = line.substringBefore(':').substringBefore(';').uppercase().trim()
            val value = line.substringAfter(':', "").trim().replace("\\,", ",").replace("\\;", ";")
            when (key) {
                "FN" -> fn = value
                "N" -> n = value.split(';').let { p -> listOf(p.getOrNull(1), p.getOrNull(0)).filterNotNull().filter { it.isNotBlank() }.joinToString(" ") }
                "TEL" -> if (value.isNotEmpty()) phones += value.removePrefix("tel:")
                "EMAIL" -> if (value.isNotEmpty()) emails += value
                "ORG" -> org = value.split(';').first()
            }
        }
        return QrContent.Contact(t, fn.ifEmpty { n }, phones, emails, org)
    }

    /** Décodage %xx (UTF-8) et « + » des paramètres d'URL. */
    fun decode(s: String): String {
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && s.substring(i + 1, i + 3).toIntOrNull(16) != null) {
                bytes.write(s.substring(i + 1, i + 3).toInt(16)); i += 3
            } else {
                val b = (if (c == '+') " " else c.toString()).toByteArray(Charsets.UTF_8)
                bytes.write(b, 0, b.size); i++
            }
        }
        return bytes.toString("UTF-8")
    }
}

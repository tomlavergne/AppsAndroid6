package fr.auth.data

import java.io.ByteArrayOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/**
 * Liens des QR codes de double authentification. Kotlin pur, testé.
 * - `otpauth://totp/Service:compte?secret=…&issuer=…&algorithm=…&digits=…&period=…` (un compte) ;
 *   Steam : `otpauth://steam/…` ou `encoder=steam` ;
 * - `otpauth-migration://offline?data=…` : export de Google Authenticator (plusieurs comptes, protobuf).
 */
object OtpUri {
    class Invalid(message: String) : Exception(message)

    fun newId(): String = UUID.randomUUID().toString()

    /** Comptes contenus dans un texte scanné ; [Invalid] avec une explication sinon. */
    fun parse(text: String, now: Long = 0): List<Account> {
        val t = text.trim()
        return when {
            t.startsWith("otpauth-migration:", ignoreCase = true) -> parseMigration(t, now)
            t.startsWith("otpauth:", ignoreCase = true) -> listOf(parseOne(t, now))
            else -> throw Invalid("Ce QR code n'est pas un code de double authentification.")
        }
    }

    private fun dec(s: String) = URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun query(q: String): Map<String, String> = q.split('&').filter { it.isNotEmpty() }.associate {
        val k = it.substringBefore('=')
        k.lowercase() to dec(it.substringAfter('=', ""))
    }

    private fun parseOne(t: String, now: Long): Account {
        val rest = t.substringAfter("://", "")
        val type = rest.substringBefore('/').lowercase()
        val label = dec(rest.substringAfter('/', "").substringBefore('?'))
        val q = query(rest.substringAfter('?', ""))
        if (type == "hotp") throw Invalid("Les codes à compteur (HOTP) ne sont pas pris en charge.")
        if (type != "totp" && type != "steam") throw Invalid("Type de code inconnu : $type.")
        val secret = Otp.base32(q["secret"].orEmpty()) ?: throw Invalid("La clé de ce QR code est illisible.")
        val labelIssuer = if (':' in label) label.substringBefore(':').trim() else ""
        val name = if (':' in label) label.substringAfter(':').trim() else label.trim()
        val issuer = q["issuer"]?.trim().takeUnless { it.isNullOrEmpty() } ?: labelIssuer
        val steam = type == "steam" || q["encoder"].equals("steam", ignoreCase = true)
        return Account(
            id = newId(), issuer = issuer, name = name, secret = secret,
            kind = if (steam) Kind.STEAM else Kind.TOTP,
            algo = Algo.of(q["algorithm"]),
            digits = if (steam) 5 else q["digits"]?.toIntOrNull()?.takeIf { it in 6..8 } ?: 6,
            period = q["period"]?.toIntOrNull()?.takeIf { it in 10..300 } ?: 30,
            created = now,
        )
    }

    /** Lien d'un compte, lisible par les autres apps (Aegis, 2FAS, Google Authenticator…). */
    fun build(a: Account): String {
        val steam = a.kind == Kind.STEAM
        val label = if (a.issuer.isNotBlank()) "${enc(a.issuer)}:${enc(a.name)}" else enc(a.name)
        val sb = StringBuilder("otpauth://").append(if (steam) "steam" else "totp").append('/').append(label)
            .append("?secret=").append(Otp.base32(a.secret))
        if (a.issuer.isNotBlank()) sb.append("&issuer=").append(enc(a.issuer))
        if (steam) sb.append("&encoder=steam")
        else {
            if (a.algo != Algo.SHA1) sb.append("&algorithm=").append(a.algo.name)
            if (a.digits != 6) sb.append("&digits=").append(a.digits)
            if (a.period != 30) sb.append("&period=").append(a.period)
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ export Google Authenticator

    private fun parseMigration(t: String, now: Long): List<Account> {
        val data = query(t.substringAfter('?', ""))["data"] ?: throw Invalid("QR code de transfert incomplet.")
        val bytes = Crypto.b64(data.replace(' ', '+')) ?: throw Invalid("QR code de transfert illisible.")
        val out = ArrayList<Account>()
        Proto(bytes).forEach { field, value ->
            if (field == 1 && value is ByteArray) migrationAccount(value, now)?.let { out += it }
        }
        if (out.isEmpty()) throw Invalid("Ce QR code de transfert ne contient aucun compte utilisable.")
        return out
    }

    private fun migrationAccount(b: ByteArray, now: Long): Account? {
        var secret: ByteArray? = null
        var name = ""
        var issuer = ""
        var algo = Algo.SHA1
        var digits = 6
        var type = 2L
        Proto(b).forEach { f, v ->
            when (f) {
                1 -> secret = v as? ByteArray
                2 -> name = (v as? ByteArray)?.toString(Charsets.UTF_8).orEmpty()
                3 -> issuer = (v as? ByteArray)?.toString(Charsets.UTF_8).orEmpty()
                4 -> algo = when (v as? Long) { 2L -> Algo.SHA256; 3L -> Algo.SHA512; else -> Algo.SHA1 }
                5 -> digits = if (v == 2L) 8 else 6
                6 -> type = (v as? Long) ?: 2L
            }
        }
        val s = secret ?: return null
        if (type == 1L) return null // HOTP : non pris en charge
        // Google met souvent « Service:compte » dans le nom.
        if (issuer.isNotEmpty() && name.startsWith("$issuer:")) name = name.removePrefix("$issuer:").trim()
        else if (issuer.isEmpty() && ':' in name) { issuer = name.substringBefore(':').trim(); name = name.substringAfter(':').trim() }
        return Account(newId(), issuer, name, s, Kind.TOTP, algo, digits, 30, now)
    }

    /**
     * QR codes de transfert au format Google Authenticator, par lots de [batch] comptes (un QR code
     * trop chargé se lit mal). Les comptes Steam n'y entrent pas : ils ont chacun leur lien [build].
     */
    fun migration(accounts: List<Account>, batch: Int = 8): List<String> {
        val list = accounts.filter { it.kind == Kind.TOTP && it.period == 30 }
        val chunks = list.chunked(batch)
        val id = (accounts.hashCode() and 0x7FFFFFFF).toLong()
        return chunks.mapIndexed { i, chunk ->
            val w = ProtoWriter()
            for (a in chunk) {
                val o = ProtoWriter()
                o.bytes(1, a.secret)
                o.bytes(2, a.name.toByteArray())
                o.bytes(3, a.issuer.toByteArray())
                o.varint(4, when (a.algo) { Algo.SHA1 -> 1; Algo.SHA256 -> 2; Algo.SHA512 -> 3 })
                o.varint(5, if (a.digits == 8) 2 else 1)
                o.varint(6, 2)
                w.bytes(1, o.toByteArray())
            }
            w.varint(2, 1); w.varint(3, chunks.size.toLong()); w.varint(4, i.toLong()); w.varint(5, id)
            "otpauth-migration://offline?data=" + enc(Crypto.b64(w.toByteArray()))
        }
    }

    /** Comptes qui ne passent pas par [migration] (Steam, période autre que 30 s). */
    fun notInMigration(accounts: List<Account>) = accounts.filter { it.kind != Kind.TOTP || it.period != 30 }

    // ------------------------------------------------------------------ protobuf minimal

    /** Lecture des champs varint (Long) et longueur (ByteArray) ; les autres types sont sautés. */
    private class Proto(private val b: ByteArray) {
        private var i = 0

        private fun varint(): Long {
            var r = 0L
            var shift = 0
            while (true) {
                if (i >= b.size) throw Invalid("QR code de transfert abîmé.")
                val c = b[i++].toInt() and 0xFF
                r = r or ((c and 0x7F).toLong() shl shift)
                if (c < 0x80) return r
                shift += 7
                if (shift > 63) throw Invalid("QR code de transfert abîmé.")
            }
        }

        fun forEach(f: (Int, Any) -> Unit) {
            while (i < b.size) {
                val key = varint()
                val field = (key ushr 3).toInt()
                when ((key and 7).toInt()) {
                    0 -> f(field, varint())
                    1 -> i += 8
                    2 -> {
                        val len = varint().toInt()
                        if (len < 0 || i + len > b.size) throw Invalid("QR code de transfert abîmé.")
                        f(field, b.copyOfRange(i, i + len)); i += len
                    }
                    5 -> i += 4
                    else -> throw Invalid("QR code de transfert abîmé.")
                }
            }
        }
    }

    private class ProtoWriter {
        private val out = ByteArrayOutputStream()
        private fun raw(v: Long) {
            var x = v
            while (x and 0x7FL.inv() != 0L) { out.write(((x and 0x7F) or 0x80).toInt()); x = x ushr 7 }
            out.write(x.toInt())
        }
        fun varint(field: Int, v: Long) { raw((field shl 3).toLong()); raw(v) }
        fun varint(field: Int, v: Int) = varint(field, v.toLong())
        fun bytes(field: Int, v: ByteArray) { raw(((field shl 3) or 2).toLong()); raw(v.size.toLong()); out.write(v) }
        fun toByteArray(): ByteArray = out.toByteArray()
    }
}

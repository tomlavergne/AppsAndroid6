package fr.mail.mime

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.random.Random

/** Une pièce jointe à envoyer : nom, type, et de quoi lire son contenu. */
class Attachment(val name: String, val type: String, val open: () -> InputStream)

/** Un message à envoyer (texte brut ; HTML facultatif pour les transferts). */
data class Outgoing(
    val from: Address,
    val to: List<Address>,
    val cc: List<Address> = emptyList(),
    val bcc: List<Address> = emptyList(),
    val subject: String,
    val text: String,
    val inReplyTo: String? = null,
    val references: List<String> = emptyList(),
    val date: Long,
    val offsetMin: Int,
    val messageId: String,
) {
    /** Toutes les adresses à donner au serveur SMTP (y compris les copies cachées). */
    val recipients get() = (to + cc + bcc).map { it.email }.distinct()
}

/** Écrit un message MIME (RFC 5322) : en-têtes encodés, texte en quoted-printable, pièces jointes en base64. */
object MimeBuilder {
    fun messageId(domain: String, rnd: Random = Random.Default): String {
        val a = Codec.base64Url(ByteArray(12).also { rnd.nextBytes(it) })
        return "$a@${domain.ifBlank { "mail" }}"
    }

    fun boundary(rnd: Random = Random.Default) = "=_" + Codec.base64Url(ByteArray(18).also { rnd.nextBytes(it) })

    fun build(m: Outgoing, attachments: List<Attachment> = emptyList(), rnd: Random = Random.Default): ByteArray {
        val out = ByteArrayOutputStream()
        write(m, attachments, out, rnd)
        return out.toByteArray()
    }

    fun write(m: Outgoing, attachments: List<Attachment>, out: OutputStream, rnd: Random = Random.Default) {
        fun line(s: String) = out.write((s + "\r\n").toByteArray(Charsets.UTF_8))
        line("Date: " + Mime.formatDate(m.date, m.offsetMin))
        line("From: " + m.from.header())
        if (m.to.isNotEmpty()) line(fold("To: " + m.to.joinToString(", ") { it.header() }))
        if (m.cc.isNotEmpty()) line(fold("Cc: " + m.cc.joinToString(", ") { it.header() }))
        line("Message-ID: <${m.messageId}>")
        m.inReplyTo?.let { line("In-Reply-To: <$it>") }
        if (m.references.isNotEmpty()) line(fold("References: " + m.references.joinToString(" ") { "<$it>" }))
        line(fold("Subject: " + Mime.encode(m.subject)))
        line("MIME-Version: 1.0")
        val text = "Content-Type: text/plain; charset=utf-8\r\nContent-Transfer-Encoding: quoted-printable\r\n\r\n" + Codec.qp(m.text) + "\r\n"
        if (attachments.isEmpty()) {
            out.write(text.toByteArray(Charsets.US_ASCII))
            return
        }
        val b = boundary(rnd)
        line("Content-Type: multipart/mixed; boundary=\"$b\"")
        line("")
        line("--$b")
        out.write(text.toByteArray(Charsets.US_ASCII))
        for (a in attachments) {
            line("--$b")
            line("Content-Type: ${a.type}; " + param("name", a.name))
            line("Content-Disposition: attachment; " + param("filename", a.name))
            line("Content-Transfer-Encoding: base64")
            line("")
            a.open().use { input -> base64Stream(input, out) }
        }
        line("--$b--")
    }

    /** Paramètre d'en-tête : tel quel s'il est en ASCII, sinon en RFC 2231 (« filename*=UTF-8''%C3%A9 »). */
    fun param(name: String, value: String): String =
        if (value.all { it.code in 32..126 && it != '"' && it != '\\' }) "$name=\"$value\""
        else "$name*=UTF-8''" + Codec.urlEncode(value)

    private fun base64Stream(input: InputStream, out: OutputStream) {
        // 57 octets = une ligne de 76 caractères
        val buf = ByteArray(57 * 64)
        val pending = ByteArrayOutputStream()
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            pending.write(buf, 0, n)
            if (pending.size() >= 57) {
                val all = pending.toByteArray()
                val whole = all.size / 57 * 57
                for (i in 0 until whole step 57) out.write((Codec.base64(all.copyOfRange(i, i + 57)) + "\r\n").toByteArray(Charsets.US_ASCII))
                pending.reset()
                pending.write(all, whole, all.size - whole)
            }
        }
        if (pending.size() > 0) out.write((Codec.base64(pending.toByteArray()) + "\r\n").toByteArray(Charsets.US_ASCII))
    }

    /** Replie un en-tête long aux virgules ou espaces (lignes de 78 caractères au plus quand c'est possible). */
    fun fold(h: String): String {
        if (h.length <= 78) return h
        val sb = StringBuilder()
        var col = 0
        for (word in h.split(' ')) {
            if (col > 0 && col + 1 + word.length > 78) { sb.append("\r\n "); col = 1 } else if (col > 0) { sb.append(' '); col++ }
            sb.append(word); col += word.length
        }
        return sb.toString()
    }
}

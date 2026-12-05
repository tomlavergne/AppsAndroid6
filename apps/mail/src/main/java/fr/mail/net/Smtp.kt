package fr.mail.net

import fr.mail.mime.Codec
import java.io.Closeable
import java.io.File

/** Client SMTP (RFC 5321) : EHLO, STARTTLS, AUTH (XOAUTH2, PLAIN, LOGIN), envoi d'un message. */
class Smtp(host: String, port: Int, security: Security) : Closeable {
    private val conn = Conn(host, port, security)
    private var ext: Set<String> = emptySet()
    private var auth: Set<String> = emptySet()

    init {
        reply(220)
        ehlo()
        if (security == Security.STARTTLS) {
            if ("STARTTLS" !in ext) throw MailException("Le serveur d'envoi ne propose pas de connexion sécurisée (STARTTLS)")
            command("STARTTLS", 220)
            conn.upgrade()
            ehlo()
        }
    }

    private fun ehlo() {
        val lines = command("EHLO [127.0.0.1]", 250)
        ext = lines.drop(1).map { it.uppercase() }.map { it.substringBefore(' ') }.toSet()
        auth = lines.drop(1).map { it.uppercase() }.filter { it.startsWith("AUTH ") || it.startsWith("AUTH=") }
            .flatMap { it.substring(5).split(' ') }.toSet()
    }

    fun login(login: Login) {
        try {
            when (login) {
                is Login.Token -> {
                    val r = send("AUTH XOAUTH2 " + login.xoauth2())
                    if (r.first == 334) { conn.writeLine(""); expect(reply(), 235) } else expect(r, 235)
                }
                is Login.Password -> if ("PLAIN" in auth || auth.isEmpty()) {
                    command("AUTH PLAIN " + login.plain(), 235)
                } else {
                    command("AUTH LOGIN", 334)
                    command(Codec.base64(login.user.toByteArray(Charsets.UTF_8)), 334)
                    command(Codec.base64(login.password.toByteArray(Charsets.UTF_8)), 235)
                }
            }
        } catch (e: MailException) {
            throw MailException("Identifiants refusés par le serveur d'envoi" + (e.message?.let { " ($it)" } ?: ""), auth = true, cause = e)
        }
    }

    /** Envoie le message [file] (MIME, lignes CRLF) de [from] à [to]. */
    fun send(from: String, to: List<String>, file: File) {
        if (to.isEmpty()) throw MailException("Aucun destinataire")
        command("MAIL FROM:<$from>", 250)
        var accepted = 0
        val refused = ArrayList<String>()
        for (r in to) {
            val (code, lines) = send("RCPT TO:<$r>")
            if (code / 100 == 2) accepted++ else refused += "$r (${lines.lastOrNull().orEmpty()})"
        }
        if (accepted == 0) { runCatching { command("RSET", 250) }; throw MailException("Destinataires refusés : " + refused.joinToString(", ")) }
        command("DATA", 354)
        // Points en début de ligne doublés (RFC 5321 §4.5.2)
        file.inputStream().buffered().use { input ->
            var atLineStart = true
            val buf = ByteArray(16 * 1024)
            val out = java.io.ByteArrayOutputStream(buf.size + 64)
            var lastTwo = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.reset()
                for (k in 0 until n) {
                    val b = buf[k]
                    if (atLineStart && b == '.'.code.toByte()) out.write('.'.code)
                    out.write(b.toInt())
                    atLineStart = b == '\n'.code.toByte()
                    lastTwo = (lastTwo shl 8 or (b.toInt() and 255)) and 0xFFFF
                }
                conn.write(out.toByteArray())
            }
            if (lastTwo != 0x0D0A) conn.write("\r\n".toByteArray())
        }
        conn.writeLine(".")
        expect(reply(), 250)
        if (refused.isNotEmpty()) throw PartialException(refused)
    }

    /** Message envoyé, mais certains destinataires refusés. */
    class PartialException(val refused: List<String>) : java.io.IOException("Refusé pour : " + refused.joinToString(", "))

    private fun command(line: String, code: Int): List<String> = expect(send(line), code)

    private fun send(line: String): Pair<Int, List<String>> { conn.writeLine(line); return reply() }

    private fun expect(r: Pair<Int, List<String>>, code: Int): List<String> {
        if (r.first != code) throw MailException(r.second.joinToString(" ").ifBlank { "Erreur ${r.first}" })
        return r.second
    }

    /** Réponse sur une ou plusieurs lignes (« 250-… » puis « 250 … »). */
    private fun reply(): Pair<Int, List<String>> {
        val lines = ArrayList<String>()
        while (true) {
            val l = conn.readLine()
            if (l.length < 3) throw MailException("Réponse inattendue du serveur d'envoi : $l")
            lines += l.drop(4)
            if (l.length == 3 || l[3] == ' ') return (l.take(3).toIntOrNull() ?: 0) to lines
        }
    }

    private fun reply(code: Int) = expect(reply(), code)

    override fun close() {
        runCatching { conn.writeLine("QUIT"); reply() }
        conn.close()
    }
}

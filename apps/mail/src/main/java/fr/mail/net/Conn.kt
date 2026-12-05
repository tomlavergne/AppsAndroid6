package fr.mail.net

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Chiffrement de la connexion : TLS dès le départ (993, 465) ou STARTTLS (143, 587). Jamais en clair. */
enum class Security { SSL, STARTTLS }

/** Erreur à montrer telle quelle (« Mot de passe refusé par le serveur »). */
class MailException(message: String, val auth: Boolean = false, cause: Throwable? = null) : IOException(message, cause)

/** Connexion texte ligne à ligne (CRLF), chiffrée, avec vérification du certificat et du nom du serveur. */
class Conn(private val host: String, port: Int, security: Security) : Closeable {
    private var socket: Socket
    private var input: InputStream
    private var output: OutputStream

    init {
        val plain = Socket()
        try {
            plain.connect(InetSocketAddress(host, port), 20_000)
        } catch (e: IOException) {
            plain.close()
            throw MailException("Impossible de joindre $host:$port", cause = e)
        }
        plain.soTimeout = 60_000
        socket = if (security == Security.SSL) tls(plain) else plain
        input = BufferedInputStream(socket.getInputStream(), 16 * 1024)
        output = socket.getOutputStream()
    }

    /** Passe la connexion en TLS (après STARTTLS). */
    fun upgrade() {
        socket = tls(socket)
        input = BufferedInputStream(socket.getInputStream(), 16 * 1024)
        output = socket.getOutputStream()
    }

    private fun tls(s: Socket): SSLSocket {
        val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(s, host, s.port, true) as SSLSocket
        // Android 6 : TLS 1.2 disponible mais pas toujours activé par défaut sur les sockets.
        ssl.enabledProtocols = ssl.supportedProtocols.filter { it == "TLSv1.2" || it == "TLSv1.3" }.toTypedArray()
            .ifEmpty { ssl.enabledProtocols }
        try {
            ssl.startHandshake()
        } catch (e: SSLException) {
            ssl.close()
            throw MailException("Connexion sécurisée impossible avec $host (certificat refusé ?)", cause = e)
        }
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ssl.session)) {
            ssl.close()
            throw MailException("Le certificat ne correspond pas à $host")
        }
        return ssl
    }

    fun write(b: ByteArray) { output.write(b) }

    fun writeLine(s: String) { output.write((s + "\r\n").toByteArray(Charsets.UTF_8)); output.flush() }

    fun flush() = output.flush()

    /** Une ligne, sans CRLF ; octets bruts. */
    fun readLineBytes(): ByteArray {
        val out = ByteArrayOutputStream(128)
        while (true) {
            val c = input.read()
            if (c < 0) { if (out.size() == 0) throw MailException("Connexion fermée par le serveur"); break }
            if (c == '\n'.code) break
            out.write(c)
        }
        val b = out.toByteArray()
        return if (b.isNotEmpty() && b.last() == '\r'.code.toByte()) b.copyOf(b.size - 1) else b
    }

    fun readLine(): String = String(readLineBytes(), Charsets.UTF_8)

    fun readBytes(n: Int, into: ByteArrayOutputStream) {
        val buf = ByteArray(16 * 1024)
        var left = n
        while (left > 0) {
            val r = input.read(buf, 0, minOf(buf.size, left))
            if (r < 0) throw MailException("Connexion fermée par le serveur")
            into.write(buf, 0, r)
            left -= r
        }
    }

    override fun close() { runCatching { socket.close() } }
}

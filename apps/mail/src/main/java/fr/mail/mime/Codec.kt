package fr.mail.mime

import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

/** Encodages du courrier : base64, quoted-printable, jeux de caractères. Kotlin pur (testé sur le PC). */
object Codec {
    private const val STD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private const val URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    fun base64(b: ByteArray, alphabet: String = STD, pad: Boolean = true): String {
        val sb = StringBuilder((b.size + 2) / 3 * 4)
        var i = 0
        while (i < b.size) {
            val n = minOf(3, b.size - i)
            val v = ((b[i].toInt() and 255) shl 16) or
                ((if (n > 1) b[i + 1].toInt() and 255 else 0) shl 8) or
                (if (n > 2) b[i + 2].toInt() and 255 else 0)
            sb.append(alphabet[v shr 18 and 63]).append(alphabet[v shr 12 and 63])
            if (n > 1) sb.append(alphabet[v shr 6 and 63]) else if (pad) sb.append('=')
            if (n > 2) sb.append(alphabet[v and 63]) else if (pad) sb.append('=')
            i += 3
        }
        return sb.toString()
    }

    fun base64Url(b: ByteArray) = base64(b, URL, pad = false)

    /** Base64 en lignes de 76 caractères (corps MIME). */
    fun base64Lines(b: ByteArray): String = base64(b).chunked(76).joinToString("\r\n")

    /** Décode le base64 (standard ou URL), en ignorant espaces, retours à la ligne et caractères parasites. */
    fun unbase64(s: CharSequence): ByteArray {
        val out = ByteArrayOutputStream(s.length * 3 / 4)
        var acc = 0
        var bits = 0
        for (c in s) {
            val v = when (c) {
                in 'A'..'Z' -> c - 'A'
                in 'a'..'z' -> c - 'a' + 26
                in '0'..'9' -> c - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                '=' -> break
                else -> continue
            }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write(acc shr bits and 255)
            }
        }
        return out.toByteArray()
    }


    private fun hex(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'A'..'F' -> c - 'A' + 10
        in 'a'..'f' -> c - 'a' + 10
        else -> -1
    }

    /** Quoted-printable ; [header] : « _ » vaut une espace (mots encodés des en-têtes). */
    fun unqp(s: CharSequence, header: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '=' && i + 2 < s.length && hex(s[i + 1]) >= 0 && hex(s[i + 2]) >= 0 -> {
                    out.write(hex(s[i + 1]) * 16 + hex(s[i + 2])); i += 3
                }
                c == '=' && i + 1 < s.length && (s[i + 1] == '\r' || s[i + 1] == '\n') -> {
                    // Fin de ligne douce
                    i += if (s[i + 1] == '\r' && i + 2 < s.length && s[i + 2] == '\n') 3 else 2
                }
                c == '=' && i + 1 >= s.length -> i++
                header && c == '_' -> { out.write(' '.code); i++ }
                c.code < 256 -> { out.write(c.code); i++ }
                else -> { val b = c.toString().toByteArray(Charsets.UTF_8); out.write(b, 0, b.size); i++ }
            }
        }
        return out.toByteArray()
    }

    /** Quoted-printable d'un texte (lignes ≤ 76 caractères, fins de ligne CRLF). */
    fun qp(text: String): String {
        val sb = StringBuilder()
        val lines = text.replace("\r\n", "\n").split('\n')
        lines.forEachIndexed { li, line ->
            var col = 0
            val bytes = line.toByteArray(Charsets.UTF_8)
            for ((bi, byte) in bytes.withIndex()) {
                val b = byte.toInt() and 255
                val last = bi == bytes.size - 1
                val enc = when {
                    b == '='.code || b > 126 || (b < 32 && b != 9) -> "=%02X".format(b)
                    (b == ' '.code || b == 9) && last -> "=%02X".format(b)
                    else -> b.toChar().toString()
                }
                if (col + enc.length > 75) { sb.append("=\r\n"); col = 0 }
                sb.append(enc)
                col += enc.length
            }
            if (li < lines.size - 1) sb.append("\r\n")
        }
        return sb.toString()
    }

    /** Jeu de caractères d'après son nom MIME ; UTF-8 si inconnu (Windows-1252 pour l'ISO-8859-1, comme les navigateurs). */
    fun charset(name: String?): Charset {
        val n = name?.trim()?.trim('"')?.lowercase().orEmpty()
        val alias = when (n) {
            "", "us-ascii", "ascii", "utf8", "unicode-1-1-utf-8" -> "UTF-8"
            "iso-8859-1", "latin1", "latin-1", "iso8859-1", "iso_8859-1" -> "windows-1252"
            "ks_c_5601-1987" -> "EUC-KR"
            "gb2312" -> "GBK"
            else -> n
        }
        return runCatching { Charset.forName(alias) }.getOrDefault(Charsets.UTF_8)
    }

    /** Texte d'octets sans jeu de caractères annoncé : UTF-8 s'il est valide, sinon Windows-1252. */
    fun guess(b: ByteArray): String {
        val dec = Charsets.UTF_8.newDecoder()
        return runCatching { dec.decode(java.nio.ByteBuffer.wrap(b)).toString() }
            .getOrElse { String(b, charset("windows-1252")) }
    }

    /** Décodage %xx (UTF-8) ; [plus] : « + » vaut une espace (formulaires). */
    fun percent(s: String, plus: Boolean = false): String {
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && hex(s[i + 1]) >= 0 && hex(s[i + 2]) >= 0) {
                out.write(hex(s[i + 1]) * 16 + hex(s[i + 2])); i += 3
            } else {
                val b = (if (plus && c == '+') " " else c.toString()).toByteArray(Charsets.UTF_8)
                out.write(b, 0, b.size); i++
            }
        }
        return out.toString("UTF-8")
    }

    /** Encodage %xx pour une URL (caractères non réservés laissés tels quels). */
    fun urlEncode(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 255
            if (c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code || c.toChar() in "-._~") sb.append(c.toChar())
            else sb.append("%%%02X".format(c))
        }
        return sb.toString()
    }

    /** Décode un corps selon son Content-Transfer-Encoding. */
    fun transfer(body: ByteArray, encoding: String?): ByteArray = when (encoding?.trim()?.lowercase()) {
        "base64" -> unbase64(String(body, Charsets.ISO_8859_1))
        "quoted-printable" -> unqp(String(body, Charsets.ISO_8859_1))
        else -> body
    }
}

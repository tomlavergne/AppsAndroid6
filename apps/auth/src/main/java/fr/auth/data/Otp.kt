package fr.auth.data

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Codes à usage unique (RFC 4226 / 6238) et clés en Base32 (RFC 4648). Kotlin pur, testé. */
object Otp {
    private const val B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private const val STEAM = "23456789BCDFGHJKMNPQRTVWXY"

    /** Décode une clé Base32 ; espaces, tirets, minuscules et « = » tolérés. Null si invalide. */
    fun base32(text: String): ByteArray? {
        val clean = text.uppercase().filter { it !in " -=\t\n" }
        if (clean.isEmpty()) return null
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in clean) {
            val v = B32.indexOf(c)
            if (v < 0) return null
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xFF)
                bits -= 8
            }
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    fun base32(bytes: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bits += 8
            while (bits >= 5) {
                sb.append(B32[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) sb.append(B32[(buffer shl (5 - bits)) and 31])
        return sb.toString()
    }

    /** Valeur tronquée de HOTP pour le compteur [counter]. */
    private fun truncated(secret: ByteArray, counter: Long, algo: Algo): Int {
        val mac = Mac.getInstance(algo.mac)
        mac.init(SecretKeySpec(secret, "RAW"))
        val msg = ByteArray(8) { i -> (counter ushr (56 - 8 * i)).toByte() }
        val h = mac.doFinal(msg)
        val o = h[h.size - 1].toInt() and 0x0F
        return ((h[o].toInt() and 0x7F) shl 24) or ((h[o + 1].toInt() and 0xFF) shl 16) or
            ((h[o + 2].toInt() and 0xFF) shl 8) or (h[o + 3].toInt() and 0xFF)
    }

    /** Code du compte à l'instant [nowMs]. */
    fun code(a: Account, nowMs: Long): String {
        val counter = (nowMs / 1000).floorDiv(a.period.toLong())
        val v = truncated(a.secret, counter, if (a.kind == Kind.STEAM) Algo.SHA1 else a.algo)
        if (a.kind == Kind.STEAM) {
            var x = v
            return buildString { repeat(5) { append(STEAM[x % STEAM.length]); x /= STEAM.length } }
        }
        var mod = 1
        repeat(a.digits) { mod *= 10 }
        return (v % mod).toString().padStart(a.digits, '0')
    }

    /** Secondes avant le prochain code. */
    fun remaining(a: Account, nowMs: Long): Int {
        val p = a.period * 1000L
        return (((p - nowMs.mod(p)) + 999) / 1000).toInt()
    }

    /** « 123 456 », « 1234 5678 » ; les codes Steam restent d'un bloc. */
    fun spaced(code: String): String = when {
        code.length == 6 -> code.substring(0, 3) + " " + code.substring(3)
        code.length == 8 -> code.substring(0, 4) + " " + code.substring(4)
        else -> code
    }
}

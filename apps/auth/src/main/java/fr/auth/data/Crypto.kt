package fr.auth.data

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Outils de chiffrement en Kotlin pur (testés), parce qu'Android 6 n'a ni PBKDF2-SHA256 ni scrypt
 * ni java.util.Base64. AES-GCM, lui, vient du système.
 */
object Crypto {
    class BadPassword : Exception("Mot de passe incorrect, ou fichier abîmé.")

    private val random = SecureRandom()

    fun randomBytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }

    // ------------------------------------------------------------------ Base64 et hexadécimal

    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun b64(bytes: ByteArray): String {
        val sb = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val n = minOf(3, bytes.size - i)
            var v = 0
            for (k in 0 until 3) v = (v shl 8) or (if (k < n) bytes[i + k].toInt() and 0xFF else 0)
            for (k in 0 until 4) sb.append(if (k <= n) B64[(v shr (18 - 6 * k)) and 63] else '=')
            i += 3
        }
        return sb.toString()
    }

    /** Base64 classique ou « URL » (- et _), espaces et « = » tolérés. Null si invalide. */
    fun b64(text: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in text) {
            val v = when (c) {
                in 'A'..'Z' -> c - 'A'
                in 'a'..'z' -> c - 'a' + 26
                in '0'..'9' -> c - '0' + 52
                '+', '-' -> 62
                '/', '_' -> 63
                '=', ' ', '\n', '\r', '\t' -> continue
                else -> return null
            }
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) { out.write((buffer shr (bits - 8)) and 0xFF); bits -= 8 }
        }
        return out.toByteArray()
    }

    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    fun hex(text: String): ByteArray? {
        if (text.length % 2 != 0) return null
        return ByteArray(text.length / 2) { i -> text.substring(2 * i, 2 * i + 2).toIntOrNull(16)?.toByte() ?: return null }
    }

    // ------------------------------------------------------------------ dérivation de clé

    fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        // SecretKeySpec refuse une clé vide ; pour HMAC, un octet nul revient au même (clé complétée de zéros).
        mac.init(SecretKeySpec(if (password.isEmpty()) ByteArray(1) else password, "RAW"))
        val out = ByteArray(length)
        var block = 1
        var pos = 0
        while (pos < length) {
            mac.update(salt)
            mac.update(byteArrayOf((block ushr 24).toByte(), (block ushr 16).toByte(), (block ushr 8).toByte(), block.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            for (k in 1 until iterations) {
                u = mac.doFinal(u)
                for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
            }
            val n = minOf(t.size, length - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n
            block++
        }
        return out
    }

    /** scrypt (RFC 7914). */
    fun scrypt(password: ByteArray, salt: ByteArray, n: Int, r: Int, p: Int, length: Int): ByteArray {
        require(n > 1 && n and (n - 1) == 0) { "N doit être une puissance de 2" }
        val blockLen = 128 * r
        val b = pbkdf2Sha256(password, salt, 1, p * blockLen)
        val xy = IntArray(64 * r)
        val v = IntArray(32 * r * n)
        for (i in 0 until p) {
            val x = IntArray(32 * r)
            for (k in 0 until 32 * r) {
                val o = i * blockLen + 4 * k
                x[k] = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
                    ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)
            }
            romix(x, r, n, v, xy)
            for (k in 0 until 32 * r) {
                val o = i * blockLen + 4 * k
                b[o] = x[k].toByte(); b[o + 1] = (x[k] ushr 8).toByte(); b[o + 2] = (x[k] ushr 16).toByte(); b[o + 3] = (x[k] ushr 24).toByte()
            }
        }
        return pbkdf2Sha256(password, b, 1, length)
    }

    private fun romix(x: IntArray, r: Int, n: Int, v: IntArray, tmp: IntArray) {
        val len = 32 * r
        for (i in 0 until n) {
            System.arraycopy(x, 0, v, i * len, len)
            blockMix(x, r, tmp)
        }
        for (i in 0 until n) {
            val j = x[(2 * r - 1) * 16] and (n - 1)
            for (k in 0 until len) x[k] = x[k] xor v[j * len + k]
            blockMix(x, r, tmp)
        }
    }

    private fun blockMix(b: IntArray, r: Int, y: IntArray) {
        val x = IntArray(16)
        System.arraycopy(b, (2 * r - 1) * 16, x, 0, 16)
        for (i in 0 until 2 * r) {
            for (k in 0 until 16) x[k] = x[k] xor b[i * 16 + k]
            salsa8(x)
            System.arraycopy(x, 0, y, i * 16, 16)
        }
        for (i in 0 until r) {
            System.arraycopy(y, (2 * i) * 16, b, i * 16, 16)
            System.arraycopy(y, (2 * i + 1) * 16, b, (r + i) * 16, 16)
        }
    }

    private fun salsa8(b: IntArray) {
        val x = b.copyOf()
        fun r(a: Int, n: Int) = (a shl n) or (a ushr (32 - n))
        repeat(4) {
            x[4] = x[4] xor r(x[0] + x[12], 7); x[8] = x[8] xor r(x[4] + x[0], 9)
            x[12] = x[12] xor r(x[8] + x[4], 13); x[0] = x[0] xor r(x[12] + x[8], 18)
            x[9] = x[9] xor r(x[5] + x[1], 7); x[13] = x[13] xor r(x[9] + x[5], 9)
            x[1] = x[1] xor r(x[13] + x[9], 13); x[5] = x[5] xor r(x[1] + x[13], 18)
            x[14] = x[14] xor r(x[10] + x[6], 7); x[2] = x[2] xor r(x[14] + x[10], 9)
            x[6] = x[6] xor r(x[2] + x[14], 13); x[10] = x[10] xor r(x[6] + x[2], 18)
            x[3] = x[3] xor r(x[15] + x[11], 7); x[7] = x[7] xor r(x[3] + x[15], 9)
            x[11] = x[11] xor r(x[7] + x[3], 13); x[15] = x[15] xor r(x[11] + x[7], 18)
            x[1] = x[1] xor r(x[0] + x[3], 7); x[2] = x[2] xor r(x[1] + x[0], 9)
            x[3] = x[3] xor r(x[2] + x[1], 13); x[0] = x[0] xor r(x[3] + x[2], 18)
            x[6] = x[6] xor r(x[5] + x[4], 7); x[7] = x[7] xor r(x[6] + x[5], 9)
            x[4] = x[4] xor r(x[7] + x[6], 13); x[5] = x[5] xor r(x[4] + x[7], 18)
            x[11] = x[11] xor r(x[10] + x[9], 7); x[8] = x[8] xor r(x[11] + x[10], 9)
            x[9] = x[9] xor r(x[8] + x[11], 13); x[10] = x[10] xor r(x[9] + x[8], 18)
            x[12] = x[12] xor r(x[15] + x[14], 7); x[13] = x[13] xor r(x[12] + x[15], 9)
            x[14] = x[14] xor r(x[13] + x[12], 13); x[15] = x[15] xor r(x[14] + x[13], 18)
        }
        for (i in 0 until 16) b[i] += x[i]
    }

    // ------------------------------------------------------------------ AES-GCM

    /** Chiffre : le résultat contient le texte chiffré suivi de l'étiquette (16 octets). */
    fun seal(key: ByteArray, nonce: ByteArray, plain: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            doFinal(plain)
        }

    /** Déchiffre [sealed] (texte chiffré + étiquette) ; [BadPassword] si la clé ou les données ne vont pas. */
    fun open(key: ByteArray, nonce: ByteArray, sealed: ByteArray): ByteArray = try {
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            doFinal(sealed)
        }
    } catch (e: java.security.GeneralSecurityException) {
        throw BadPassword()
    }
}

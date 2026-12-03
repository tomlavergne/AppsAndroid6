package fr.contacts.data

/** Base64 (photos des vCard) : java.util.Base64 n'existe qu'à partir d'Android 8. Kotlin pur. */
object B64 {
    private const val ABC = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val REV = IntArray(128) { -1 }.also { r -> ABC.forEachIndexed { i, c -> r[c.code] = i } }

    fun encode(b: ByteArray): String {
        val sb = StringBuilder((b.size + 2) / 3 * 4)
        var i = 0
        while (i < b.size) {
            val n = (b[i].toInt() and 0xFF shl 16) or
                ((if (i + 1 < b.size) b[i + 1].toInt() and 0xFF else 0) shl 8) or
                (if (i + 2 < b.size) b[i + 2].toInt() and 0xFF else 0)
            sb.append(ABC[n shr 18 and 63]).append(ABC[n shr 12 and 63])
            sb.append(if (i + 1 < b.size) ABC[n shr 6 and 63] else '=')
            sb.append(if (i + 2 < b.size) ABC[n and 63] else '=')
            i += 3
        }
        return sb.toString()
    }

    /** Ignore les espaces et retours à la ligne ; null si le texte n'est pas du base64. */
    fun decode(s: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream(s.length * 3 / 4)
        var buf = 0
        var bits = 0
        for (c in s) {
            if (c == '=') break
            if (c.isWhitespace()) continue
            val v = if (c.code < 128) REV[c.code] else -1
            if (v < 0) return null
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) { bits -= 8; out.write(buf shr bits and 0xFF) }
        }
        return out.toByteArray()
    }
}

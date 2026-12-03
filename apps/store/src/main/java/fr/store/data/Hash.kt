package fr.store.data

import java.io.File
import java.security.MessageDigest

object Hash {
    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    fun sha256(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    /** « fbc4c0… » → « FB:C4:C0:… », comme keytool et apksigner. */
    fun fingerprint(hex: String) = hex.uppercase().chunked(2).joinToString(":")

    /** Taille lisible : « 4,2 Mo ». */
    fun size(bytes: Long): String = when {
        bytes <= 0 -> ""
        bytes < 1024 * 1024 -> "${(bytes + 1023) / 1024} Ko"
        else -> String.format(java.util.Locale.FRANCE, "%.1f Mo", bytes / (1024.0 * 1024.0))
    }
}

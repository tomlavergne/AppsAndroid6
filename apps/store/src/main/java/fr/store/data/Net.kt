package fr.store.data

import fr.store.BuildConfig
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** HTTP sans bibliothèque : catalogue, APK, rapports de plantage. */
object Net {
    private fun open(url: String): HttpURLConnection {
        require(url.startsWith("https://")) { "Adresse non sécurisée : $url" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SuiteStore/${BuildConfig.VERSION_CODE}")
        }
    }

    private fun HttpURLConnection.check() {
        if (responseCode !in 200..299) throw IOException("Erreur du serveur ($responseCode)")
    }

    fun text(url: String): String {
        val c = open(url)
        c.setRequestProperty("Cache-Control", "no-cache")
        try {
            c.check()
            return c.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        } finally {
            c.disconnect()
        }
    }

    /** Télécharge [url] dans [dest] ; [progress] reçoit 0-100 (ou -1 si la taille est inconnue). */
    fun download(url: String, dest: File, expected: Long, progress: (Int) -> Unit) {
        val c = open(url)
        try {
            c.check()
            val total = c.contentLength.toLong().takeIf { it > 0 } ?: expected
            dest.parentFile?.mkdirs()
            var done = 0L
            var last = -2
            c.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        val p = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else -1
                        if (p != last) { last = p; progress(p) }
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    /** POST JSON ; renvoie le code HTTP. */
    fun postJson(url: String, body: String): Int {
        val c = open(url)
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            return c.responseCode
        } finally {
            c.disconnect()
        }
    }
}

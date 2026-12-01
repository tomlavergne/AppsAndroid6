package fr.spotmarine.net

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException

object Http {
    /** GET texte. Si la négociation TLS échoue (vieux magasin de certificats), retente en HTTP clair
     *  (Open-Meteo l'accepte ; données publiques non sensibles). */
    fun get(url: String, timeoutMs: Int = 20_000): String = try {
        fetch(url, timeoutMs)
    } catch (e: SSLException) {
        if (url.startsWith("https://")) fetch("http://" + url.removePrefix("https://"), timeoutMs) else throw e
    }

    private fun fetch(url: String, timeoutMs: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs
        c.setRequestProperty("Accept-Encoding", "gzip")
        c.setRequestProperty("User-Agent", "Previ-Android/1.0")
        try {
            val code = c.responseCode
            val raw = (if (code in 200..299) c.inputStream else c.errorStream)
                ?: throw IOException("HTTP $code")
            val stream = if ("gzip".equals(c.contentEncoding, ignoreCase = true)) GZIPInputStream(raw) else raw
            val body = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) throw IOException("HTTP $code ${body.take(160)}")
            return body
        } finally {
            c.disconnect()
        }
    }
}

package fr.navigateur.data

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/** Noms des fichiers téléchargés, tailles. Kotlin pur, testé sur JVM. */
object Files {
    private val EXT = mapOf(
        "application/pdf" to "pdf", "image/jpeg" to "jpg", "image/png" to "png", "image/gif" to "gif", "image/webp" to "webp",
        "application/zip" to "zip", "audio/mpeg" to "mp3", "video/mp4" to "mp4", "text/plain" to "txt", "text/html" to "html",
        "application/vnd.android.package-archive" to "apk", "text/calendar" to "ics", "text/vcard" to "vcf", "text/x-vcard" to "vcf",
        "application/epub+zip" to "epub", "text/csv" to "csv",
    )

    /** Nom à partir de l'en-tête Content-Disposition, sinon de l'adresse ; extension ajoutée d'après le type si besoin. */
    fun name(contentDisposition: String?, url: String, mime: String?): String {
        val fromHeader = contentDisposition?.let { header(it) }
        // Dernier élément du chemin de l'adresse (jamais le nom du site).
        val fromUrl = runCatching { URI(url).rawPath }.getOrNull().orEmpty().trimEnd('/').substringAfterLast('/')
            .let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }
            .takeIf { it.isNotEmpty() }
        var n = clean(fromHeader ?: fromUrl ?: "")
        if (n.isEmpty()) n = "telechargement"
        val ext = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)?.let { EXT[it] }
        if (ext != null && !n.contains('.')) n = "$n.$ext"
        return n
    }

    private fun header(h: String): String? {
        Regex("filename\\*\\s*=\\s*([^']*)'[^']*'([^;]+)", RegexOption.IGNORE_CASE).find(h)?.let { m ->
            val cs = m.groupValues[1].ifBlank { "UTF-8" }
            return runCatching { URLDecoder.decode(m.groupValues[2].trim().replace("+", "%2B"), cs) }.getOrNull()
        }
        Regex("filename\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE).find(h)?.let { return it.groupValues[1] }
        Regex("filename\\s*=\\s*([^;]+)", RegexOption.IGNORE_CASE).find(h)?.let { return it.groupValues[1].trim() }
        return null
    }

    /** Caractères interdits dans un nom de fichier remplacés, longueur limitée. */
    fun clean(name: String): String {
        val n = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\u0000-\\u001f:*?\"<>|]"), "_").trim().trim('.')
        if (n.length <= 120) return n
        val ext = n.substringAfterLast('.', "").takeIf { it.length in 1..8 }
        return if (ext != null) n.take(120 - ext.length - 1) + "." + ext else n.take(120)
    }

    /** « photo.jpg » → « photo (1).jpg » tant que le nom est pris. */
    fun unique(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 }
        val base = if (dot != null) name.substring(0, dot) else name
        val ext = if (dot != null) name.substring(dot) else ""
        var i = 1
        while (taken("$base ($i)$ext")) i++
        return "$base ($i)$ext"
    }

    /** « 1,5 Mo », « 820 ko », « 12 octets ». */
    fun size(bytes: Long): String = when {
        bytes < 0 -> ""
        bytes < 1024 -> "$bytes octets"
        bytes < 1024 * 1024 -> "${(bytes + 512) / 1024} ko"
        bytes < 1024L * 1024 * 1024 -> String.format(Locale.FRANCE, "%.1f Mo", bytes / 1048576.0)
        else -> String.format(Locale.FRANCE, "%.2f Go", bytes / 1073741824.0)
    }
}

package fr.lecture.reader

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import fr.lecture.epub.EpubBook
import fr.lecture.epub.Markup
import java.io.ByteArrayInputStream

/**
 * Sert le livre au WebView depuis le ZIP, sur une origine factice (https://livre.local/…).
 * Toute autre adresse est refusée : le lecteur ne va jamais sur le réseau.
 */
class BookServer(private val ctx: Context, val book: EpubBook) {

    fun urlOf(path: String) = ORIGIN + path.split('/').joinToString("/") { Uri.encode(it) }

    /** Chemin dans le ZIP d'une adresse du livre, ou null si elle est ailleurs. */
    fun pathOf(url: String): String? {
        val u = Uri.parse(url)
        if (u.host != HOST) return null
        return u.path?.removePrefix("/")
    }

    /** Chapitre [i] prêt pour le WebView : script et réglages injectés ([config] en JSON). */
    fun chapterHtml(i: Int, config: String): String {
        val src = book.chapterSource(i)
        val tokens = Markup.tokenize(src, html = true)
        book.rememberText(i, Markup.bodyText(tokens))
        val inject = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no\">" +
            "<link rel=\"stylesheet\" href=\"${ORIGIN}__lecture/reader.css\">" +
            "<script>window.LEC=${config.replace("</", "<\\/")};</script>" +
            "<script src=\"${ORIGIN}__lecture/reader.js\"></script>"
        return Markup.prepareHtml(src, tokens, inject)
    }

    /** Réponse à une requête du WebView ; null = laisser le WebView la traiter (page data: elle-même). */
    fun respond(req: WebResourceRequest): WebResourceResponse? {
        val url = req.url
        // Les WebView récents font passer ici la page chargée par loadDataWithBaseURL (data:).
        if (url.scheme == "data" || url.scheme == "about" || url.scheme == "blob") return null
        if (url.host != HOST) return error(403, "Forbidden")
        val path = url.path?.removePrefix("/") ?: return error(404, "Not Found")
        if (path.startsWith("__lecture/")) {
            val name = path.removePrefix("__lecture/")
            return runCatching {
                ok(EpubBook.guessType(name), ctx.assets.open("lecture/$name").use { it.readBytes() })
            }.getOrElse { error(404, "Not Found") }
        }
        val bytes = runCatching { book.zip.read(path) }.getOrNull() ?: return error(404, "Not Found")
        return ok(book.mediaType(path), bytes)
    }

    private fun ok(mime: String, bytes: ByteArray): WebResourceResponse {
        val text = mime.startsWith("text/") || mime.endsWith("xml")
        return WebResourceResponse(mime, if (text) "utf-8" else null, 200, "OK", HEADERS, ByteArrayInputStream(bytes))
    }

    private fun error(code: Int, reason: String) =
        WebResourceResponse("text/plain", "utf-8", code, reason, HEADERS, ByteArrayInputStream(ByteArray(0)))

    companion object {
        const val HOST = "livre.local"
        const val ORIGIN = "https://$HOST/"
        private val HEADERS = mapOf("Cache-Control" to "no-store")
    }
}

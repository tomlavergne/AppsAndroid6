package fr.navigateur.data

/** Pages d'erreur en français (chargement impossible). Kotlin pur, testé sur JVM. */
object Errors {
    // Catégories et codes de WebRequestError (GeckoView), recopiés pour rester testables sans le moteur.
    private const val CATEGORY_SECURITY = 2
    private const val CATEGORY_SAFEBROWSING = 7
    private const val ERROR_UNKNOWN_HOST = 37
    private const val ERROR_OFFLINE = 115
    private const val ERROR_CONNECTION_REFUSED = 67
    private const val ERROR_NET_TIMEOUT = 51
    private const val ERROR_REDIRECT_LOOP = 99
    private const val ERROR_UNKNOWN_PROTOCOL = 69
    private const val ERROR_MALFORMED_URI = 53

    fun message(category: Int, code: Int): Pair<String, String> = when {
        category == CATEGORY_SAFEBROWSING -> "Site dangereux" to "Ce site est signalé comme trompeur ou malveillant. Il n'a pas été ouvert."
        category == CATEGORY_SECURITY -> "Connexion non sécurisée" to "Le certificat de ce site n'est pas valable : quelqu'un pourrait intercepter ce que tu envoies."
        code == ERROR_UNKNOWN_HOST -> "Site introuvable" to "Vérifie l'adresse, ou ta connexion à Internet."
        code == ERROR_OFFLINE -> "Pas de connexion" to "Le téléphone n'est pas connecté à Internet."
        code == ERROR_CONNECTION_REFUSED -> "Connexion refusée" to "Le site ne répond pas pour le moment."
        code == ERROR_NET_TIMEOUT -> "Le site met trop de temps à répondre" to "Réessaie dans quelques instants."
        code == ERROR_REDIRECT_LOOP -> "Redirections en boucle" to "Le site renvoie sans fin vers lui-même."
        code == ERROR_UNKNOWN_PROTOCOL || code == ERROR_MALFORMED_URI -> "Adresse incorrecte" to "Cette adresse ne peut pas être ouverte."
        else -> "Page inaccessible" to "Le chargement a échoué. Réessaie plus tard."
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** Page HTML, aux couleurs sombres ou claires, avec un bouton Réessayer. */
    fun page(category: Int, code: Int, uri: String, dark: Boolean): String {
        val (title, text) = message(category, code)
        val bg = if (dark) "#121212" else "#FFFFFF"
        val fg = if (dark) "#EEEEEE" else "#1C1C1C"
        val muted = if (dark) "#9E9E9E" else "#666666"
        return """<!DOCTYPE html><html lang="fr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title>
<style>body{background:$bg;color:$fg;font-family:sans-serif;margin:0;padding:48px 24px}h1{font-size:22px;font-weight:500}
p{color:$muted;line-height:1.5}.u{word-break:break-all;font-size:13px}a{display:inline-block;margin-top:24px;padding:12px 24px;border-radius:24px;background:$fg;color:$bg;text-decoration:none}</style>
</head><body><h1>${esc(title)}</h1><p>${esc(text)}</p><p class="u">${esc(uri)}</p><a href="${esc(uri)}">Réessayer</a></body></html>"""
    }
}

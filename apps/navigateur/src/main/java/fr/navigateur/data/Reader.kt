package fr.navigateur.data

/** Page du mode lecture : l'article extrait par Readability, sans scripts. Kotlin pur, testé sur JVM. */
object Reader {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun page(title: String, byline: String, site: String, content: String, url: String, dark: Boolean): String {
        val bg = if (dark) "#121212" else "#FBF9F4"
        val fg = if (dark) "#E6E6E6" else "#222222"
        val muted = if (dark) "#9E9E9E" else "#6B6B6B"
        val meta = listOf(site, byline).filter { it.isNotBlank() }.joinToString(" · ")
        // Aucun script : la politique de sécurité de la page les interdit tous.
        return """<!DOCTYPE html><html lang="fr"><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="script-src 'none'; object-src 'none'">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(title)}</title>
<style>body{background:$bg;color:$fg;font-family:Georgia,serif;font-size:19px;line-height:1.6;margin:0;padding:24px 20px 64px;max-width:40em}
h1{font-family:sans-serif;font-size:26px;line-height:1.25;margin:0 0 8px}.m{font-family:sans-serif;color:$muted;font-size:14px;margin-bottom:24px}
img,video,figure{max-width:100%;height:auto}a{color:inherit}pre{white-space:pre-wrap}.o{font-family:sans-serif;font-size:14px;color:$muted;margin-top:40px;word-break:break-all}</style>
</head><body><h1>${esc(title)}</h1><div class="m">${esc(meta)}</div>$content<p class="o">Source : <a href="${esc(url)}">${esc(url)}</a></p></body></html>"""
    }
}

package fr.mail.mime

/** Textes du courrier : HTML vers texte, aperçus, objets de réponse, citations, liens mailto:. Kotlin pur. */
object Text {
    private val ENTITIES = mapOf(
        "nbsp" to " ", "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "eacute" to "é", "egrave" to "è",
        "ecirc" to "ê", "euml" to "ë", "agrave" to "à", "acirc" to "â", "auml" to "ä", "ccedil" to "ç", "icirc" to "î", "iuml" to "ï",
        "ocirc" to "ô", "ouml" to "ö", "ugrave" to "ù", "ucirc" to "û", "uuml" to "ü", "oelig" to "œ", "aelig" to "æ", "Eacute" to "É",
        "Egrave" to "È", "Ecirc" to "Ê", "Agrave" to "À", "Ccedil" to "Ç", "OElig" to "Œ", "laquo" to "«", "raquo" to "»", "rsquo" to "’",
        "lsquo" to "‘", "ldquo" to "“", "rdquo" to "”", "hellip" to "…", "ndash" to "–", "mdash" to "—", "euro" to "€", "copy" to "©",
        "reg" to "®", "trade" to "™", "middot" to "·", "bull" to "•", "deg" to "°", "zwnj" to "", "zwj" to "", "shy" to "",
    )

    /** Décode les entités HTML (&eacute; &#233; &#xE9;). */
    fun entities(s: String): String = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+);?").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { cp(it) } ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { cp(it) } ?: m.value
            else -> ENTITIES[e] ?: if (m.value.endsWith(";")) m.value else m.value
        }
    }

    private fun cp(c: Int) = if (c in 1..0x10FFFF && c !in 0xD800..0xDFFF) String(Character.toChars(c)) else ""

    /** HTML → texte lisible : blocs et <br> en retours à la ligne, styles et scripts retirés, liens gardés. */
    fun htmlToText(html: String): String {
        var s = html
        s = s.replace(Regex("(?is)<!--.*?-->"), "")
        s = s.replace(Regex("(?is)<(head|style|script|title)\\b.*?</\\1\\s*>"), "")
        s = s.replace(Regex("(?i)<br\\s*/?>"), "\n")
        s = s.replace(Regex("(?i)<li\\b[^>]*>"), "\n• ")
        s = s.replace(Regex("(?i)</?(p|div|tr|h[1-6]|ul|ol|table|blockquote|section|article|header|footer)\\b[^>]*>"), "\n")
        s = s.replace(Regex("(?i)</t[dh]\\s*>"), " ")
        s = s.replace(Regex("(?s)<[^>]*>"), "")
        s = entities(s)
        s = s.replace(' ', ' ')
        s = s.lines().joinToString("\n") { it.replace(Regex("[ \\t]+"), " ").trim() }
        s = s.replace(Regex("\n{3,}"), "\n\n")
        return s.trim()
    }

    /** Aperçu d'une ligne : citations et signatures retirées, espaces réduits. */
    fun preview(text: String, max: Int = 200): String {
        val lines = ArrayList<String>()
        for (raw in text.lines()) {
            val l = raw.trim()
            if (l == "--" || l == "-- ") break
            if (l.startsWith(">")) continue
            // « Le 5 déc. 2026 à 14:03, Alice a écrit : » : début de la citation
            if (Regex("^(Le |On ).{5,200}(a écrit|wrote)\\s*:?$").containsMatchIn(l)) break
            if (l.isNotEmpty()) lines += l
            if (lines.sumOf { it.length } > max) break
        }
        val s = lines.joinToString(" ").replace(Regex("\\s+"), " ").trim()
        return if (s.length > max) s.take(max).trimEnd() + "…" else s
    }

    private val PREFIX = Regex("^\\s*((re|fwd?|tr|réf|ref|aw|wg|sv|vs|antw|rif)\\s*(\\[\\d+\\]|\\(\\d+\\))?\\s*:\\s*)+", RegexOption.IGNORE_CASE)

    /** Objet sans les « Re: », « Fwd: », « TR : »… (pour regrouper et comparer). */
    fun baseSubject(s: String): String = s.replace(PREFIX, "").trim()

    fun replySubject(s: String) = if (Regex("^\\s*re\\s*:", RegexOption.IGNORE_CASE).containsMatchIn(s)) s.trim() else "Re: " + baseSubject(s)

    fun forwardSubject(s: String) = "Fwd: " + baseSubject(s)

    /** Texte cité, chaque ligne précédée de « > ». */
    fun quote(text: String): String = text.trimEnd().lines().joinToString("\n") { if (it.startsWith(">")) ">$it" else "> $it" }

    /** Destinataires et contenu d'un lien mailto: (RFC 6068). */
    data class Mailto(val to: List<String>, val cc: List<String>, val bcc: List<String>, val subject: String, val body: String)

    fun mailto(uri: String): Mailto {
        val rest = uri.trim().removePrefix("mailto:").removePrefix("MAILTO:")
        val q = rest.indexOf('?')
        val path = if (q >= 0) rest.substring(0, q) else rest
        val to = ArrayList<String>()
        val cc = ArrayList<String>()
        val bcc = ArrayList<String>()
        var subject = ""
        var body = ""
        fun addrs(v: String) = Codec.percent(v).split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        to += addrs(path)
        if (q >= 0) for (kv in rest.substring(q + 1).split('&')) {
            val k = kv.substringBefore('=').lowercase()
            val v = kv.substringAfter('=', "")
            when (k) {
                "to" -> to += addrs(v)
                "cc" -> cc += addrs(v)
                "bcc" -> bcc += addrs(v)
                "subject" -> subject = Codec.percent(v)
                "body" -> body = Codec.percent(v).replace("\r\n", "\n")
            }
        }
        return Mailto(to, cc, bcc, subject, body)
    }

    /** Adresse électronique plausible. */
    fun isEmail(s: String): Boolean = Regex("^[^\\s@<>(),;:\"]+@[^\\s@<>(),;:\"]+\\.[^\\s@<>(),;:\".]{2,}$").matches(s.trim())

    /** Domaine d'une adresse, en minuscules. */
    fun domain(email: String) = email.substringAfterLast('@').trim().lowercase()
}

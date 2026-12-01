package fr.lecture.epub

/**
 * Analyse tolérante du XML et du (X)HTML des EPUB, sans DOM : les fichiers réels contiennent
 * souvent des entités non déclarées ou des balises mal fermées, qu'un parseur XML strict refuse.
 *
 * Le texte d'un chapitre ([bodyText]) doit correspondre caractère pour caractère à celui que
 * reader.js compte dans le WebView : c'est le repère des positions, surlignages et résultats de
 * recherche. On suit donc les règles du parseur HTML qui comptent pour le texte : fins de ligne,
 * entités, contenu de script/style ignoré, saut de ligne initial d'un <pre>.
 */
object Markup {
    sealed class Token(val from: Int, val to: Int)

    /** Balise ouvrante. [name] et les clés de [attrs] sont en minuscules, préfixe compris (« dc:title »). */
    class Start(val name: String, val attrs: Map<String, String>, val selfClosing: Boolean, from: Int, to: Int) : Token(from, to) {
        val local get() = name.substringAfter(':')
        operator fun get(attr: String) = attrs[attr]
    }

    class End(val name: String, from: Int, to: Int) : Token(from, to) {
        val local get() = name.substringAfter(':')
    }

    /** Texte décodé ; [raw] pour le contenu de script/style/noscript, jamais affiché. */
    class Text(val text: String, val raw: Boolean, from: Int, to: Int) : Token(from, to)

    private val RAW = setOf("script", "style", "noscript")

    fun normalizeNewlines(s: String): String =
        if (s.indexOf('\r') < 0) s else s.replace("\r\n", "\n").replace('\r', '\n')

    /** Découpe [src] en jetons. [html] : une section CDATA est un commentaire (HTML), pas du texte (XML). */
    fun tokenize(src: String, html: Boolean = false): List<Token> {
        val out = ArrayList<Token>(src.length / 24)
        val n = src.length
        var i = 0
        var textStart = 0

        fun flushText(end: Int) {
            if (end > textStart) out += Text(decode(src.substring(textStart, end)), false, textStart, end)
        }

        while (i < n) {
            if (src[i] != '<' || i + 1 >= n) { i++; continue }
            val c = src[i + 1]
            when {
                src.startsWith("<!--", i) -> {
                    flushText(i)
                    val e = src.indexOf("-->", i + 4).let { if (it < 0) n else it + 3 }
                    i = e; textStart = e
                }
                src.startsWith("<![CDATA[", i) -> {
                    flushText(i)
                    val close = src.indexOf("]]>", i + 9)
                    val e = if (close < 0) n else close + 3
                    if (!html) out += Text(src.substring(i + 9, if (close < 0) n else close), false, i, e)
                    i = e; textStart = e
                }
                c == '!' || c == '?' -> {
                    flushText(i)
                    val e = src.indexOf('>', i).let { if (it < 0) n else it + 1 }
                    i = e; textStart = e
                }
                c == '/' -> {
                    val e = src.indexOf('>', i).let { if (it < 0) n else it + 1 }
                    val name = src.substring(i + 2, e - 1).trim().lowercase()
                    if (name.isEmpty() || !name[0].isLetter()) { i++; continue }
                    flushText(i)
                    out += End(name, i, e)
                    i = e; textStart = e
                }
                c.isLetter() -> {
                    flushText(i)
                    val tag = parseTag(src, i)
                    out += tag
                    i = tag.to; textStart = i
                    if (tag.name in RAW && !tag.selfClosing) {
                        val close = indexOfIgnoreCase(src, "</${tag.name}", i).let { if (it < 0) n else it }
                        if (close > i) out += Text(src.substring(i, close), true, i, close)
                        i = close; textStart = close
                    }
                }
                else -> i++
            }
        }
        flushText(n)
        return out
    }

    private fun parseTag(src: String, from: Int): Start {
        val n = src.length
        var i = from + 1
        while (i < n && !src[i].isWhitespace() && src[i] != '>' && src[i] != '/') i++
        val name = src.substring(from + 1, i).lowercase()
        val attrs = LinkedHashMap<String, String>()
        var selfClosing = false
        while (i < n) {
            val ch = src[i]
            when {
                ch == '>' -> { i++; break }
                ch == '/' -> { if (i + 1 < n && src[i + 1] == '>') { selfClosing = true; i += 2; break }; i++ }
                ch.isWhitespace() -> i++
                else -> {
                    val ks = i
                    while (i < n && !src[i].isWhitespace() && src[i] != '=' && src[i] != '>' && !(src[i] == '/' && i + 1 < n && src[i + 1] == '>')) i++
                    val key = src.substring(ks, i).lowercase()
                    while (i < n && src[i].isWhitespace()) i++
                    var value = ""
                    if (i < n && src[i] == '=') {
                        i++
                        while (i < n && src[i].isWhitespace()) i++
                        if (i < n && (src[i] == '"' || src[i] == '\'')) {
                            val q = src[i]
                            val e = src.indexOf(q, i + 1).let { if (it < 0) n else it }
                            value = src.substring(i + 1, e)
                            i = minOf(n, e + 1)
                        } else {
                            val vs = i
                            while (i < n && !src[i].isWhitespace() && src[i] != '>') i++
                            value = src.substring(vs, i)
                        }
                    }
                    if (key.isNotEmpty() && key !in attrs) attrs[key] = decode(value)
                }
            }
        }
        return Start(name, attrs, selfClosing, from, i)
    }

    private fun indexOfIgnoreCase(s: String, what: String, from: Int): Int {
        var i = from
        while (true) {
            i = s.indexOf('<', i)
            if (i < 0) return -1
            if (s.regionMatches(i, what, 0, what.length, ignoreCase = true)) return i
            i++
        }
    }

    // ------------------------------------------------------------------ entités

    private val ENTITIES: Map<String, Int> = HashMap<String, Int>().apply {
        // Latin-1 (160 à 255), dans l'ordre des codes
        ("nbsp iexcl cent pound curren yen brvbar sect uml copy ordf laquo not shy reg macr deg plusmn sup2 sup3 " +
            "acute micro para middot cedil sup1 ordm raquo frac14 frac12 frac34 iquest Agrave Aacute Acirc Atilde " +
            "Auml Aring AElig Ccedil Egrave Eacute Ecirc Euml Igrave Iacute Icirc Iuml ETH Ntilde Ograve Oacute " +
            "Ocirc Otilde Ouml times Oslash Ugrave Uacute Ucirc Uuml Yacute THORN szlig agrave aacute acirc atilde " +
            "auml aring aelig ccedil egrave eacute ecirc euml igrave iacute icirc iuml eth ntilde ograve oacute " +
            "ocirc otilde ouml divide oslash ugrave uacute ucirc uuml yacute thorn yuml")
            .split(' ').forEachIndexed { k, name -> put(name, 160 + k) }
        putAll(
            mapOf(
                "amp" to 38, "lt" to 60, "gt" to 62, "quot" to 34, "apos" to 39,
                "OElig" to 338, "oelig" to 339, "Scaron" to 352, "scaron" to 353, "Yuml" to 376, "fnof" to 402,
                "circ" to 710, "tilde" to 732, "ensp" to 8194, "emsp" to 8195, "thinsp" to 8201, "hairsp" to 8202,
                "zwnj" to 8204, "zwj" to 8205, "lrm" to 8206, "rlm" to 8207, "ndash" to 8211, "mdash" to 8212,
                "lsquo" to 8216, "rsquo" to 8217, "sbquo" to 8218, "ldquo" to 8220, "rdquo" to 8221, "bdquo" to 8222,
                "dagger" to 8224, "Dagger" to 8225, "bull" to 8226, "hellip" to 8230, "permil" to 8240,
                "prime" to 8242, "Prime" to 8243, "lsaquo" to 8249, "rsaquo" to 8250, "oline" to 8254,
                "euro" to 8364, "trade" to 8482, "larr" to 8592, "uarr" to 8593, "rarr" to 8594, "darr" to 8595,
                "minus" to 8722, "times" to 215, "nbhy" to 8209, "numsp" to 8199, "puncsp" to 8200,
                "Alpha" to 913, "alpha" to 945, "beta" to 946, "gamma" to 947, "delta" to 948, "pi" to 960,
                "sigma" to 963, "omega" to 969, "infin" to 8734, "ne" to 8800, "le" to 8804, "ge" to 8805,
            )
        )
    }

    /** Remplace les entités connues et numériques ; une entité inconnue reste telle quelle, comme dans le navigateur. */
    fun decode(s: String): String {
        var amp = s.indexOf('&')
        if (amp < 0) return s
        val sb = StringBuilder(s.length)
        var last = 0
        while (amp >= 0) {
            val semi = s.indexOf(';', amp + 1)
            var replaced = false
            if (semi > amp + 1 && semi - amp <= 32) {
                val name = s.substring(amp + 1, semi)
                val cp = if (name[0] == '#') {
                    if (name.length > 1 && (name[1] == 'x' || name[1] == 'X')) name.substring(2).toIntOrNull(16)
                    else name.substring(1).toIntOrNull()
                } else ENTITIES[name]
                if (cp != null && cp in 1..0x10FFFF) {
                    sb.append(s, last, amp)
                    // Codes Windows-1252 mal déclarés (&#146; pour une apostrophe), corrigés comme le fait HTML
                    sb.appendCodePoint(if (cp in 128..159) CP1252.getOrElse(cp - 128) { cp } else cp)
                    last = semi + 1
                    replaced = true
                }
            }
            amp = s.indexOf('&', if (replaced) last else amp + 1)
        }
        sb.append(s, last, s.length)
        return sb.toString()
    }

    private val CP1252 = intArrayOf(
        8364, 129, 8218, 402, 8222, 8230, 8224, 8225, 710, 8240, 352, 8249, 338, 141, 381, 143,
        144, 8216, 8217, 8220, 8221, 8226, 8211, 8212, 732, 8482, 353, 8250, 339, 157, 382, 376,
    )

    // ------------------------------------------------------------------ encodage

    /** Décode un fichier texte : BOM, sinon déclaration XML ou balise meta, sinon UTF-8. */
    fun decodeBytes(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) {
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        }
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        val head = String(b, 0, minOf(b.size, 1024), Charsets.ISO_8859_1)
        val declared = Regex("""(?:encoding|charset)\s*=\s*["']?([A-Za-z0-9._-]+)""", RegexOption.IGNORE_CASE)
            .find(head)?.groupValues?.get(1)
        val cs = declared?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
        return String(b, cs)
    }

    // ------------------------------------------------------------------ texte d'un chapitre

    /** Texte visible du <body>, tel que le WebView le construit (voir l'en-tête de l'objet). */
    fun bodyText(src: String): String = bodyText(tokenize(src, html = true))

    fun bodyText(tokens: List<Token>): String {
        val sb = StringBuilder()
        var inBody = false
        var dropNewline = false
        for (t in tokens) {
            when (t) {
                is Start -> {
                    if (t.name == "body") inBody = true
                    dropNewline = inBody && !t.selfClosing && (t.name == "pre" || t.name == "textarea" || t.name == "listing")
                    continue
                }
                is End -> if (t.name == "body") inBody = false
                is Text -> if (inBody && !t.raw) {
                    val s = if (dropNewline && t.text.startsWith("\n")) t.text.substring(1) else t.text
                    sb.append(s)
                }
            }
            dropNewline = false
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ préparation pour le WebView

    private val VOID = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr",
    )

    /**
     * Prépare un chapitre XHTML pour être servi en text/html. Le parseur HTML est tolérant : il
     * accepte les entités non déclarées, là où le XHTML strict affiche une page d'erreur.
     * - `<div/>` devient `<div></div>` : en HTML, une balise non vide ne se ferme pas avec « /> » ;
     * - les scripts du livre sont retirés, seul reader.js s'exécute ;
     * - [inject] est inséré au début du <head> (ou du document s'il n'y en a pas).
     * Le texte n'est pas modifié : les décalages restent ceux de [bodyText].
     */
    fun prepareHtml(src: String, tokens: List<Token>, inject: String): String {
        val sb = StringBuilder(src.length + inject.length + 256)
        var copied = 0
        var injected = false
        var skipUntilScriptEnd = false
        var htmlOut = 0 // position, dans le résultat, juste après <html …>
        for (t in tokens) {
            if (skipUntilScriptEnd) {
                if (t is End && t.name == "script") { skipUntilScriptEnd = false; copied = t.to }
                continue
            }
            when (t) {
                is Start -> when {
                    t.name == "script" -> {
                        sb.append(src, copied, t.from)
                        copied = t.to
                        skipUntilScriptEnd = !t.selfClosing
                    }
                    t.name == "head" && !injected -> {
                        sb.append(src, copied, t.to)
                        copied = t.to
                        if (t.selfClosing) {
                            // <head/> : on le rouvre pour y placer l'injection
                            sb.setLength(sb.length - 2); sb.append(">").append(inject).append("</head>")
                        } else sb.append(inject)
                        injected = true
                    }
                    t.selfClosing && t.name !in VOID -> {
                        sb.append(src, copied, t.from)
                        val raw = src.substring(t.from, t.to)
                        val rawName = raw.substring(1).takeWhile { !it.isWhitespace() && it != '/' && it != '>' }
                        sb.append(raw.dropLast(2).trimEnd()).append("></").append(rawName).append('>')
                        copied = t.to
                    }
                    t.name == "html" && htmlOut == 0 -> {
                        sb.append(src, copied, t.to)
                        copied = t.to
                        htmlOut = sb.length
                    }
                }
                else -> {}
            }
        }
        if (!skipUntilScriptEnd) sb.append(src, copied, src.length)
        if (!injected) sb.insert(htmlOut, "<head>$inject</head>")
        return sb.toString()
    }

    // ------------------------------------------------------------------ recherche

    /**
     * Repli d'un texte pour la recherche : minuscules et sans accents, **un caractère pour un**,
     * pour que les positions trouvées restent celles du texte d'origine.
     */
    fun fold(s: String): String {
        val out = CharArray(s.length)
        for (i in s.indices) out[i] = foldChar(s[i])
        return String(out)
    }

    fun foldChar(c: Char): Char {
        if (c == '\n' || c == '\t') return ' '
        if (c.code < 128) return c.lowercaseChar()
        return when (c) {
            ' ', ' ', ' ', ' ' -> ' '
            '’', '‘', 'ʼ' -> '\''
            '«', '»', '“', '”' -> '"'
            '–', '—' -> '-'
            else -> {
                val d = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD)
                d[0].lowercaseChar()
            }
        }
    }

    /** Espaces multiples réduits à un seul, pour les extraits affichés. */
    fun collapse(s: String) = s.replace(Regex("\\s+"), " ").trim()
}

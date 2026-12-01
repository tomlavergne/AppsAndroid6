package fr.lecture.epub

/** Chemins dans le ZIP : relatifs à un dossier, encodés en %XX dans les href, avec « .. ». */
object Paths {
    fun dir(path: String) = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }

    /** Résout [href] (décodé, sans fragment) par rapport au dossier [baseDir] : « OEBPS/ » + « ../Images/a.jpg ». */
    fun resolve(baseDir: String, href: String): String {
        val clean = percentDecode(href.substringBefore('#'))
        if (clean.startsWith("/")) return normalize(clean.removePrefix("/"))
        return normalize(baseDir + clean)
    }

    fun fragment(href: String): String? = href.substringAfter('#', "").takeIf { it.isNotEmpty() }?.let(::percentDecode)

    fun normalize(path: String): String {
        val parts = ArrayList<String>()
        for (p in path.split('/')) when (p) {
            "", "." -> {}
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
            else -> parts += p
        }
        return parts.joinToString("/")
    }

    fun percentDecode(s: String): String {
        if (s.indexOf('%') < 0) return s
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length && s.substring(i + 1, i + 3).toIntOrNull(16) != null) {
                bytes.write(s.substring(i + 1, i + 3).toInt(16)); i += 3
            } else {
                bytes.write(c.toString().toByteArray(Charsets.UTF_8)); i++
            }
        }
        return bytes.toString("UTF-8")
    }
}

/** Contenu du fichier OPF : métadonnées, manifeste, ordre de lecture. */
class Opf(
    val title: String,
    val authors: List<String>,
    val language: String?,
    val identifier: String?,
    /** Entrées du manifeste par id ; [Item.path] est le chemin complet dans le ZIP. */
    val manifest: Map<String, Item>,
    val spine: List<Item>,
    /** Fichier de sommaire EPUB 3 (nav) ou EPUB 2 (NCX). */
    val navPath: String?,
    val ncxPath: String?,
    val coverPath: String?,
    /** Page de couverture XHTML (guide), où chercher l'image si [coverPath] est vide. */
    val coverPagePath: String?,
) {
    class Item(val id: String, val path: String, val mediaType: String, val properties: String)

    companion object {
        /** Chemin de l'OPF, lu dans META-INF/container.xml. */
        fun rootFile(containerXml: String): String? =
            Markup.tokenize(containerXml).filterIsInstance<Markup.Start>()
                .firstOrNull { it.local == "rootfile" && it["full-path"] != null }
                ?.get("full-path")?.let { Paths.normalize(Paths.percentDecode(it)) }

        fun parse(xml: String, opfPath: String): Opf {
            val base = Paths.dir(opfPath)
            val tokens = Markup.tokenize(Markup.normalizeNewlines(xml))
            var uniqueId: String? = null
            val titles = ArrayList<String>()
            val creators = ArrayList<String>()
            val identifiers = ArrayList<Pair<String?, String>>()
            var language: String? = null
            val manifest = LinkedHashMap<String, Item>()
            val spineIds = ArrayList<String>()
            var spineToc: String? = null
            var coverMeta: String? = null
            var guideCover: String? = null

            var i = 0
            fun textUntilEnd(name: String): String {
                val sb = StringBuilder()
                while (i < tokens.size) {
                    val t = tokens[i]
                    if (t is Markup.End && t.local == name) break
                    if (t is Markup.Text) sb.append(t.text)
                    i++
                }
                return Markup.collapse(sb.toString())
            }

            while (i < tokens.size) {
                val t = tokens[i++]
                if (t !is Markup.Start) continue
                when (t.local) {
                    "package" -> uniqueId = t["unique-identifier"]
                    "title" -> if (t.name.startsWith("dc:") || t.name == "title") {
                        if (!t.selfClosing) textUntilEnd("title").takeIf { it.isNotEmpty() }?.let { titles += it }
                    }
                    "creator" -> if (!t.selfClosing) textUntilEnd("creator").takeIf { it.isNotEmpty() }?.let { creators += it }
                    "language" -> if (!t.selfClosing && language == null) language = textUntilEnd("language").ifEmpty { null }
                    "identifier" -> if (!t.selfClosing) {
                        val id = t["id"]
                        textUntilEnd("identifier").takeIf { it.isNotEmpty() }?.let { identifiers += id to it }
                    }
                    "meta" -> if (t["name"] == "cover") coverMeta = t["content"]
                    "item" -> {
                        val id = t["id"] ?: continue
                        val href = t["href"] ?: continue
                        manifest[id] = Item(id, Paths.resolve(base, href), t["media-type"].orEmpty().lowercase(), t["properties"].orEmpty())
                    }
                    "spine" -> spineToc = t["toc"]
                    // Les pages « linear=no » (notes, annexes) restent dans l'ordre de lecture, comme dans la plupart des liseuses.
                    "itemref" -> t["idref"]?.let { spineIds += it }
                    "reference" -> if (t["type"]?.lowercase() == "cover") t["href"]?.let { guideCover = Paths.resolve(base, it) }
                }
            }

            val items = manifest.values
            val nav = items.firstOrNull { "nav" in it.properties.split(' ') }?.path
            val ncx = (spineToc?.let { manifest[it] } ?: items.firstOrNull { it.mediaType == "application/x-dtbncx+xml" })?.path
            fun isImage(it: Item) = it.mediaType.startsWith("image/")
            val cover = items.firstOrNull { "cover-image" in it.properties.split(' ') }?.path
                ?: coverMeta?.let { m -> manifest[m]?.takeIf(::isImage) ?: items.firstOrNull { it.path.endsWith(m) && isImage(it) } }?.path
                ?: items.firstOrNull { isImage(it) && ("cover" in it.id.lowercase() || "cover" in it.path.substringAfterLast('/').lowercase()) }?.path

            val identifier = identifiers.firstOrNull { it.first != null && it.first == uniqueId }?.second
                ?: identifiers.firstOrNull()?.second

            return Opf(
                title = titles.firstOrNull() ?: "",
                authors = creators.distinct(),
                language = language,
                identifier = identifier,
                manifest = manifest,
                spine = spineIds.mapNotNull { manifest[it] },
                navPath = nav,
                ncxPath = ncx,
                coverPath = cover,
                coverPagePath = guideCover ?: items.firstOrNull {
                    (it.mediaType.contains("html")) && "cover" in it.id.lowercase()
                }?.path,
            )
        }

        /** Première image d'une page de couverture XHTML (<img src> ou <image xlink:href> en SVG). */
        fun firstImage(html: String, pagePath: String): String? {
            val dir = Paths.dir(pagePath)
            for (t in Markup.tokenize(html, html = true)) {
                if (t !is Markup.Start) continue
                val href = when (t.local) {
                    "img" -> t["src"]
                    "image" -> t["xlink:href"] ?: t["href"]
                    else -> null
                }
                if (!href.isNullOrBlank()) return Paths.resolve(dir, href)
            }
            return null
        }
    }
}

/** Entrée du sommaire ; [path] sans fragment, [anchor] l'id visé dans le chapitre. */
class TocEntry(val title: String, val path: String, val anchor: String?, val depth: Int)

object Toc {
    /** Sommaire EPUB 3 : la liste <ol> du <nav epub:type="toc">. */
    fun parseNav(html: String, navPath: String): List<TocEntry> {
        val dir = Paths.dir(navPath)
        val tokens = Markup.tokenize(Markup.normalizeNewlines(html), html = true)
        val out = ArrayList<TocEntry>()
        var inToc = false
        var navDepth = 0
        var olDepth = 0
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i++]
            when {
                t is Markup.Start && t.local == "nav" -> {
                    if (inToc) navDepth++
                    else if (t["epub:type"]?.split(' ')?.contains("toc") == true || t["role"] == "doc-toc") { inToc = true; navDepth = 1; olDepth = 0 }
                }
                t is Markup.End && t.local == "nav" && inToc -> if (--navDepth == 0) {
                    if (out.isNotEmpty()) return out
                    inToc = false
                }
                !inToc -> {}
                t is Markup.Start && t.local == "ol" && !t.selfClosing -> olDepth++
                t is Markup.End && t.local == "ol" -> olDepth--
                t is Markup.Start && t.local == "a" && !t.selfClosing -> {
                    val href = t["href"]
                    val sb = StringBuilder()
                    while (i < tokens.size) {
                        val u = tokens[i]
                        if (u is Markup.End && u.local == "a") break
                        if (u is Markup.Text && !u.raw) sb.append(u.text)
                        i++
                    }
                    val title = Markup.collapse(sb.toString())
                    if (!href.isNullOrBlank() && title.isNotEmpty()) {
                        out += TocEntry(title, Paths.resolve(dir, href), Paths.fragment(href), (olDepth - 1).coerceAtLeast(0))
                    }
                }
            }
        }
        return out
    }

    /** Sommaire EPUB 2 : navMap / navPoint imbriqués. */
    fun parseNcx(xml: String, ncxPath: String): List<TocEntry> {
        val dir = Paths.dir(ncxPath)
        val tokens = Markup.tokenize(Markup.normalizeNewlines(xml))
        val out = ArrayList<TocEntry>()
        var depth = 0
        var inNavMap = false
        var label: String? = null
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i++]
            when {
                t is Markup.Start && t.local == "navmap" -> inNavMap = true
                t is Markup.End && t.local == "navmap" -> inNavMap = false
                !inNavMap -> {}
                t is Markup.Start && t.local == "navpoint" && !t.selfClosing -> { depth++; label = null }
                t is Markup.End && t.local == "navpoint" -> depth--
                t is Markup.Start && t.local == "text" && !t.selfClosing && label == null -> {
                    val sb = StringBuilder()
                    while (i < tokens.size) {
                        val u = tokens[i]
                        if (u is Markup.End && u.local == "text") break
                        if (u is Markup.Text) sb.append(u.text)
                        i++
                    }
                    label = Markup.collapse(sb.toString())
                }
                t is Markup.Start && t.local == "content" -> {
                    val src = t["src"]
                    if (!src.isNullOrBlank()) {
                        out += TocEntry(label?.ifEmpty { null } ?: "Sans titre", Paths.resolve(dir, src), Paths.fragment(src), (depth - 1).coerceAtLeast(0))
                    }
                    label = null
                }
            }
        }
        return out
    }
}

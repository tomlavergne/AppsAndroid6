package fr.lecture.epub

import java.io.Closeable
import java.io.IOException

/**
 * Un livre ouvert : ZIP, OPF, sommaire, texte des chapitres. Ne dépend pas d'Android : les tests
 * JVM l'ouvrent sur un fichier, l'app sur un descripteur SAF (voir data/BookFiles.kt).
 */
class EpubBook private constructor(val zip: ZipReader, val opf: Opf, val fileSize: Long) : Closeable {
    val spine get() = opf.spine
    val title get() = opf.title
    /** Jusqu'à deux auteurs, joints par « & » (un nom peut lui-même contenir une virgule : « Hugo, Victor »). */
    val author get() = opf.authors.take(2).joinToString(" & ")

    /**
     * Identifiant stable du livre : identifiant de l'OPF et taille du fichier. Il survit à un
     * déplacement ou un renommage, et se retrouve d'un téléphone à l'autre.
     */
    val key: String = (opf.identifier?.trim()?.takeIf { it.isNotEmpty() } ?: "sans-id:${opf.title}:${author}") + "|" + fileSize

    /** Livre chiffré (DRM Adobe ou autre) : son texte est illisible. */
    val isProtected: Boolean by lazy {
        if (zip.find("META-INF/rights.xml") != null) return@lazy true
        val enc = zip.read("META-INF/encryption.xml") ?: return@lazy false
        Markup.tokenize(Markup.decodeBytes(enc)).filterIsInstance<Markup.Start>()
            .filter { it.local == "cipherreference" }
            .any { (it["uri"] ?: "").substringBefore('#').lowercase().let { u -> u.endsWith("html") || u.endsWith("htm") } }
    }

    val toc: List<TocEntry> by lazy {
        val nav = opf.navPath?.let { p -> zip.read(p)?.let { runCatching { Toc.parseNav(Markup.decodeBytes(it), p) }.getOrNull() } }
        val list = nav?.takeIf { it.isNotEmpty() }
            ?: opf.ncxPath?.let { p -> zip.read(p)?.let { runCatching { Toc.parseNcx(Markup.decodeBytes(it), p) }.getOrNull() } }
            ?: emptyList()
        list.filter { spineIndex(it.path) >= 0 }
    }

    private val spineByPath: Map<String, Int> = HashMap<String, Int>().apply {
        spine.forEachIndexed { i, item -> getOrPut(item.path) { i }; getOrPut(item.path.lowercase()) { i } }
    }

    fun spineIndex(path: String): Int = spineByPath[path] ?: spineByPath[path.lowercase()] ?: -1

    /** Poids de chaque chapitre (taille décompressée) : sert au pourcentage de lecture. */
    val weights: LongArray = LongArray(spine.size) { i -> (zip.find(spine[i].path)?.size ?: 1L).coerceAtLeast(1L) }
    private val cumulative = LongArray(spine.size + 1).also { c -> for (i in spine.indices) c[i + 1] = c[i] + weights[i] }
    val totalWeight get() = cumulative[spine.size].coerceAtLeast(1L)

    /** Avancement dans le livre (0 à 1) pour la fraction [frac] du chapitre [i]. */
    fun percentOf(i: Int, frac: Double): Double =
        if (spine.isEmpty()) 0.0
        else ((cumulative[i.coerceIn(0, spine.size - 1)] + frac.coerceIn(0.0, 1.0) * weights[i.coerceIn(0, spine.size - 1)]) / totalWeight).coerceIn(0.0, 1.0)

    /** Chapitre et fraction de chapitre correspondant à un avancement [p] (0 à 1). */
    fun locate(p: Double): Pair<Int, Double> {
        if (spine.isEmpty()) return 0 to 0.0
        val target = p.coerceIn(0.0, 1.0) * totalWeight
        var i = 0
        while (i < spine.size - 1 && cumulative[i + 1] <= target) i++
        return i to ((target - cumulative[i]) / weights[i]).coerceIn(0.0, 1.0)
    }

    /** Titre du chapitre [i] d'après le sommaire (le dernier titre qui le précède). */
    fun chapterTitle(i: Int): String? = chapterTitles.getOrNull(i)

    private val chapterTitles: Array<String?> by lazy {
        val firstEntry = HashMap<Int, String>()
        toc.forEach { e -> firstEntry.getOrPut(spineIndex(e.path)) { e.title } }
        var last: String? = null
        Array(spine.size) { i -> firstEntry[i]?.let { last = it }; last }
    }

    /** Source du chapitre [i], décodée, fins de ligne normalisées (comme le parseur du WebView). */
    fun chapterSource(i: Int): String {
        val bytes = zip.read(spine[i].path) ?: throw IOException("Chapitre introuvable : ${spine[i].path}")
        return Markup.normalizeNewlines(Markup.decodeBytes(bytes))
    }

    private val texts = arrayOfNulls<String>(spine.size)

    /** Texte du chapitre [i] : repère des positions, surlignages et recherches. */
    fun text(i: Int): String {
        synchronized(texts) { texts[i]?.let { return it } }
        val t = runCatching { Markup.bodyText(chapterSource(i)) }.getOrDefault("")
        synchronized(texts) { texts[i] = t }
        return t
    }

    /** Garde en cache le texte déjà calculé en préparant le chapitre pour le WebView. */
    fun rememberText(i: Int, text: String) = synchronized(texts) { texts[i] = text }

    fun mediaType(path: String): String =
        opf.manifest.values.firstOrNull { it.path == path }?.mediaType?.takeIf { it.isNotEmpty() } ?: guessType(path)

    /** Image de couverture, d'après l'OPF ou la page de couverture. */
    fun coverBytes(): ByteArray? {
        opf.coverPath?.let { p -> zip.read(p)?.let { return it } }
        val page = opf.coverPagePath ?: spine.firstOrNull()?.path ?: return null
        val html = zip.read(page)?.let(Markup::decodeBytes) ?: return null
        return Opf.firstImage(html, page)?.let(zip::read)
    }

    override fun close() = zip.close()

    companion object {
        fun open(zip: ZipReader, fileSize: Long): EpubBook {
            try {
                val container = zip.read("META-INF/container.xml")?.let(Markup::decodeBytes)
                val opfPath = container?.let(Opf::rootFile)
                    ?: zip.entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
                    ?: throw IOException("Fichier OPF introuvable : ce n'est pas un EPUB valide")
                val opfXml = zip.read(opfPath)?.let(Markup::decodeBytes) ?: throw IOException("OPF illisible")
                val opf = Opf.parse(opfXml, opfPath)
                if (opf.spine.isEmpty()) throw IOException("Ce livre ne contient aucun chapitre")
                return EpubBook(zip, opf, fileSize)
            } catch (e: Exception) {
                zip.close()
                throw e
            }
        }

        fun guessType(path: String): String = when (path.substringAfterLast('.').lowercase()) {
            "xhtml", "xht", "html", "htm" -> "application/xhtml+xml"
            "css" -> "text/css"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "svg" -> "image/svg+xml"
            "webp" -> "image/webp"
            "ttf" -> "font/ttf"
            "otf" -> "font/otf"
            "woff" -> "font/woff"
            "woff2" -> "font/woff2"
            "js" -> "text/javascript"
            else -> "application/octet-stream"
        }
    }
}

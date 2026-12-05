package fr.fichiers.fs

import android.content.Context
import android.provider.MediaStore
import fr.fichiers.data.Entry
import fr.fichiers.data.Kind
import fr.fichiers.data.Kinds
import fr.fichiers.data.Names
import java.io.File
import java.security.MessageDigest

/** Catégories de l'accueil. Téléchargements est un dossier ; les autres viennent de l'index du MediaStore. */
enum class Category(val label: String, val kinds: Array<Kind>) {
    IMAGES("Images", arrayOf(Kind.IMAGE)),
    VIDEOS("Vidéos", arrayOf(Kind.VIDEO)),
    AUDIO("Audio", arrayOf(Kind.AUDIO)),
    DOCS("Documents", arrayOf(Kind.DOC, Kind.TEXT)),
    DOWNLOADS("Téléchargements", emptyArray()),
    APK("Applications", arrayOf(Kind.APK)),
}

/** Index des fichiers du MediaStore : catégories et récents, sans parcourir tout le stockage. */
object Index {
    private val uri = MediaStore.Files.getContentUri("external")
    @Suppress("DEPRECATION") private val DATA = MediaStore.MediaColumns.DATA
    private val cols = arrayOf(DATA, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED)

    /** Fichiers caché, dans un dossier caché ou dans les données des apps : jamais montrés. */
    private fun hidden(path: String) = path.contains("/.") || path.contains("/Android/data/") || path.contains("/Android/obb/")

    private fun query(ctx: Context, selection: String, args: Array<String>?, order: String, limit: Int = Int.MAX_VALUE): List<Entry> {
        val out = ArrayList<Entry>()
        ctx.contentResolver.query(uri, cols, selection, args, order)?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                val path = c.getString(0) ?: continue
                if (hidden(path)) continue
                val f = File(path)
                if (!f.isFile) continue // index en retard sur un fichier supprimé
                out += Entry(path, f.name, false, f.length(), f.lastModified())
            }
        }
        return out
    }

    private fun byExtension(exts: List<String>): Pair<String, Array<String>> =
        exts.joinToString(" OR ") { "$DATA LIKE ?" } to exts.map { "%.$it" }.toTypedArray()

    fun category(ctx: Context, c: Category): List<Entry> {
        if (c == Category.DOWNLOADS) return Fs.list(downloads())?.filter { !it.dir }.orEmpty()
        val (sel, args) = selection(c)
        return query(ctx, sel, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")
    }

    private fun selection(c: Category): Pair<String, Array<String>?> = when (c) {
        Category.IMAGES -> "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}" to null
        Category.VIDEOS -> "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}" to null
        Category.AUDIO -> "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}" to null
        else -> byExtension(Kinds.extensions(*c.kinds))
    }

    fun downloads(): String = File(Fs.internal, "Download").path

    /** Nombre et taille de chaque catégorie. */
    fun summary(ctx: Context): Map<Category, Pair<Int, Long>> =
        Category.entries.associateWith { c ->
            runCatching { category(ctx, c).let { l -> l.size to l.sumOf { it.size } } }.getOrDefault(0 to 0L)
        }

    /** Fichiers modifiés ces 30 derniers jours, les plus récents d'abord. */
    fun recent(ctx: Context): List<Entry> {
        val since = System.currentTimeMillis() / 1000 - 30L * 24 * 3600
        return query(
            ctx, "${MediaStore.MediaColumns.DATE_MODIFIED} > ? AND ${MediaStore.MediaColumns.SIZE} > 0", arrayOf("$since"),
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC", limit = 300,
        )
    }
}

/** Recherche par nom et analyse de l'espace : parcours des dossiers, en tâche de fond. */
object Walk {
    /** Fichiers et dossiers dont le nom contient [query] (sans accents ni casse), sous [roots]. */
    fun search(roots: List<String>, query: String, job: Job, found: (List<fr.fichiers.data.Entry>) -> Unit) {
        val q = Names.fold(query.trim())
        if (q.isEmpty()) return
        val batch = ArrayList<Entry>()
        var last = System.currentTimeMillis()
        var total = 0
        val stack = ArrayDeque(roots.map { File(it) })
        while (stack.isNotEmpty() && !job.cancelled && total < 500) {
            val d = stack.removeLast()
            val children = d.listFiles() ?: continue
            for (f in children) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory && (f.path.endsWith("/Android/data") || f.path.endsWith("/Android/obb"))) continue
                if (Names.fold(f.name).contains(q)) { batch += Fs.entry(f, withCount = false); total++ }
                if (f.isDirectory) stack.addLast(f)
            }
            val now = System.currentTimeMillis()
            if (batch.isNotEmpty() && now - last > 150) { found(ArrayList(batch)); batch.clear(); last = now }
        }
        if (batch.isNotEmpty()) found(batch)
    }

    data class Report(val largest: List<Entry>, val folders: List<Entry>, val duplicates: List<List<Entry>>, val scanned: Int)

    /** Plus gros fichiers, plus gros dossiers (sous la racine), doublons. [progress] : fichiers vus. */
    fun analyze(root: String, job: Job, progress: (Int) -> Unit): Report {
        val files = ArrayList<Pair<String, Long>>()
        val folderSize = HashMap<String, Long>()
        val rootFile = File(root)
        val stack = ArrayDeque<Pair<File, String?>>()
        rootFile.listFiles()?.forEach { if (!it.name.startsWith(".")) stack.addLast(it to if (it.isDirectory) it.path else null) }
        var seen = 0
        while (stack.isNotEmpty() && !job.cancelled) {
            val (f, top) = stack.removeLast()
            if (f.isDirectory) {
                f.listFiles()?.forEach { if (!it.name.startsWith(".")) stack.addLast(it to top) }
            } else {
                val len = f.length()
                files += f.path to len
                if (top != null) folderSize[top] = (folderSize[top] ?: 0L) + len
                if (++seen % 500 == 0) progress(seen)
            }
        }
        val largest = files.sortedByDescending { it.second }.take(50).map { Fs.entry(File(it.first)) }
        val folders = folderSize.entries.sortedByDescending { it.value }.take(20)
            .map { Entry(it.key, File(it.key).name, true, it.value, File(it.key).lastModified()) }
        val dups = ArrayList<List<Entry>>()
        for (group in fr.fichiers.data.Duplicates.candidates(files)) {
            if (job.cancelled || dups.size >= 50) break
            fr.fichiers.data.Duplicates.confirm(group, ::fingerprint).forEach { g -> dups += g.map { Fs.entry(File(it)) } }
        }
        return Report(largest, folders, dups, seen)
    }

    /** Empreinte rapide : début et fin du fichier (64 ko chacun). */
    private fun fingerprint(path: String): String? = runCatching {
        val md = MessageDigest.getInstance("MD5")
        java.io.RandomAccessFile(path, "r").use { f ->
            val buf = ByteArray(64 * 1024)
            val n = f.read(buf); if (n > 0) md.update(buf, 0, n)
            if (f.length() > buf.size * 2) { f.seek(f.length() - buf.size); val m = f.read(buf); if (m > 0) md.update(buf, 0, m) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}

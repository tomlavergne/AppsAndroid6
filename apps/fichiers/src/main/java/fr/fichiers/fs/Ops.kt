package fr.fichiers.fs

import android.content.Context
import fr.fichiers.data.Names
import java.io.File
import java.io.IOException

/** Que faire d'un nom déjà pris dans le dossier de destination. */
enum class Conflict { REPLACE, KEEP_BOTH, SKIP }

/** Opération longue : progression lisible et annulable depuis l'écran. */
class Job {
    @Volatile var cancelled = false
    @Volatile var done = 0L
    @Volatile var total = 0L
    @Volatile var current = ""
}

/** Bilan : éléments traités, et noms de ceux qui ont échoué. */
data class Outcome(val count: Int, val failed: List<String>, val cancelled: Boolean = false)

/** Copier, déplacer, renommer, créer un dossier. Tout se fait hors du fil principal. */
object Ops {
    private const val BUFFER = 128 * 1024

    /** Noms des [sources] déjà présents dans [dest]. */
    fun conflicts(sources: List<File>, dest: File): List<String> =
        sources.filter { File(dest, it.name).exists() && File(dest, it.name).canonicalPath != it.canonicalPath }.map { it.name }

    /** Un dossier copié ou déplacé dans lui-même (ou un de ses sous-dossiers) : refusé. */
    fun intoItself(sources: List<File>, dest: File): Boolean = sources.any { it.isDirectory && Names.inside(dest.path, it.path) }

    fun transfer(ctx: Context, sources: List<File>, dest: File, move: Boolean, policy: Conflict, job: Job): Outcome {
        val removed = ArrayList<String>()
        val added = ArrayList<String>()
        job.total = Fs.measure(sources) { job.cancelled }.first
        var count = 0
        val failed = ArrayList<String>()
        for (src in sources) {
            if (job.cancelled) break
            var target = File(dest, src.name)
            if (target.canonicalPath == src.canonicalPath) {
                // Même dossier : un déplacement ne fait rien, une copie crée « nom (2) ».
                if (move) { count++; continue }
                target = File(dest, Names.unique(src.name, src.isDirectory) { File(dest, it).exists() })
            } else if (target.exists()) {
                when (policy) {
                    Conflict.SKIP -> continue
                    Conflict.KEEP_BOTH -> target = File(dest, Names.unique(src.name, src.isDirectory) { File(dest, it).exists() })
                    Conflict.REPLACE -> if (!target.deleteRecursively()) { failed += src.name; continue }
                }
            }
            job.current = src.name
            val before = if (move) listFiles(src) else emptyList()
            try {
                if (move && src.renameTo(target)) {
                    job.done += Fs.measure(listOf(target)).first
                } else {
                    copy(src, target, job)
                    if (move && !src.deleteRecursively()) throw IOException("Original non supprimé")
                }
                removed += before
                added += target.path
                count++
            } catch (e: Exception) {
                if (job.cancelled) { target.deleteRecursively(); break }
                failed += src.name
            }
        }
        Fs.scan(ctx, removed + added)
        return Outcome(count, failed, job.cancelled)
    }

    private fun listFiles(f: File): List<String> =
        if (f.isDirectory) f.walkTopDown().take(2000).filter { it.isFile }.map { it.path }.toList() else listOf(f.path)

    private fun copy(src: File, dst: File, job: Job) {
        if (src.isDirectory) {
            if (!dst.mkdirs() && !dst.isDirectory) throw IOException("Dossier non créé : ${dst.path}")
            for (c in src.listFiles() ?: throw IOException("Dossier illisible")) {
                if (job.cancelled) throw IOException("Annulé")
                copy(c, File(dst, c.name), job)
            }
            dst.setLastModified(src.lastModified())
            return
        }
        try {
            src.inputStream().use { input ->
                dst.outputStream().use { out ->
                    val buf = ByteArray(BUFFER)
                    while (true) {
                        if (job.cancelled) throw IOException("Annulé")
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        job.done += n
                    }
                }
            }
            dst.setLastModified(src.lastModified())
        } catch (e: IOException) {
            dst.delete()
            throw e
        }
    }

    /** Nouveau dossier ; message d'erreur, ou null si créé. */
    fun mkdir(parent: File, name: String): String? {
        Names.invalid(name)?.let { return it }
        val d = File(parent, name)
        if (d.exists()) return "« $name » existe déjà"
        return if (d.mkdir()) null else "Dossier impossible à créer ici"
    }

    /** Renomme ; message d'erreur, ou null si c'est fait. */
    fun rename(ctx: Context, f: File, name: String): String? {
        Names.invalid(name)?.let { return it }
        if (name == f.name) return null
        val t = File(f.parentFile, name)
        // Changer seulement la casse : passer par un nom intermédiaire (systèmes de fichiers insensibles à la casse).
        if (t.exists() && !t.name.equals(f.name, ignoreCase = true)) return "« $name » existe déjà"
        val before = listFiles(f)
        val ok = if (t.name.equals(f.name, ignoreCase = true)) {
            val tmp = File(f.parentFile, ".renommage-${System.nanoTime()}")
            f.renameTo(tmp) && tmp.renameTo(t)
        } else f.renameTo(t)
        if (!ok) return "Renommage impossible ici"
        Fs.scan(ctx, before + t.path)
        return null
    }
}

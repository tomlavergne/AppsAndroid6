package fr.fichiers.data

import java.text.Normalizer
import java.util.Calendar
import java.util.TimeZone

/** Un fichier ou un dossier affiché. [count] : nombre d'éléments d'un dossier (-1 si inconnu). */
data class Entry(
    val path: String,
    val name: String,
    val dir: Boolean,
    val size: Long,
    val modified: Long,
    val count: Int = -1,
) {
    val ext get() = Names.ext(name)
    val kind get() = if (dir) Kind.DIR else Kinds.of(name)
}

enum class Kind { DIR, IMAGE, VIDEO, AUDIO, DOC, TEXT, ARCHIVE, APK, OTHER }

/** Type d'un fichier d'après son extension. */
object Kinds {
    private val map = HashMap<String, Kind>().apply {
        listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "dng").forEach { put(it, Kind.IMAGE) }
        listOf("mp4", "mkv", "webm", "3gp", "avi", "mov", "m4v", "ts").forEach { put(it, Kind.VIDEO) }
        listOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "amr", "mid", "midi", "wma").forEach { put(it, Kind.AUDIO) }
        listOf("pdf", "doc", "docx", "odt", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "rtf", "epub", "ics", "vcf").forEach { put(it, Kind.DOC) }
        listOf("txt", "md", "csv", "log", "json", "xml", "html", "htm", "gpx", "kml", "ini", "conf", "srt").forEach { put(it, Kind.TEXT) }
        listOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz").forEach { put(it, Kind.ARCHIVE) }
        put("apk", Kind.APK)
    }

    fun of(name: String): Kind = map[Names.ext(name)] ?: Kind.OTHER

    /** Extensions d'un type (pour les catégories de l'accueil). */
    fun extensions(vararg kinds: Kind): List<String> = map.filterValues { it in kinds }.keys.sorted()
}

/** Noms de fichiers : extension, nom libre, validité, recherche sans accents, tri naturel. */
object Names {
    /** Extension en minuscules, sans le point ; vide pour « .profile » ou « LISEZMOI ». */
    fun ext(name: String): String {
        val i = name.lastIndexOf('.')
        return if (i <= 0 || i == name.length - 1) "" else name.substring(i + 1).lowercase()
    }

    /** « photo.jpg » → « photo (2).jpg », « photo (2).jpg » → « photo (3).jpg » (premier nom libre). */
    fun unique(name: String, dir: Boolean, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val e = if (dir) "" else ext(name)
        val stem = if (e.isEmpty()) name else name.substring(0, name.length - e.length - 1)
        val m = Regex("^(.*) \\((\\d+)\\)$").find(stem)
        val base = m?.groupValues?.get(1) ?: stem
        var n = (m?.groupValues?.get(2)?.toIntOrNull() ?: 1) + 1
        while (true) {
            val candidate = "$base ($n)" + if (e.isEmpty()) "" else ".$e"
            if (!taken(candidate)) return candidate
            n++
        }
    }

    /** Message d'erreur pour un nom refusé, null s'il convient. */
    fun invalid(name: String): String? = when {
        name.isBlank() -> "Le nom est vide"
        name == "." || name == ".." -> "Ce nom est réservé"
        name.any { it == '/' || it == '\u0000' } -> "Le nom ne peut pas contenir « / »"
        name.toByteArray(Charsets.UTF_8).size > 255 -> "Le nom est trop long"
        else -> null
    }

    /** Minuscules sans accents, pour la recherche. */
    fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

    /** Ordre naturel : « img2 » avant « img10 », sans tenir compte des accents ni de la casse. */
    fun natural(a: String, b: String): Int {
        val x = fold(a)
        val y = fold(b)
        var i = 0
        var j = 0
        while (i < x.length && j < y.length) {
            val c = x[i]
            val d = y[j]
            if (c.isDigit() && d.isDigit()) {
                var i2 = i; while (i2 < x.length && x[i2].isDigit()) i2++
                var j2 = j; while (j2 < y.length && y[j2].isDigit()) j2++
                val n1 = x.substring(i, i2).trimStart('0')
                val n2 = y.substring(j, j2).trimStart('0')
                if (n1.length != n2.length) return n1.length - n2.length
                val cmp = n1.compareTo(n2)
                if (cmp != 0) return cmp
                i = i2; j = j2
            } else {
                if (c != d) return c - d
                i++; j++
            }
        }
        return (x.length - i) - (y.length - j)
    }

    /** [child] est [parent] ou se trouve dedans (interdit de copier un dossier dans lui-même). */
    fun inside(child: String, parent: String): Boolean {
        val p = parent.trimEnd('/')
        return child == p || child.startsWith("$p/")
    }

    fun parent(path: String): String = path.trimEnd('/').substringBeforeLast('/', "/").ifEmpty { "/" }
}

/** Tri d'une liste ; les dossiers toujours en premier. */
enum class Sort(val label: String) {
    NAME("Nom"), DATE("Date"), SIZE("Taille"), TYPE("Type");

    fun comparator(desc: Boolean): Comparator<Entry> {
        val byName = Comparator<Entry> { a, b -> Names.natural(a.name, b.name) }
        val base: Comparator<Entry> = when (this) {
            NAME -> byName
            DATE -> compareBy<Entry> { it.modified }.then(byName)
            SIZE -> compareBy<Entry> { if (it.dir) it.count.toLong() else it.size }.then(byName)
            TYPE -> compareBy<Entry> { it.ext }.then(byName)
        }
        // Comparator.reversed() n'existe qu'à partir d'Android 7.
        val ordered = if (desc) Comparator<Entry> { a, b -> base.compare(b, a) } else base
        return compareBy<Entry> { !it.dir }.then(ordered)
    }

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.name == key } ?: NAME
    }
}

/** Tailles et dates, en français. */
object Fmt {
    private val MONTHS = arrayOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")

    /** « 0 octet », « 12 octets », « 480 ko », « 3,2 Mo », « 1,1 Go ». */
    fun size(bytes: Long): String = when {
        bytes < 2 -> "$bytes octet"
        bytes < 1000 -> "$bytes octets"
        bytes < 1000 * 1000 -> "${(bytes + 500) / 1000} ko"
        bytes < 1000L * 1000 * 1000 -> "%.1f Mo".format(bytes / 1e6).replace('.', ',')
        else -> "%.1f Go".format(bytes / 1e9).replace('.', ',')
    }

    fun count(n: Int, one: String, many: String) = if (n <= 1) "$n $one" else "$n $many"

    /** « Aujourd'hui, 10:34 », « Hier, 18:02 », « 5 déc. », « 5 déc. 2025 ». */
    fun date(ms: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = ms }
        val n = Calendar.getInstance(tz).apply { timeInMillis = now }
        val y = Calendar.getInstance(tz).apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1) }
        fun same(a: Calendar, b: Calendar) = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
        val hm = "%d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        return when {
            same(c, n) -> "Aujourd'hui, $hm"
            same(c, y) -> "Hier, $hm"
            else -> {
                val d = "${c.get(Calendar.DAY_OF_MONTH).let { if (it == 1) "1er" else "$it" }} ${MONTHS[c.get(Calendar.MONTH)]}"
                if (c.get(Calendar.YEAR) == n.get(Calendar.YEAR)) d else "$d ${c.get(Calendar.YEAR)}"
            }
        }
    }
}

/** Corbeille : 30 jours, puis suppression. */
object Retention {
    const val DAYS = 30
    private const val DAY_MS = 24L * 3600 * 1000

    fun expired(trashedAt: Long, now: Long) = now - trashedAt >= DAYS * DAY_MS
    fun daysLeft(trashedAt: Long, now: Long): Int = maxOf(1, DAYS - ((now - trashedAt) / DAY_MS).toInt())
}

/** Doublons : mêmes taille et empreinte. Seuls les fichiers d'au moins [MIN] sont comparés. */
object Duplicates {
    const val MIN = 100L * 1000

    /** Groupes de chemins de même taille (candidats), les plus lourds d'abord. */
    fun candidates(files: List<Pair<String, Long>>): List<List<String>> =
        files.filter { it.second >= MIN }.groupBy { it.second }.filterValues { it.size > 1 }
            .entries.sortedByDescending { it.key }.map { e -> e.value.map { it.first } }

    /** Parmi des candidats, ceux de même empreinte ([hash] peut renvoyer null : fichier illisible, ignoré). */
    fun confirm(group: List<String>, hash: (String) -> String?): List<List<String>> =
        group.mapNotNull { p -> hash(p)?.let { p to it } }.groupBy({ it.second }, { it.first })
            .values.filter { it.size > 1 }.map { it.sorted() }
}

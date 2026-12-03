package fr.galerie.data

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** Une photo ou une vidéo du MediaStore. [date] en millisecondes (prise de vue, sinon modification). */
data class Media(
    val id: Long,
    val video: Boolean,
    val mime: String,
    val name: String,
    val bucketId: Long,
    val bucket: String,
    val date: Long,
    val size: Long,
    val width: Int,
    val height: Int,
    /** Vidéos : durée en ms. */
    val duration: Long = 0,
    /** Photos : rotation indiquée par le MediaStore (0, 90, 180, 270). */
    val orientation: Int = 0,
    /** Chemin du fichier (déprécié par Android mais encore fourni) ; sert à la corbeille avant Android 11. */
    val path: String? = null,
    /** Android 10+ : dossier relatif (« DCIM/Camera/ »). */
    val relPath: String? = null,
) {
    /** Unique même entre photos et vidéos. */
    val key: String get() = (if (video) "v" else "i") + id
}

/** Un dossier de photos (« bucket » du MediaStore). */
data class Album(val id: Long, val name: String, val cover: Media, val count: Int, val latest: Long)

/** Ligne de la grille : en-tête de jour ou vignette. [index] = position dans la liste des médias. */
sealed class Row {
    data class Header(val label: String, val day: Int) : Row()
    data class Item(val media: Media, val index: Int) : Row()
}

/** Regroupements et libellés : Kotlin pur, testé sur JVM. */
object Grouping {
    private val MONTHS = arrayOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
    private val DAYS = arrayOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")

    private fun cal(ms: Long, tz: TimeZone) = Calendar.getInstance(tz, Locale.FRANCE).apply { timeInMillis = ms }

    /** AAAAMMJJ du jour de [ms]. */
    fun dayKey(ms: Long, tz: TimeZone = TimeZone.getDefault()): Int {
        val c = cal(ms, tz)
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }

    /** « Aujourd'hui », « Hier », « Lundi 1 décembre », ou « 1 décembre 2025 » une autre année. */
    fun dayLabel(ms: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val d = dayKey(ms, tz)
        if (d == dayKey(now, tz)) return "Aujourd'hui"
        if (d == dayKey(cal(now, tz).apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis, tz)) return "Hier"
        val c = cal(ms, tz)
        val day = c.get(Calendar.DAY_OF_MONTH)
        val month = MONTHS[c.get(Calendar.MONTH)]
        return if (c.get(Calendar.YEAR) == cal(now, tz).get(Calendar.YEAR)) {
            DAYS[c.get(Calendar.DAY_OF_WEEK) - 1].replaceFirstChar { it.uppercase() } + " $day $month"
        } else {
            "$day $month ${c.get(Calendar.YEAR)}"
        }
    }

    /** Médias déjà triés du plus récent au plus ancien → en-têtes de jour + vignettes. */
    fun byDay(items: List<Media>, now: Long, tz: TimeZone = TimeZone.getDefault()): List<Row> {
        val rows = ArrayList<Row>(items.size + items.size / 4)
        var last = -1
        items.forEachIndexed { i, m ->
            val d = dayKey(m.date, tz)
            if (d != last) {
                rows += Row.Header(dayLabel(m.date, now, tz), d)
                last = d
            }
            rows += Row.Item(m, i)
        }
        return rows
    }

    /** Du plus récent au plus ancien ; à date égale, l'ordre d'identifiant (stable). */
    fun sort(items: List<Media>): List<Media> = items.sortedWith(compareByDescending<Media> { it.date }.thenByDescending { it.id })

    private fun isCamera(m: Media) = m.relPath?.startsWith("DCIM/Camera", true) == true ||
        m.path?.contains("/DCIM/Camera/", true) == true

    private fun isScreenshots(m: Media) = m.bucket.equals("Screenshots", true) || m.bucket.equals("Captures d'écran", true)

    /** Nom affiché d'un dossier : les noms anglais courants sont traduits. */
    fun albumName(bucket: String): String = when (bucket.lowercase()) {
        "camera" -> "Appareil photo"
        "screenshots" -> "Captures d'écran"
        "download", "downloads" -> "Téléchargements"
        "pictures" -> "Images"
        "movies" -> "Vidéos"
        "" -> "Sans dossier"
        else -> bucket
    }

    /** Albums : Appareil photo, puis Captures d'écran, puis les autres du plus récent au plus ancien. */
    fun albums(items: List<Media>): List<Album> {
        val groups = LinkedHashMap<Long, MutableList<Media>>()
        sort(items).forEach { groups.getOrPut(it.bucketId) { mutableListOf() } += it }
        val albums = groups.map { (id, list) -> Album(id, albumName(list.first().bucket), list.first(), list.size, list.first().date) }
        fun rank(a: Album): Int {
            val m = groups[a.id]!!
            return when {
                m.any { isCamera(it) } -> 0
                m.any { isScreenshots(it) } -> 1
                else -> 2
            }
        }
        return albums.sortedWith(compareBy<Album> { rank(it) }.thenByDescending { it.latest })
    }

    /** « 1:05 » ou « 1:02:03 ». */
    fun duration(ms: Long): String {
        val s = (ms + 500) / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** Nom de la copie retouchée : « IMG_1234_modifiee.jpg », puis « _modifiee_2 »… si elle existe déjà. */
    fun editedName(original: String, exists: (String) -> Boolean): String {
        val base = original.substringBeforeLast('.').ifBlank { "photo" }
        var name = "${base}_modifiee.jpg"
        var n = 2
        while (exists(name)) name = "${base}_modifiee_${n++}.jpg"
        return name
    }

    /** « 2 photos et 1 vidéo », « 3 éléments »… pour les messages. */
    fun count(items: List<Media>): String {
        val v = items.count { it.video }
        val p = items.size - v
        fun n(c: Int, one: String, many: String) = if (c == 1) "1 $one" else "$c $many"
        return when {
            v == 0 -> n(p, "photo", "photos")
            p == 0 -> n(v, "vidéo", "vidéos")
            else -> n(p, "photo", "photos") + " et " + n(v, "vidéo", "vidéos")
        }
    }
}

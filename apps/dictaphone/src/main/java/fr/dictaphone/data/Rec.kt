package fr.dictaphone.data

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.sqrt

/**
 * Un enregistrement. Ses fichiers portent sa clé ([key]) : `<key>.m4a` (le son) et `<key>.wave`
 * (la forme d'onde, un octet tous les [Wave.STEP_MS]).
 */
data class Rec(
    val id: Long,
    val key: String,
    val name: String,
    val created: Long,
    val durationMs: Long,
    val size: Long,
    val trashedAt: Long = 0,
)

/** Durées, tailles, dates et noms, en français. */
object Fmt {
    private val MONTHS = arrayOf("janv.", "févr.", "mars", "avr.", "mai", "juin", "juil.", "août", "sept.", "oct.", "nov.", "déc.")

    /** « 0:42 », « 12:05 », « 1:02:09 ». */
    fun duration(ms: Long): String {
        val s = maxOf(0L, ms) / 1000
        val h = s / 3600
        val m = s / 60 % 60
        val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    /** « 480 ko », « 3,2 Mo », « 1,1 Go ». */
    fun size(bytes: Long): String = when {
        bytes < 1000 * 1000 -> "${maxOf(1L, (bytes + 500) / 1000)} ko"
        bytes < 1000L * 1000 * 1000 -> "%.1f Mo".format(bytes / 1e6).replace('.', ',')
        else -> "%.1f Go".format(bytes / 1e9).replace('.', ',')
    }

    private fun cal(ms: Long, tz: TimeZone) = Calendar.getInstance(tz).apply { timeInMillis = ms }
    private fun hm(c: Calendar) = "%d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    private fun dayKey(c: Calendar) = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)

    /** Nom donné à un nouvel enregistrement : « Enregistrement du 5 déc. à 10:34 ». */
    fun defaultName(ms: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = cal(ms, tz)
        val day = c.get(Calendar.DAY_OF_MONTH).let { if (it == 1) "1er" else "$it" }
        return "Enregistrement du $day ${MONTHS[c.get(Calendar.MONTH)]} à ${hm(c)}"
    }

    /** Date d'une ligne : « Aujourd'hui, 10:34 », « Hier, 18:02 », « 5 déc., 9:15 », « 5 déc. 2025, 9:15 ». */
    fun date(ms: Long, now: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = cal(ms, tz)
        val n = cal(now, tz)
        val y = cal(now, tz).apply { add(Calendar.DAY_OF_YEAR, -1) }
        val day = when (dayKey(c)) {
            dayKey(n) -> "Aujourd'hui"
            dayKey(y) -> "Hier"
            else -> {
                val d = "${c.get(Calendar.DAY_OF_MONTH).let { if (it == 1) "1er" else "$it" }} ${MONTHS[c.get(Calendar.MONTH)]}"
                if (c.get(Calendar.YEAR) == n.get(Calendar.YEAR)) d else "$d ${c.get(Calendar.YEAR)}"
            }
        }
        return "$day, ${hm(c)}"
    }

    /** Nom du fichier partagé ou exporté : le nom de l'enregistrement, sans caractère interdit. */
    fun fileName(name: String): String {
        val clean = name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.').take(80).trim()
        return clean.ifEmpty { "Enregistrement" } + ".m4a"
    }
}

/** Forme d'onde : un octet (0-255) par tranche de [STEP_MS]. */
object Wave {
    const val STEP_MS = 100

    /** Crête d'une tranche (0-32767) → niveau 0-255, en racine carrée pour que la voix basse reste visible. */
    fun level(peak: Int): Int {
        val f = peak.coerceIn(0, 32767) / 32767.0
        return (sqrt(f) * 255 + 0.5).toInt().coerceIn(0, 255)
    }

    /** La partie entre [fromMs] et [toMs] (pour un enregistrement coupé). */
    fun slice(wave: ByteArray, fromMs: Long, toMs: Long): ByteArray {
        val a = (fromMs / STEP_MS).toInt().coerceIn(0, wave.size)
        val b = ((toMs + STEP_MS - 1) / STEP_MS).toInt().coerceIn(a, wave.size)
        return wave.copyOfRange(a, b)
    }

    /** [n] barres de 0 à 1 (la plus haute crête de chaque groupe). */
    fun bars(wave: ByteArray, size: Int, n: Int): FloatArray {
        val out = FloatArray(maxOf(0, n))
        if (size <= 0 || n <= 0) return out
        for (i in 0 until n) {
            val a = (i.toLong() * size / n).toInt()
            val b = maxOf(a + 1, ((i + 1).toLong() * size / n).toInt()).coerceAtMost(size)
            var m = 0
            for (k in a until b) m = maxOf(m, wave[k].toInt() and 0xFF)
            out[i] = m / 255f
        }
        return out
    }
}

/** En-tête ADTS d'une trame AAC-LC : le fichier en cours reste lisible même s'il est coupé net. */
object Adts {
    /** Indices de fréquence de la norme (44 100 Hz = 4). */
    private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

    fun rateIndex(rate: Int): Int = RATES.indexOf(rate).also { require(it >= 0) { "Fréquence non prise en charge : $rate" } }

    /** Écrit les 7 octets d'en-tête dans [out] pour une trame de [frameLen] octets (en-tête compris). */
    fun header(out: ByteArray, frameLen: Int, rate: Int, channels: Int) {
        val profile = 2 // AAC LC
        val idx = rateIndex(rate)
        out[0] = 0xFF.toByte()
        out[1] = 0xF1.toByte() // MPEG-4, sans CRC
        out[2] = (((profile - 1) shl 6) + (idx shl 2) + (channels shr 2)).toByte()
        out[3] = (((channels and 3) shl 6) + (frameLen shr 11)).toByte()
        out[4] = ((frameLen and 0x7FF) shr 3).toByte()
        out[5] = (((frameLen and 7) shl 5) + 0x1F).toByte()
        out[6] = 0xFC.toByte()
    }
}

/** Corbeille : 30 jours, puis suppression. */
object Trash {
    const val DAYS = 30
    private const val DAY_MS = 24L * 3600 * 1000

    fun expired(trashedAt: Long, now: Long) = trashedAt > 0 && now - trashedAt >= DAYS * DAY_MS

    /** Jours restants avant la suppression (au moins 1). */
    fun daysLeft(trashedAt: Long, now: Long): Int =
        maxOf(1, DAYS - ((now - trashedAt) / DAY_MS).toInt())
}

/** Couper le début ou la fin. */
object Trim {
    /** Un extrait d'au moins une demi-seconde. */
    const val MIN_MS = 500L

    fun valid(fromMs: Long, toMs: Long, durationMs: Long) =
        fromMs >= 0 && toMs <= durationMs && toMs - fromMs >= MIN_MS && (fromMs > 0 || toMs < durationMs)

    /** Nom d'une copie coupée. */
    fun copyName(name: String) = if (name.endsWith(" (extrait)")) name else "$name (extrait)"
}

package fr.photo.data

import java.util.Calendar
import kotlin.math.roundToInt

/** Noms de fichiers et libellés. Kotlin pur. */
object Fmt {
    private fun two(n: Int) = n.toString().padStart(2, '0')

    /** IMG_20261205_143012.jpg, comme la plupart des appareils photo. */
    fun name(prefix: String, ms: Long, ext: String): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        return "${prefix}_${c.get(Calendar.YEAR)}${two(c.get(Calendar.MONTH) + 1)}${two(c.get(Calendar.DAY_OF_MONTH))}_" +
            "${two(c.get(Calendar.HOUR_OF_DAY))}${two(c.get(Calendar.MINUTE))}${two(c.get(Calendar.SECOND))}.$ext"
    }

    /** Durée d'enregistrement : 0:05, 12:34, 1:02:03. */
    fun duration(ms: Long): String {
        val s = (ms / 1000).toInt()
        return if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}" else "${s / 60}:${two(s % 60)}"
    }

    /** Zoom affiché : 1×, 1,5×, 10×. */
    fun zoom(ratio: Float): String {
        val r = (ratio * 10).roundToInt() / 10f
        return if (r % 1f == 0f || r >= 10f) "${r.roundToInt()}×" else "${r.toString().replace('.', ',')}×"
    }

    /** Correction d'exposition : 0, +0,7, −1,3 (en IL). */
    fun ev(value: Float): String {
        val r = (value * 10).roundToInt() / 10f
        return when {
            r == 0f -> "0"
            r > 0 -> "+" + r.toString().replace('.', ',').removeSuffix(",0")
            else -> "−" + (-r).toString().replace('.', ',').removeSuffix(",0")
        }
    }
}

/** Format des photos : rapport largeur / hauteur en portrait. */
enum class Ratio(val label: String, val w: Int, val h: Int) {
    R4_3("4:3", 3, 4), R16_9("16:9", 9, 16), R1_1("1:1", 1, 1);

    fun next() = entries[(ordinal + 1) % entries.size]
}

enum class Flash { AUTO, ON, OFF;
    fun next() = when (this) { AUTO -> ON; ON -> OFF; OFF -> AUTO }
}

/** Minuteur avant la photo, en secondes. */
object Timer {
    val STEPS = listOf(0, 3, 10)
    fun next(s: Int) = STEPS[(STEPS.indexOf(s).coerceAtLeast(0) + 1) % STEPS.size]
}

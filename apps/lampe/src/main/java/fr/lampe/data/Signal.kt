package fr.lampe.data

/** Clignotements : SOS en morse et stroboscope. Durées en millisecondes, en commençant par « allumé ». */
object Signal {
    /** Durée d'un point (« dit »). */
    const val UNIT_MS = 200L

    private val MORSE = mapOf(
        'A' to ".-", 'B' to "-...", 'C' to "-.-.", 'D' to "-..", 'E' to ".", 'F' to "..-.", 'G' to "--.", 'H' to "....",
        'I' to "..", 'J' to ".---", 'K' to "-.-", 'L' to ".-..", 'M' to "--", 'N' to "-.", 'O' to "---", 'P' to ".--.",
        'Q' to "--.-", 'R' to ".-.", 'S' to "...", 'T' to "-", 'U' to "..-", 'V' to "...-", 'W' to ".--", 'X' to "-..-",
        'Y' to "-.--", 'Z' to "--..",
    )

    /**
     * Allumé/éteint alternés pour [text] en morse : point 1 unité, trait 3, entre deux signes 1,
     * entre deux lettres 3, entre deux mots 7 (et 7 avant de recommencer).
     */
    fun morse(text: String, unit: Long = UNIT_MS): List<Long> {
        val out = ArrayList<Long>()
        val words = text.uppercase().split(' ').filter { it.isNotEmpty() }
        for ((w, word) in words.withIndex()) {
            val letters = word.mapNotNull { MORSE[it] }
            for ((l, code) in letters.withIndex()) {
                for ((s, c) in code.withIndex()) {
                    out += if (c == '.') unit else 3 * unit
                    if (s < code.lastIndex) out += unit
                }
                if (l < letters.lastIndex) out += 3 * unit
            }
            if (w < words.lastIndex) out += 7 * unit
        }
        if (out.isNotEmpty()) out += 7 * unit
        return out
    }

    val SOS: List<Long> get() = morse("SOS")

    /** Stroboscope : moitié allumé, moitié éteint, à [hz] éclairs par seconde ([MIN_HZ] à [MAX_HZ]). */
    fun strobe(hz: Int): List<Long> {
        val period = 1000L / hz.coerceIn(MIN_HZ, MAX_HZ)
        return listOf(period / 2, period - period / 2)
    }

    /** Vitesses proposées, en éclairs par seconde : au-delà de 10, un flash de téléphone ne suit plus. */
    val SPEEDS = (1..10).toList()
    val MIN_HZ = SPEEDS.first()
    val MAX_HZ = SPEEDS.last()

    /** Cran le plus proche de [hz]. */
    fun speedIndex(hz: Int): Int = SPEEDS.indices.minBy { kotlin.math.abs(SPEEDS[it] - hz) }
}

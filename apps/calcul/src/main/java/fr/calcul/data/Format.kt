package fr.calcul.data

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs

/** Nombres à la française : virgule décimale, espaces entre milliers. Kotlin pur, testé sur JVM. */
object Format {
    /** Espace insécable entre les milliers. */
    const val SEP = ' '

    private const val DIGITS = 12

    /** « 1 234,5 », « 0,3 » (et non 0,30000000000000004), « 1,234E15 » pour les très grands ou très petits. */
    fun number(x: Double, group: Boolean = true): String {
        if (x.isNaN() || x.isInfinite()) return "Erreur"
        if (x == 0.0) return "0"
        val a = abs(x)
        val bd = BigDecimal(x).round(MathContext(DIGITS))
        if (a >= 1e15 || a < 1e-9) {
            val exp = bd.precision() - bd.scale() - 1
            val mantissa = bd.movePointLeft(exp).stripTrailingZeros().toPlainString()
            return mantissa.replace('-', '−').replace('.', ',') + "E" + exp.toString().replace('-', '−')
        }
        val plain = bd.stripTrailingZeros().toPlainString()
        val neg = plain.startsWith("-")
        val body = plain.removePrefix("-")
        val int = body.substringBefore('.')
        val dec = body.substringAfter('.', "")
        val g = if (group) groupThousands(int) else int
        return (if (neg) "−" else "") + g + (if (dec.isEmpty()) "" else ",$dec")
    }

    /** Nombre prêt à être repris dans une expression : sans espaces. */
    fun plain(x: Double) = number(x, group = false)

    fun groupThousands(int: String): String {
        if (int.length <= 4) return int // « 2026 » reste groupé d'un bloc, comme en typographie française
        val sb = StringBuilder()
        int.forEachIndexed { i, c ->
            if (i > 0 && (int.length - i) % 3 == 0) sb.append(SEP)
            sb.append(c)
        }
        return sb.toString()
    }

    /** Expression affichée : les parties entières des nombres groupées par milliers. */
    fun expression(e: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < e.length) {
            val c = e[i]
            val prev = e.getOrNull(i - 1)
            val inExponent = prev == 'E' || (prev == '−' && e.getOrNull(i - 2) == 'E')
            // Début de la partie entière d'un nombre (pas après une virgule, ni dans un exposant).
            if (c.isDigit() && prev?.isDigit() != true && prev != ',' && !inExponent) {
                var j = i
                while (j < e.length && e[j].isDigit()) j++
                sb.append(groupThousands(e.substring(i, j)))
                i = j
                if (i < e.length && e[i] == ',') {
                    var k = i + 1
                    while (k < e.length && e[k].isDigit()) k++
                    sb.append(e, i, k)
                    i = k
                }
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /** Saisie libre (« 1 234,5 », « 1234.5 », « -3 ») → nombre, ou null. */
    fun parse(text: String): Double? {
        val t = text.trim().replace(SEP.toString(), "").replace(" ", "").replace(' '.toString(), "")
            .replace(',', '.').replace('−', '-')
        if (t.isEmpty() || t == "-" || t == ".") return null
        return t.toDoubleOrNull()
    }
}

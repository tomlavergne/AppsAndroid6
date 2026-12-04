package fr.calcul.data

import kotlin.math.PI
import kotlin.math.E
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Calcul impossible ; [message] est affiché tel quel. */
class CalcException(message: String) : Exception(message)

/**
 * Évalue une expression telle qu'elle s'affiche : « 2+3×(4−1) », « 100+20% », « sin(30) », « 2π », « √9 », « 5! », « 3² ».
 * Signes : + − × ÷ ^, virgule décimale. Parenthèses fermantes facultatives en fin d'expression.
 * Multiplication implicite (« 2π », « 3(1+1) »). Pourcentage façon calculette : « 100+20% » = 120, « 100×20% » = 20.
 * Kotlin pur, testé sur JVM.
 */
object Engine {
    const val OPS = "+−×÷^"
    val FUNCS = listOf("asin", "acos", "atan", "sin", "cos", "tan", "ln", "log")

    fun eval(expr: String, degrees: Boolean): Double {
        if (expr.isBlank()) throw CalcException("Expression vide")
        return Parser(expr, degrees).parse()
    }

    /**
     * Résultat affiché pendant la saisie : l'expression sans ce qui est encore incomplet à la fin
     * (opérateur, parenthèse ouverte, fonction). Null si ce n'est qu'un nombre, ou si le calcul échoue.
     */
    fun preview(expr: String, degrees: Boolean): Double? {
        val e = trimIncomplete(expr)
        if (e.isEmpty() || isPlainNumber(e)) return null
        return runCatching { eval(e, degrees) }.getOrNull()
    }

    fun trimIncomplete(expr: String): String {
        var e = expr
        while (e.isNotEmpty()) {
            val f = FUNCS.firstOrNull { e.endsWith("$it(") }
            e = when {
                f != null -> e.dropLast(f.length + 1)
                e.last() in OPS || e.last() == '(' || e.last() == '√' || e.last() == ',' -> e.dropLast(1)
                else -> return e
            }
        }
        return e
    }

    private fun isPlainNumber(e: String) = Regex("−?[0-9]+(,[0-9]*)?(E−?[0-9]+)?").matches(e)

    private class Parser(val s: String, val deg: Boolean) {
        var i = 0

        /** Valeur, et « c'est un pourcentage seul » pour la règle 100+20%. */
        class V(val v: Double, val pct: Boolean = false)

        fun parse(): Double {
            val v = add().v
            while (peek() == ')') i++ // parenthèse fermante en trop : tolérée
            if (i < s.length) throw CalcException("Expression incorrecte")
            if (v.isNaN()) throw CalcException("Résultat indéfini")
            if (v.isInfinite()) throw CalcException("Nombre trop grand")
            return if (v == 0.0) 0.0 else v // pas de « −0 »
        }

        fun peek(): Char = if (i < s.length) s[i] else '\u0000'

        fun add(): V {
            var l = mul()
            while (true) {
                val op = peek()
                if (op != '+' && op != '−') return l
                i++
                val r = mul()
                val rv = if (r.pct) l.v * r.v else r.v
                l = V(if (op == '+') l.v + rv else l.v - rv)
            }
        }

        fun mul(): V {
            var l = unary()
            while (true) {
                val c = peek()
                when {
                    c == '×' -> { i++; l = V(l.v * unary().v) }
                    c == '÷' -> {
                        i++
                        val r = unary().v
                        if (r == 0.0) throw CalcException("Division par zéro")
                        l = V(l.v / r)
                    }
                    startsPrimary(c) -> l = V(l.v * unary().v) // multiplication implicite
                    else -> return l
                }
            }
        }

        fun unary(): V = when (peek()) {
            '−' -> { i++; V(-unary().v) }
            '+' -> { i++; unary() }
            else -> pow()
        }

        fun pow(): V {
            val base = postfix()
            if (peek() != '^') return base
            i++
            val exp = unary().v
            val r = base.v.pow(exp)
            if (r.isNaN()) throw CalcException("Puissance impossible")
            return V(r)
        }

        fun postfix(): V {
            var v = primary()
            while (true) {
                v = when (peek()) {
                    '%' -> { i++; V(v.v / 100, pct = true) }
                    '!' -> { i++; V(factorial(v.v)) }
                    '²' -> { i++; V(v.v * v.v) }
                    else -> return v
                }
            }
        }

        fun startsPrimary(c: Char) = c.isDigit() || c == ',' || c == '(' || c == 'π' || c == 'e' || c == '√' ||
            FUNCS.any { s.startsWith(it, i) }

        fun primary(): V {
            val c = peek()
            when {
                c.isDigit() || c == ',' -> return V(number())
                c == 'π' -> { i++; return V(PI) }
                c == '(' -> {
                    i++
                    val v = add()
                    if (peek() == ')') i++ else if (i < s.length) throw CalcException("Parenthèse manquante")
                    return V(v.v)
                }
                c == '√' -> {
                    i++
                    if (i >= s.length) throw CalcException("Expression incomplète")
                    val v = postfix().v
                    if (v < 0) throw CalcException("Racine d'un nombre négatif")
                    return V(sqrt(v))
                }
            }
            val f = FUNCS.firstOrNull { s.startsWith(it, i) }
            if (f != null) {
                i += f.length
                if (peek() != '(') throw CalcException("Parenthèse manquante")
                i++
                if (i >= s.length) throw CalcException("Expression incomplète")
                val arg = add().v
                if (peek() == ')') i++ else if (i < s.length) throw CalcException("Parenthèse manquante")
                return V(apply(f, arg))
            }
            if (c == 'e') { i++; return V(E) }
            throw CalcException(if (i >= s.length) "Expression incomplète" else "Expression incorrecte")
        }

        fun number(): Double {
            val start = i
            while (peek().isDigit() || peek() == ',') i++
            if (peek() == 'E') {
                i++
                if (peek() == '−') i++
                while (peek().isDigit()) i++
            }
            val txt = s.substring(start, i).replace(',', '.').replace('−', '-')
            if (txt.count { it == '.' } > 1) throw CalcException("Nombre incorrect")
            return txt.toDoubleOrNull() ?: throw CalcException("Nombre incorrect")
        }

        fun apply(f: String, x: Double): Double = when (f) {
            "sin" -> trig(x, ::sin, 0)
            "cos" -> trig(x, ::cos, 1)
            "tan" -> trig(x, ::tan, 2)
            "asin" -> { inRange(x); fromRad(asin(x)) }
            "acos" -> { inRange(x); fromRad(acos(x)) }
            "atan" -> fromRad(atan(x))
            "ln" -> { positive(x); ln(x) }
            "log" -> { positive(x); log10(x) }
            else -> throw CalcException("Fonction inconnue")
        }

        fun fromRad(r: Double) = if (deg) r * 180 / PI else r

        /** En degrés, les multiples de 90° donnent des valeurs exactes (sin 180 = 0, tan 90 impossible). */
        fun trig(x: Double, fn: (Double) -> Double, kind: Int): Double {
            if (deg && x == floor(x) && abs(x) < 1e15 && (x % 90.0) == 0.0) {
                val q = (((x / 90).toLong() % 4) + 4) % 4
                return when (kind) {
                    0 -> doubleArrayOf(0.0, 1.0, 0.0, -1.0)[q.toInt()]
                    1 -> doubleArrayOf(1.0, 0.0, -1.0, 0.0)[q.toInt()]
                    else -> if (q % 2 == 1L) throw CalcException("Tangente infinie") else 0.0
                }
            }
            return fn(if (deg) x * PI / 180 else x)
        }

        fun inRange(x: Double) { if (x < -1 || x > 1) throw CalcException("Hors de [−1 ; 1]") }
        fun positive(x: Double) { if (x <= 0) throw CalcException("Logarithme d'un nombre ≤ 0") }

        fun factorial(x: Double): Double {
            if (x < 0 || x != floor(x)) throw CalcException("Factorielle d'un entier positif seulement")
            if (x > 170) throw CalcException("Nombre trop grand")
            var r = 1.0
            for (k in 2..x.toInt()) r *= k
            return r
        }
    }
}

package fr.calcul.data

/**
 * Règles de saisie au clavier : chaque touche transforme l'expression affichée.
 * Kotlin pur, testé sur JVM.
 */
object Input {
    const val MAX = 200

    private val FUNC_TOKENS = Engine.FUNCS.map { "$it(" }

    /** Après un nombre, une constante, une parenthèse fermante ou un suffixe : une valeur est complète. */
    private fun endsValue(e: String) = e.isNotEmpty() && (e.last().isDigit() || e.last() in ")πe%!²")

    /** Le nombre en cours de saisie à la fin (chiffres et virgule). */
    private fun lastNumber(e: String): String = e.takeLastWhile { it.isDigit() || it == ',' }

    private fun guard(old: String, new: String) = if (new.length > MAX) old else new

    fun digit(e: String, d: Char): String {
        val n = lastNumber(e)
        // « 0 » seul puis « 5 » : on remplace le zéro.
        if (n == "0") return guard(e, e.dropLast(1) + d)
        return guard(e, e + d)
    }

    fun comma(e: String): String {
        val n = lastNumber(e)
        if (',' in n) return e
        return guard(e, if (n.isEmpty()) e + (if (endsValue(e)) "×0," else "0,") else "$e,")
    }

    fun operator(e: String, o: Char): String {
        if (e.isEmpty()) return if (o == '−') "−" else e
        var base = e
        if (base.last() == ',') base = base.dropLast(1)
        val last = base.lastOrNull() ?: return e
        return when {
            // « × − » : nombre négatif après une multiplication, une division ou une puissance.
            last in "×÷^" && o == '−' -> guard(e, base + o)
            last in Engine.OPS -> {
                var b = base
                while (b.isNotEmpty() && b.last() in Engine.OPS) b = b.dropLast(1)
                if (b.isEmpty() || b.last() == '(') (if (o == '−') b + o else b.ifEmpty { e }) else b + o
            }
            last == '(' || last == '√' -> if (o == '−') guard(e, base + o) else e
            else -> guard(e, base + o)
        }
    }

    /** « % », « ! », « ² » : seulement derrière une valeur. */
    fun postfix(e: String, p: Char): String = if (endsValue(e)) guard(e, e + p) else e

    /** sin(, ln(… ; derrière une valeur, la multiplication est implicite. */
    fun function(e: String, name: String): String = guard(e, "$e$name(")

    /** π, e ou √. */
    fun symbol(e: String, s: Char): String = guard(e, e + s)

    /** Parenthèse intelligente : ferme s'il y en a une ouverte et qu'une valeur précède, sinon ouvre. */
    fun paren(e: String): String {
        val open = e.count { it == '(' } - e.count { it == ')' }
        return guard(e, if (open > 0 && endsValue(e)) "$e)" else "$e(")
    }

    fun back(e: String): String {
        val f = FUNC_TOKENS.firstOrNull { e.endsWith(it) }
        return if (f != null) e.dropLast(f.length) else e.dropLast(1)
    }

    /**
     * Insère un nombre déjà calculé (mémoire, historique) : multiplication si une valeur précède,
     * parenthèses s'il est négatif au milieu d'une expression.
     */
    fun insertNumber(e: String, number: String): String {
        val neg = number.startsWith('−')
        return guard(e, when {
            e.isEmpty() -> number
            endsValue(e) -> e + "×" + if (neg) "($number)" else number
            neg && e.last() != '(' && e.last() !in "×÷^" -> "$e($number)"
            else -> e + number
        })
    }

    /** Nombre de parenthèses encore ouvertes (pour les afficher en gris). */
    fun openParens(e: String) = (e.count { it == '(' } - e.count { it == ')' }).coerceAtLeast(0)
}

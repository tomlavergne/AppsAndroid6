package fr.telephone.data

import java.text.Normalizer

/**
 * Recherche T9 depuis le clavier : 2 = abc, 3 = def… « 5366 » trouve « Jean », « 52 » trouve
 * « Jean-Baptiste » par ses initiales, « 0612 » trouve le 06 12 34 56 78. Kotlin pur.
 */
object T9 {
    private val KEYS = mapOf(
        '2' to "abc", '3' to "def", '4' to "ghi", '5' to "jkl", '6' to "mno", '7' to "pqrs", '8' to "tuv", '9' to "wxyz",
    )
    private val DIGIT = buildMap { KEYS.forEach { (d, letters) -> letters.forEach { put(it, d) } } }

    private fun fold(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        .replace("œ", "oe").replace("æ", "ae")

    /** Mots du nom traduits en chiffres : « Jean-Paul » → [5326, 7285]. */
    fun words(name: String): List<String> =
        fold(name).split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
            .map { w -> w.map { DIGIT[it] ?: it }.joinToString("") }

    fun matchesName(name: String, digits: String): Boolean {
        if (digits.isEmpty() || digits.any { !it.isDigit() }) return false
        val w = words(name)
        // Début d'un mot, éventuellement suivi des mots suivants (« jeanpaul »).
        for (i in w.indices) if (w.drop(i).joinToString("").startsWith(digits)) return true
        val initials = w.map { it[0] }.joinToString("")
        return digits.length >= 2 && initials.startsWith(digits)
    }

    /** Morceau de numéro, sous sa forme internationale ou française (06…). */
    fun matchesNumber(number: String, typed: String): Boolean {
        val d = typed.filter { it.isDigit() }
        if (d.length < 2) return false
        return listOf(number, Phone.normalize(number), Phone.display(number)).any { f -> f.filter { it.isDigit() }.contains(d) }
    }
}

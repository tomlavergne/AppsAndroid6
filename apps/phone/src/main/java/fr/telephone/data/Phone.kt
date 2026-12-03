package fr.telephone.data

/**
 * Numéros de téléphone : nettoyage, comparaison et affichage, avec les règles françaises par
 * défaut (06… ⇄ +336…). Kotlin pur, testé sur JVM.
 */
object Phone {
    /**
     * Garde les chiffres et le + initial ; 00… devient +… ; un numéro français à 10 chiffres
     * (0X…) devient +33X…. Les expéditeurs alphanumériques (« BANQUE ») restent tels quels.
     */
    fun normalize(raw: String): String {
        val t = raw.trim()
        if (t.any { it.isLetter() } || '@' in t) return t
        val digits = t.filter { it.isDigit() }
        if (digits.isEmpty()) return t
        return when {
            t.startsWith("+") -> "+$digits"
            digits.startsWith("00") && digits.length > 6 -> "+" + digits.substring(2)
            digits.length == 10 && digits[0] == '0' && digits[1] != '0' -> "+33" + digits.substring(1)
            else -> digits
        }
    }

    /** Même numéro, quelle que soit l'écriture (comparaison sur les 9 derniers chiffres). */
    fun same(a: String, b: String): Boolean {
        val na = normalize(a)
        val nb = normalize(b)
        if (na.equals(nb, ignoreCase = true)) return true
        val da = na.filter(Char::isDigit)
        val db = nb.filter(Char::isDigit)
        return da.length >= 9 && db.length >= 9 && na.none { it.isLetter() } && nb.none { it.isLetter() } &&
            da.takeLast(9) == db.takeLast(9)
    }

    /** +33612345678 → « 06 12 34 56 78 » ; les autres numéros restent tels quels. */
    fun display(raw: String): String {
        val n = normalize(raw)
        if (n.startsWith("+33") && n.length == 12) return ("0" + n.substring(3)).chunked(2).joinToString(" ")
        return raw.trim()
    }

    /** Clé stable d'une conversation, indépendante des identifiants du téléphone (sauvegarde). */
    fun key(addresses: Collection<String>): String = addresses.map { normalize(it) }.distinct().sorted().joinToString(";")

    /** Partie d'un lien sms:/smsto: (« 06…;+33… ») → destinataires. */
    fun fromUri(schemeSpecific: String): List<String> =
        schemeSpecific.substringBefore('?').split(';', ',').map { it.trim() }.filter { it.isNotEmpty() }

    /** Saisie utilisable comme destinataire (numéro, court ou long). */
    fun isDialable(s: String): Boolean {
        val t = s.trim()
        return t.isNotEmpty() && t.all { it.isDigit() || it in "+ .-()" } && t.count { it.isDigit() } >= 3
    }
}

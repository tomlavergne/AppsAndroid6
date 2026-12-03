package fr.telephone.data

/** Décision de filtrage d'un appel entrant. Kotlin pur, testé sur JVM. */
object Screening {
    /**
     * Préfixes réservés au démarchage téléphonique en France métropolitaine (décision de l'Arcep,
     * en vigueur depuis 2023), sans le 0.
     */
    val TELEMARKETING = listOf("162", "163", "270", "271", "377", "378", "424", "425", "568", "569", "948", "949")

    enum class Verdict { ALLOW, BLOCKED, HIDDEN, TELEMARKETING, UNKNOWN }

    class Rules(val hidden: Boolean, val unknown: Boolean, val telemarketing: Boolean)

    fun isTelemarketing(number: String): Boolean {
        val n = Phone.normalize(number)
        if (!n.startsWith("+33")) return false
        val national = n.substring(3)
        return TELEMARKETING.any { national.startsWith(it) }
    }

    /**
     * [hidden] : numéro masqué ; [known] : dans les contacts ; [blocked] : dans la liste bloquée.
     * Un numéro masqué est aussi « inconnu ».
     */
    fun decide(number: String, hidden: Boolean, known: Boolean, blocked: Boolean, rules: Rules): Verdict = when {
        hidden || number.isBlank() -> if (rules.hidden || rules.unknown) Verdict.HIDDEN else Verdict.ALLOW
        blocked -> Verdict.BLOCKED
        known -> Verdict.ALLOW
        rules.telemarketing && isTelemarketing(number) -> Verdict.TELEMARKETING
        rules.unknown -> Verdict.UNKNOWN
        else -> Verdict.ALLOW
    }
}

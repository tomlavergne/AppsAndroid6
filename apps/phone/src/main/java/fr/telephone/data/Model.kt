package fr.telephone.data

/** Entrée du journal d'appels (CallLog.Calls). */
data class CallEntry(
    val id: Long,
    /** Vide pour un numéro masqué. */
    val number: String,
    /** Nom mis en cache par le système au moment de l'appel. */
    val cachedName: String?,
    val type: Int,
    /** En ms. */
    val date: Long,
    /** En secondes. */
    val duration: Long,
    /** Identifiant du compte (SIM), null si inconnu. */
    val account: String?,
) {
    val hidden get() = number.isBlank() || number.startsWith("-")

    companion object {
        // Valeurs de CallLog.Calls.TYPE, recopiées pour rester testable sur JVM.
        const val INCOMING = 1
        const val OUTGOING = 2
        const val MISSED = 3
        const val VOICEMAIL = 4
        const val REJECTED = 5
        const val BLOCKED = 6
        const val ANSWERED_EXTERNALLY = 7
    }
}

/** Appels successifs du même numéro le même jour, le plus récent en premier. */
class CallGroup(val calls: List<CallEntry>) {
    val last get() = calls.first()
    val number get() = last.number
    val count get() = calls.size
}

/** Contact du téléphone avec ses numéros. */
data class ContactEntry(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val starred: Boolean,
    val photo: String?,
    val numbers: List<Number>,
) {
    data class Number(val number: String, val label: String)
}

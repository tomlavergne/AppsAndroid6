package fr.contacts.data

/**
 * Valeur typée d'une fiche (numéro, e-mail, adresse, date). [type] reprend les constantes de
 * ContactsContract, recopiées dans [Types] pour rester testable sur JVM ; [label] sert au type
 * personnalisé (0). [id] : ligne existante de la base, 0 pour une nouvelle.
 */
data class Field(val value: String, val type: Int, val label: String? = null, val id: Long = 0)

/** Contenu modifiable d'un contact, indépendant d'Android (fiche, vCard, import). */
data class Card(
    var prefix: String = "",
    var given: String = "",
    var middle: String = "",
    var family: String = "",
    var suffix: String = "",
    var nickname: String = "",
    var company: String = "",
    var title: String = "",
    var note: String = "",
    val phones: MutableList<Field> = ArrayList(),
    val emails: MutableList<Field> = ArrayList(),
    val addresses: MutableList<Field> = ArrayList(),
    val websites: MutableList<Field> = ArrayList(),
    val events: MutableList<Field> = ArrayList(),
    /** Noms des groupes (vCard CATEGORIES). */
    val groups: MutableList<String> = ArrayList(),
    var photo: ByteArray? = null,
    var starred: Boolean = false,
    /** Nom complet tel que fourni (vCard FN) quand les parties manquent. */
    var formatted: String = "",
) {
    /** « Prénom Nom », sinon le nom formaté, sinon la société, sinon le premier numéro ou e-mail. */
    fun displayName(): String {
        val parts = listOf(prefix, given, middle, family, suffix).filter { it.isNotBlank() }.joinToString(" ")
        return parts.ifBlank { formatted }.ifBlank { nickname }.ifBlank { company }
            .ifBlank { phones.firstOrNull()?.value.orEmpty() }.ifBlank { emails.firstOrNull()?.value.orEmpty() }
    }

    fun isEmpty(): Boolean = displayName().isBlank() && note.isBlank() && addresses.isEmpty() && websites.isEmpty() && events.isEmpty()

    override fun equals(other: Any?) = other is Card && toString() == other.toString() && photo.contentEquals(other.photo)
    override fun hashCode() = toString().hashCode()
}

/** Constantes de ContactsContract.CommonDataKinds, recopiées pour les tests JVM. */
object Types {
    const val CUSTOM = 0

    const val PHONE_HOME = 1
    const val PHONE_MOBILE = 2
    const val PHONE_WORK = 3
    const val PHONE_FAX_WORK = 4
    const val PHONE_FAX_HOME = 5
    const val PHONE_OTHER = 7
    const val PHONE_MAIN = 12

    const val EMAIL_HOME = 1
    const val EMAIL_WORK = 2
    const val EMAIL_OTHER = 3
    const val EMAIL_MOBILE = 4

    const val POSTAL_HOME = 1
    const val POSTAL_WORK = 2
    const val POSTAL_OTHER = 3

    const val WEBSITE_HOMEPAGE = 1
    const val WEBSITE_OTHER = 7

    const val EVENT_ANNIVERSARY = 1
    const val EVENT_OTHER = 2
    const val EVENT_BIRTHDAY = 3

    val PHONES = listOf(PHONE_MOBILE to "Mobile", PHONE_HOME to "Domicile", PHONE_WORK to "Travail", PHONE_MAIN to "Principal",
        PHONE_FAX_WORK to "Fax travail", PHONE_FAX_HOME to "Fax domicile", PHONE_OTHER to "Autre")
    val EMAILS = listOf(EMAIL_HOME to "Personnel", EMAIL_WORK to "Travail", EMAIL_MOBILE to "Mobile", EMAIL_OTHER to "Autre")
    val ADDRESSES = listOf(POSTAL_HOME to "Domicile", POSTAL_WORK to "Travail", POSTAL_OTHER to "Autre")
    val EVENTS = listOf(EVENT_BIRTHDAY to "Anniversaire", EVENT_ANNIVERSARY to "Anniversaire de mariage", EVENT_OTHER to "Autre date")

    fun label(list: List<Pair<Int, String>>, f: Field): String =
        if (f.type == CUSTOM) f.label?.takeIf { it.isNotBlank() } ?: "Autre" else list.firstOrNull { it.first == f.type }?.second ?: "Autre"
}

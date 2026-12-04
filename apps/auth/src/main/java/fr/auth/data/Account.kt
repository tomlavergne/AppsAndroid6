package fr.auth.data

/** Codes TOTP ordinaires, ou codes Steam Guard (5 caractères). */
enum class Kind { TOTP, STEAM }

enum class Algo(val mac: String) {
    SHA1("HmacSHA1"), SHA256("HmacSHA256"), SHA512("HmacSHA512");

    companion object {
        fun of(name: String?): Algo = entries.firstOrNull { it.name.equals(name?.replace("-", ""), ignoreCase = true) } ?: SHA1
    }
}

/**
 * Un compte : [issuer] le service (« Proton »), [name] le compte chez lui (« alice@exemple.fr »),
 * [secret] la clé partagée (octets bruts).
 */
data class Account(
    val id: String,
    val issuer: String,
    val name: String,
    val secret: ByteArray,
    val kind: Kind = Kind.TOTP,
    val algo: Algo = Algo.SHA1,
    val digits: Int = 6,
    val period: Int = 30,
    val created: Long = 0,
) {
    /** Titre affiché : le service, sinon le compte. */
    val title get() = issuer.ifBlank { name.ifBlank { "Compte" } }

    /** Même clé et mêmes réglages : c'est le même compte (doublon à l'import). */
    fun sameAs(o: Account) = secret.contentEquals(o.secret) && kind == o.kind && algo == o.algo && digits == o.digits && period == o.period

    override fun equals(other: Any?) = other is Account && other.id == id && other.issuer == issuer && other.name == name && sameAs(other)
    override fun hashCode() = id.hashCode()
}

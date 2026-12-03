package fr.contacts.data

import android.accounts.AccountManager
import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.RawContacts

/** Compte où vit un contact ; type et nom null = le téléphone (compte local d'Android). */
data class AccountRef(val type: String?, val name: String?) {
    val key: String get() = if (type == null) "" else "$type\n${name.orEmpty()}"

    val isSim: Boolean get() = Accounts.isSim(type)

    fun label(): String = when {
        type == null || Accounts.isLocal(type) -> "Téléphone"
        type == "com.google" -> "Google · ${name.orEmpty()}"
        isSim -> "SIM" + (name?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }?.let { " $it" } ?: "")
        else -> name ?: type
    }

    companion object {
        val LOCAL = AccountRef(null, null)

        fun parse(key: String): AccountRef =
            if (key.isEmpty()) LOCAL else AccountRef(key.substringBefore('\n'), key.substringAfter('\n', "").ifEmpty { null })
    }
}

object Accounts {
    /** Contacts de la carte SIM, importés par certains téléphones : en lecture seule. */
    fun isSim(type: String?) = type != null && (type.contains("sim", true) || type.contains("icc", true) || type.contains("usim", true))

    /** Compte « téléphone » propre au fabricant (MediaTek, Samsung…). */
    fun isLocal(type: String?) = type != null && !isSim(type) && (type.contains("local", true) || type.contains("phone", true) || type.contains("device", true))

    /** Comptes où l'app peut enregistrer un contact : le téléphone, puis Google et les autres synchronisés. */
    @SuppressLint("MissingPermission")
    fun writable(ctx: Context): List<AccountRef> {
        val out = LinkedHashSet<AccountRef>()
        runCatching {
            ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME),
                "${RawContacts.DELETED}=0", null, null)?.use { c ->
                while (c.moveToNext()) {
                    val t = c.getString(0)
                    if (!isSim(t)) out += AccountRef(t, if (t == null) null else c.getString(1))
                }
            }
        }
        runCatching {
            val types = ContentResolver.getSyncAdapterTypes()
                .filter { it.authority == ContactsContract.AUTHORITY && it.supportsUploading() }.map { it.accountType }.toSet()
            AccountManager.get(ctx).accounts.filter { it.type in types && !isSim(it.type) }.forEach { out += AccountRef(it.type, it.name) }
        }
        // Un compte « téléphone » du fabricant remplace le compte local d'Android (même libellé sinon).
        val list = out.toMutableList()
        if (list.any { isLocal(it.type) }) list.remove(AccountRef.LOCAL) else if (AccountRef.LOCAL !in list) list.add(0, AccountRef.LOCAL)
        return list.sortedBy { if (it.type == null || isLocal(it.type)) 0 else 1 }
    }

    /** Compte par défaut réglé, s'il existe encore, sinon le premier. */
    fun default(ctx: Context, key: String): AccountRef {
        val all = writable(ctx)
        return all.firstOrNull { it.key == key } ?: all.first()
    }
}

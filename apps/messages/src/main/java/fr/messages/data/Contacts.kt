package fr.messages.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone as CPhone
import android.provider.ContactsContract.PhoneLookup
import android.util.LruCache

/** Nom et photo d'un numéro ; tous deux absents s'il n'est pas dans les contacts. */
class Contact(val name: String?, val photo: Bitmap?)

class Suggestion(val name: String, val number: String, val label: String)

/**
 * Contacts du téléphone, en lecture seule, avec un cache (vidé quand les contacts changent).
 * Méthodes bloquantes : hors du fil principal.
 */
class Contacts(private val ctx: Context) {
    private val cache = LruCache<String, Contact>(400)
    private val none = Contact(null, null)

    fun allowed() = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun clear() = cache.evictAll()

    fun get(address: String): Contact {
        val key = Phone.normalize(address)
        cache.get(key)?.let { return it }
        val c = if (allowed() && address.isNotBlank()) lookup(address) else none
        cache.put(key, c)
        return c
    }

    fun name(address: String): String = get(address).name ?: Phone.display(address)

    /** « Alice, Bob et 2 autres ». */
    fun title(addresses: List<String>): String {
        if (addresses.isEmpty()) return "Sans destinataire"
        val names = addresses.map { name(it).let { n -> if (addresses.size > 1) n.substringBefore(' ') else n } }
        return when {
            names.size <= 3 -> names.joinToString(", ")
            else -> names.take(2).joinToString(", ") + " et ${names.size - 2} autres"
        }
    }

    private fun lookup(address: String): Contact = runCatching {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
        ctx.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_THUMBNAIL_URI), null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use none
            val photo = c.getString(1)?.let { p ->
                runCatching { ctx.contentResolver.openInputStream(Uri.parse(p))?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            }
            Contact(c.getString(0), photo)
        } ?: none
    }.getOrDefault(none)

    /** Contacts dont le nom ou le numéro contient [q]. */
    fun suggest(q: String, limit: Int = 30): List<Suggestion> {
        if (!allowed() || q.isBlank()) return emptyList()
        val out = ArrayList<Suggestion>()
        runCatching {
            ctx.contentResolver.query(
                Uri.withAppendedPath(CPhone.CONTENT_FILTER_URI, Uri.encode(q.trim())),
                arrayOf(CPhone.DISPLAY_NAME, CPhone.NUMBER, CPhone.TYPE, CPhone.LABEL), null, null,
                ContactsContract.Contacts.DISPLAY_NAME + " COLLATE NOCASE",
            )?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val number = c.getString(1) ?: continue
                    if (out.any { it.name == c.getString(0) && Phone.same(it.number, number) }) continue
                    val label = CPhone.getTypeLabel(ctx.resources, c.getInt(2), c.getString(3)).toString()
                    out += Suggestion(c.getString(0) ?: number, number, label)
                }
            }
        }
        return out
    }
}

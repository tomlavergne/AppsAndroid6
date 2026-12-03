package fr.telephone.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone as CPhone
import android.provider.ContactsContract.PhoneLookup
import android.util.LruCache

/** Nom, photo et fiche d'un numéro ; tout est null s'il n'est pas dans les contacts. */
class Contact(val name: String?, val photo: Bitmap?, val uri: Uri?)

/**
 * Contacts du téléphone, en lecture seule (créer ou modifier ouvre l'app Contacts), avec un
 * cache vidé quand les contacts changent. Méthodes bloquantes : hors du fil principal.
 */
class Contacts(private val ctx: Context) {
    private val cache = LruCache<String, Contact>(400)
    private val photos = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val none = Contact(null, null, null)

    fun allowed() = ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun clear() {
        cache.evictAll(); photos.evictAll()
    }

    fun get(number: String): Contact {
        if (number.isBlank()) return none
        val key = Phone.normalize(number)
        cache.get(key)?.let { return it }
        val c = if (allowed()) lookup(number) else none
        cache.put(key, c)
        return c
    }

    fun isKnown(number: String) = get(number).name != null

    /** Nom du contact, sinon le numéro mis en forme, sinon « Numéro masqué ». */
    fun name(number: String, cached: String? = null): String = when {
        number.isBlank() || number.startsWith("-") -> "Numéro masqué"
        else -> get(number).name ?: cached?.takeIf { it.isNotBlank() } ?: Phone.display(number)
    }

    private fun lookup(number: String): Contact = runCatching {
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        ctx.contentResolver.query(uri, arrayOf(PhoneLookup._ID, PhoneLookup.LOOKUP_KEY, PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_THUMBNAIL_URI), null, null, null)
            ?.use { c ->
                if (!c.moveToFirst()) return@use none
                Contact(c.getString(2), c.getString(3)?.let { photo(it) }, ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1)))
            } ?: none
    }.getOrDefault(none)

    /** Vignette d'un contact (PHOTO_THUMBNAIL_URI), en cache. */
    fun photo(uri: String): Bitmap? {
        photos.get(uri)?.let { return it }
        return runCatching { ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) } }
            .getOrNull()?.also { photos.put(uri, it) }
    }

    /** Tous les contacts qui ont un numéro, triés par nom. */
    fun all(): List<ContactEntry> {
        if (!allowed()) return emptyList()
        val map = LinkedHashMap<Long, ContactEntry>()
        runCatching {
            ctx.contentResolver.query(
                CPhone.CONTENT_URI,
                arrayOf(CPhone.CONTACT_ID, CPhone.LOOKUP_KEY, CPhone.DISPLAY_NAME_PRIMARY, CPhone.STARRED, CPhone.PHOTO_THUMBNAIL_URI, CPhone.NUMBER, CPhone.TYPE, CPhone.LABEL),
                null, null, CPhone.DISPLAY_NAME_PRIMARY + " COLLATE LOCALIZED",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val number = c.getString(5) ?: continue
                    val label = CPhone.getTypeLabel(ctx.resources, c.getInt(6), c.getString(7)).toString()
                    val prev = map[id]
                    if (prev != null) {
                        if (prev.numbers.none { Phone.same(it.number, number) }) map[id] = prev.copy(numbers = prev.numbers + ContactEntry.Number(number, label))
                    } else {
                        map[id] = ContactEntry(id, c.getString(1).orEmpty(), c.getString(2) ?: number, c.getInt(3) == 1, c.getString(4), listOf(ContactEntry.Number(number, label)))
                    }
                }
            }
        }
        return map.values.toList()
    }

    fun lookupUri(e: ContactEntry): Uri = ContactsContract.Contacts.getLookupUri(e.id, e.lookupKey)
        ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, e.id)
}

package fr.contacts.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Phone as CPhone
import android.provider.ContactsContract.Data
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar

/** Appels échangés avec un contact (journal d'appels du système). */
object CallHistory {
    class Call(val number: String, val type: Int, val date: Long, val duration: Long)

    fun allowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    fun of(ctx: Context, numbers: List<String>, limit: Int = 30): List<Call> {
        if (numbers.isEmpty() || !allowed(ctx)) return emptyList()
        return runCatching {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE, CallLog.Calls.DURATION),
                null, null, "${CallLog.Calls.DATE} DESC LIMIT 2000")?.use { c ->
                buildList {
                    while (c.moveToNext() && size < limit) {
                        val n = c.getString(0) ?: continue
                        if (numbers.any { Phone.same(it, n) }) add(Call(n, c.getInt(1), c.getLong(2), c.getLong(3)))
                    }
                }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }
}

/** Contacts de la carte SIM que le téléphone n'a pas importés (Android 6 de base). Lecture seule. */
object SimCard {
    class Entry(val name: String, val number: String)

    private val URI: Uri = Uri.parse("content://icc/adn")

    fun list(ctx: Context): List<Entry> = runCatching {
        ctx.contentResolver.query(URI, null, null, null, null)?.use { c ->
            val name = c.getColumnIndex("name")
            val number = c.getColumnIndex("number")
            if (number < 0) return@use emptyList()
            buildList {
                while (c.moveToNext()) {
                    val n = c.getString(number)?.trim().orEmpty()
                    if (n.isEmpty()) continue
                    add(Entry(if (name >= 0) c.getString(name)?.trim().orEmpty().ifEmpty { n } else n, n))
                }
            }
        }.orEmpty()
    }.getOrDefault(emptyList())
}

/** Anniversaires des contacts, du plus proche au plus lointain. */
object BirthdayList {
    class Upcoming(val contactId: Long, val name: String, val day: Birthdays.Day, val days: Int, val age: Int?, val photo: String?)

    fun upcoming(ctx: Context, today: Calendar = Calendar.getInstance()): List<Upcoming> = runCatching {
        val seen = HashSet<Long>()
        ctx.contentResolver.query(Data.CONTENT_URI, arrayOf(Data.CONTACT_ID, Data.DISPLAY_NAME, Event.START_DATE, Data.PHOTO_THUMBNAIL_URI),
            "${Data.MIMETYPE}=? AND ${Event.TYPE}=${Event.TYPE_BIRTHDAY}", arrayOf(Event.CONTENT_ITEM_TYPE), null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val d = Birthdays.parse(c.getString(2)) ?: continue
                    if (!seen.add(id)) continue
                    add(Upcoming(id, c.getString(1) ?: "(Sans nom)", d, Birthdays.daysUntil(d, today), Birthdays.ageAtNext(d, today), c.getString(3)))
                }
            }.sortedWith(compareBy({ it.days }, { it.name }))
        }.orEmpty()
    }.getOrDefault(emptyList())

    /** Numéro à appeler pour souhaiter l'anniversaire : le mobile, sinon le premier. */
    fun bestNumber(ctx: Context, contactId: Long): String? = runCatching {
        ctx.contentResolver.query(CPhone.CONTENT_URI, arrayOf(CPhone.NUMBER, CPhone.TYPE), "${CPhone.CONTACT_ID}=?", arrayOf(contactId.toString()),
            "${CPhone.IS_SUPER_PRIMARY} DESC")?.use { c ->
            var first: String? = null
            while (c.moveToNext()) {
                if (first == null) first = c.getString(0)
                if (c.getInt(1) == CPhone.TYPE_MOBILE) return@use c.getString(0)
            }
            first
        }
    }.getOrNull()
}

/**
 * Blocage : la liste bloquée appartient à l'app de téléphone par défaut. Si l'app Téléphone de la
 * suite est là, on lui confie les numéros ; sinon, Android renvoie les appels du contact vers la
 * messagerie (réglage du contact, respecté par tous les téléphones).
 */
object Blocker {
    const val PACKAGE = "fr.telephone"
    const val ACTION = "fr.telephone.action.BLOCK"
    const val EXTRA_NUMBERS = "numbers"
    const val EXTRA_NAME = "name"

    fun intent(ctx: Context, numbers: List<String>, name: String): Intent? =
        Intent(ACTION).setPackage(PACKAGE)
            .putStringArrayListExtra(EXTRA_NUMBERS, ArrayList(numbers))
            .putExtra(EXTRA_NAME, name)
            .takeIf { it.resolveActivity(ctx.packageManager) != null }
}

/** Photo choisie ou prise : redressée (EXIF), recadrée en carré au centre, 720 px, JPEG. */
object Photos {
    private const val SIZE = 720

    fun prepare(ctx: Context, uri: Uri): ByteArray? = runCatching {
        // Copie locale : ExifInterface(chemin) marche dès Android 6.
        val tmp = File(ctx.cacheDir, "photo-src.jpg")
        ctx.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(tmp.path, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= SIZE) sample *= 2
        val src = BitmapFactory.decodeFile(tmp.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rotation = when (ExifInterface(tmp.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        tmp.delete()
        val side = minOf(src.width, src.height)
        val scale = minOf(1f, SIZE.toFloat() / side)
        val m = Matrix().apply { postScale(scale, scale); postRotate(rotation) }
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side, m, true)
        ByteArrayOutputStream().use { out -> square.compress(Bitmap.CompressFormat.JPEG, 88, out); out.toByteArray() }
    }.getOrNull()

    fun lookupUri(id: Long, lookupKey: String): Uri =
        ContactsContract.Contacts.getLookupUri(id, lookupKey) ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id)
}

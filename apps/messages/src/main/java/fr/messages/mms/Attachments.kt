package fr.messages.mms

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.telephony.SmsManager
import android.webkit.MimeTypeMap
import fr.messages.data.Sims
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** Pièce jointe choisie (galerie, appareil photo, fichier partagé), pas encore préparée. */
class Attachment(val uri: Uri, val mime: String, val name: String) {
    val isImage get() = mime.startsWith("image/")
    val isVideo get() = mime.startsWith("video/")
    val isAudio get() = mime.startsWith("audio/")
}

class TooBigException(message: String) : Exception(message)

/** Préparation des pièces jointes d'un MMS : les photos sont recompressées pour tenir dans la limite de l'opérateur. */
object Attachments {
    private const val DEFAULT_MAX = 300 * 1024
    /** Place gardée pour les en-têtes, la SMIL et le texte. */
    private const val OVERHEAD = 8 * 1024

    fun describe(ctx: Context, uri: Uri, fallbackMime: String? = null): Attachment {
        val cr = ctx.contentResolver
        val mime = cr.getType(uri) ?: fallbackMime
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(MimeTypeMap.getFileExtensionFromUrl(uri.toString()))
            ?: "application/octet-stream"
        val name = runCatching {
            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment ?: "piece"
        return Attachment(uri, mime, name)
    }

    /** Taille maximale d'un MMS pour cette SIM (souvent 300 Ko, parfois 1 Mo). */
    fun maxSize(ctx: Context, subId: Int): Int =
        runCatching { Sims.manager(ctx, subId).carrierConfigValues.getInt(SmsManager.MMS_CONFIG_MAX_MESSAGE_SIZE, DEFAULT_MAX) }
            .getOrDefault(DEFAULT_MAX).takeIf { it > 0 } ?: DEFAULT_MAX

    /** Parties MMS des pièces jointes (sans texte ni SMIL), dans la limite de [maxBytes]. */
    fun prepare(ctx: Context, list: List<Attachment>, maxBytes: Int, textBytes: Int): List<PduPart> {
        var budget = maxBytes - OVERHEAD - textBytes
        val parts = ArrayList<PduPart>()
        // Médias non compressibles d'abord : ce qui reste est partagé entre les photos.
        val others = list.filter { !it.isImage || it.mime == "image/gif" }
        val images = list.filter { it.isImage && it.mime != "image/gif" }
        others.forEachIndexed { i, a ->
            val data = readLimited(ctx, a.uri, budget) ?: throw TooBigException(tooBig(a, maxBytes))
            budget -= data.size
            parts += part(a.mime, data, i + 1)
        }
        images.forEachIndexed { i, a ->
            val share = budget / (images.size - i)
            val data = compress(ctx, a.uri, share) ?: throw TooBigException("Photo illisible ou trop lourde")
            budget -= data.size
            parts += part("image/jpeg", data, others.size + i + 1)
        }
        return parts
    }

    private fun tooBig(a: Attachment, max: Int): String {
        val kind = when { a.isVideo -> "La vidéo"; a.isAudio -> "L'enregistrement"; a.isImage -> "L'image"; else -> "La pièce jointe" }
        return "$kind dépasse la taille maximale d'un MMS (${max / 1024} Ko)"
    }

    private fun part(mime: String, data: ByteArray, index: Int): PduPart {
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "bin"
        val prefix = mime.substringBefore('/').let { if (it in setOf("image", "video", "audio")) it else "file" }
        val name = "$prefix$index.$ext"
        return PduPart(mime, data, name, "$prefix$index", name)
    }

    private fun readLimited(ctx: Context, uri: Uri, limit: Int): ByteArray? {
        if (limit <= 0) return null
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > limit) return null
            }
            return out.toByteArray()
        }
        return null
    }

    /** Photo → JPEG sous [maxBytes] : on baisse la qualité, puis la définition. */
    fun compress(ctx: Context, uri: Uri, maxBytes: Int): ByteArray? {
        if (maxBytes < 8 * 1024) return null
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        val rotation = rotation(ctx, uri)
        var maxDim = 1600
        while (maxDim >= 240) {
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
            val decoded = cr.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return null
            val scale = minOf(1f, maxDim.toFloat() / max(decoded.width, decoded.height))
            val m = Matrix().apply { if (scale < 1f) postScale(scale, scale); if (rotation != 0) postRotate(rotation.toFloat()) }
            val bmp = if (scale < 1f || rotation != 0) Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, m, true) else decoded
            for (q in intArrayOf(85, 70, 55, 40)) {
                val out = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, q, out)
                if (out.size() <= maxBytes) {
                    if (bmp !== decoded) bmp.recycle()
                    decoded.recycle()
                    return out.toByteArray()
                }
            }
            if (bmp !== decoded) bmp.recycle()
            decoded.recycle()
            maxDim = maxDim * 3 / 4
        }
        return null
    }

    private fun rotation(ctx: Context, uri: Uri): Int {
        if (Build.VERSION.SDK_INT < 24) return 0
        return runCatching {
            ctx.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
    }
}

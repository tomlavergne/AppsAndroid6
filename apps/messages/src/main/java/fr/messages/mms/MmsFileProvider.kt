package fr.messages.mms

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * Fichiers PDU échangés avec le service MMS du système : il lit ici le message à envoyer et
 * écrit ici le message téléchargé. Non exporté : le système y accède par une permission d'URI.
 */
class MmsFileProvider : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val f = file(context!!, uri.lastPathSegment ?: throw IllegalArgumentException(uri.toString()))
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.parseMode(mode))
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        fun file(ctx: Context, name: String): File =
            File(File(ctx.cacheDir, "mms").apply { mkdirs() }, name.substringAfterLast('/'))

        fun uri(ctx: Context, name: String): Uri = Uri.parse("content://${ctx.packageName}.mms/$name")
    }
}

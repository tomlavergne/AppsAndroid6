package fr.musique.tags

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.io.ByteArrayOutputStream

/** Le fichier n'est pas modifiable sans autorisation SAF sur son dossier (carte SD, Android 11+). */
class NeedsAccessException(val path: String) : Exception("Accès en écriture requis : $path")

/** Écriture des tags dans les fichiers, directement ou via le Storage Access Framework. */
class TagEditor(private val ctx: Context) {
    private val resolver = ctx.contentResolver
    private val backup get() = File(ctx.cacheDir, "tag-backup.mp3")

    fun readInfo(path: String): TagInfo = try {
        ChannelIo.of(RandomAccessFile(path, "r")).use { Mp3TagFile.readInfo(it) }
    } catch (e: Exception) {
        TagInfo()
    }

    /** Premier fichier de la liste qu'on ne peut pas modifier, ou null si tout est accessible. */
    fun firstInaccessible(paths: List<String>): String? = paths.firstOrNull { p ->
        try { open(p).close(); false } catch (e: NeedsAccessException) { true } catch (e: Exception) { false }
    }

    /** Écrit dans chaque fichier la modification que lui donne [editFor] ; fonction bloquante. */
    fun write(paths: List<String>, editFor: (String) -> TagEdit, progress: (Int, Int) -> Unit = { _, _ -> }) {
        paths.forEachIndexed { i, p ->
            val edit = editFor(p)
            if (!edit.isEmpty) open(p).use { Mp3TagFile.write(it, edit, backup) }
            progress(i + 1, paths.size)
        }
    }

    private fun open(path: String): SeekableIo {
        val f = File(path)
        if (f.canWrite()) {
            try {
                return ChannelIo.of(RandomAccessFile(f, "rw"))
            } catch (_: Exception) {
                // Android 11+ ou carte SD : on passe par SAF.
            }
        }
        val uri = documentUri(path) ?: throw NeedsAccessException(path)
        val pfd = try {
            resolver.openFileDescriptor(uri, "rw")
        } catch (e: Exception) {
            null
        } ?: throw NeedsAccessException(path)
        val fd = pfd.fileDescriptor
        return ChannelIo(FileInputStream(fd).channel, FileOutputStream(fd).channel, pfd)
    }

    // ---------------------------------------------------------------- autorisations SAF

    /** Arborescences autorisées en écriture (identifiant SAF, URI). */
    fun grantedTrees(): List<Pair<String, Uri>> = resolver.persistedUriPermissions
        .filter { it.isWritePermission }
        .mapNotNull { p -> runCatching { DocumentsContract.getTreeDocumentId(p.uri) to p.uri }.getOrNull() }

    fun persist(tree: Uri) {
        resolver.takePersistableUriPermission(
            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
    }

    fun release(tree: Uri) {
        runCatching {
            resolver.releasePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    private fun documentUri(path: String): Uri? {
        val docId = PathMap.documentId(path) ?: return null
        val tree = grantedTrees().firstOrNull { PathMap.covers(it.first, docId) } ?: return null
        return DocumentsContract.buildDocumentUriUsingTree(tree.second, docId)
    }

    // ---------------------------------------------------------------- pochette

    /** Image choisie dans la galerie → JPEG carré de [size] px (recadrage centré). */
    fun coverFrom(uri: Uri, size: Int = 600): ByteArray? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= size) sample *= 2
        val src = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val side = minOf(src.width, src.height)
        val crop = Rect((src.width - side) / 2, (src.height - side) / 2, (src.width + side) / 2, (src.height + side) / 2)
        val out = Bitmap.createBitmap(minOf(size, side), minOf(size, side), Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, crop, Rect(0, 0, out.width, out.height), Paint(Paint.FILTER_BITMAP_FLAG))
        src.recycle()
        val bos = ByteArrayOutputStream()
        out.compress(Bitmap.CompressFormat.JPEG, 90, bos)
        out.recycle()
        bos.toByteArray()
    }.getOrNull()
}

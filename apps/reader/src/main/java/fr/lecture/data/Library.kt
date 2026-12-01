package fr.lecture.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import fr.lecture.epub.EpubBook
import fr.lecture.epub.ZipReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Bibliothèque : les EPUB des dossiers surveillés (SAF, carte SD comprise) et les livres ouverts
 * depuis une autre app. Un fichier déjà vu (même taille, même date) n'est pas relu ; un nouveau
 * fichier est ouvert une fois pour ses métadonnées et sa couverture.
 */
class Library(private val ctx: Context, private val data: UserData, private val prefs: Prefs) {
    private val mutex = Mutex()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    /** Fichiers illisibles au dernier scan (nom affiché). */
    var unreadable: List<String> = emptyList()
        private set

    // ---------------------------------------------------------------- dossiers

    fun addFolder(tree: Uri) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        prefs.folders = prefs.folders + tree.toString()
    }

    fun removeFolder(tree: String) {
        prefs.folders = prefs.folders - tree
        runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(tree), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** « Mémoire interne › Livres » ou « Carte SD › Livres » d'après l'id du dossier SAF. */
    fun folderLabel(tree: String): String {
        val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(tree)) }.getOrNull() ?: return tree
        val volume = id.substringBefore(':')
        val path = id.substringAfter(':', "").replace("/", " › ")
        val root = if (volume == "primary") "Mémoire interne" else if (volume.matches(Regex("[0-9A-F]{4}-[0-9A-F]{4}"))) "Carte SD" else volume
        return if (path.isEmpty()) root else "$root › $path"
    }

    // ---------------------------------------------------------------- scan

    suspend fun scan() = withContext(Dispatchers.IO) {
        if (!mutex.tryLock()) return@withContext
        _scanning.value = true
        try {
            val found = HashSet<String>()
            val failed = ArrayList<String>()
            for (tree in prefs.folders) {
                val treeUri = Uri.parse(tree)
                val docs = runCatching { listEpubs(treeUri) }.getOrElse {
                    Log.w(TAG, "Dossier illisible : $tree", it); emptyList()
                }
                for (d in docs) {
                    val uri = d.uri.toString()
                    val known = data.knownFile(uri)
                    if (known != null && known.size == d.size && known.modified == d.modified) {
                        found += known.key
                        continue
                    }
                    try {
                        val key = open(d.uri).use { book -> register(book, uri, fromFolder = true) }
                        found += key
                        data.rememberFile(uri, d.size, d.modified, key)
                    } catch (e: Exception) {
                        Log.w(TAG, "EPUB illisible : ${d.name}", e)
                        failed += d.name
                    }
                }
            }
            data.markAbsentExcept(found)
            unreadable = failed
            data.reload()
        } finally {
            _scanning.value = false
            mutex.unlock()
        }
    }

    /** Livre ouvert depuis une autre app (gestionnaire de fichiers…) : ajouté à la bibliothèque. */
    suspend fun registerOpened(uri: Uri): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            open(uri).use { register(it, uri.toString(), fromFolder = false) }.also { data.reload() }
        }
    }

    private fun register(book: EpubBook, uri: String, fromFolder: Boolean): String {
        val key = book.key
        data.upsertBook(key, uri, book.title.ifEmpty { "Sans titre" }, book.author, fromFolder, book.isProtected)
        val cover = coverFile(key)
        if (!cover.exists()) runCatching { book.coverBytes()?.let { saveCover(it, cover) } }
        return key
    }

    private class Doc(val uri: Uri, val name: String, val size: Long, val modified: Long)

    /** EPUB d'une arborescence SAF, sous-dossiers compris (requêtes directes, bien plus rapides que DocumentFile). */
    private fun listEpubs(tree: Uri): List<Doc> {
        val out = ArrayList<Doc>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val pending = ArrayDeque<Pair<String, Int>>()
        pending += DocumentsContract.getTreeDocumentId(tree) to 0
        while (pending.isNotEmpty()) {
            val (parent, depth) = pending.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            ctx.contentResolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2).orEmpty()
                    if (name.startsWith(".")) continue
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (depth < 10) pending += id to depth + 1
                    } else if (name.endsWith(".epub", ignoreCase = true) || mime == "application/epub+zip") {
                        out += Doc(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, c.getLong(3), c.getLong(4))
                    }
                }
            }
        }
        return out
    }

    // ---------------------------------------------------------------- fichiers

    /**
     * Ouvre un EPUB par accès direct sur son descripteur. Si le fournisseur ne permet pas de
     * se déplacer dans le fichier (flux réseau, par exemple), on le copie d'abord dans le cache.
     */
    fun open(uri: Uri): EpubBook {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Fichier inaccessible")
        val fis = FileInputStream(pfd.fileDescriptor)
        val ch = fis.channel
        val closer = Closeable { runCatching { fis.close() }; runCatching { pfd.close() } }
        val seekable = runCatching { ch.position(0); ch.size() > 0 }.getOrDefault(false)
        if (!seekable) {
            closer.close()
            return openCopy(uri)
        }
        val zip = try {
            ZipReader(ch, closer)
        } catch (e: Exception) {
            closer.close()
            throw e
        }
        return EpubBook.open(zip, pfd.statSize.takeIf { it > 0 } ?: ch.size())
    }

    private fun openCopy(uri: Uri): EpubBook {
        Log.i(TAG, "Accès direct impossible, copie dans le cache : $uri")
        val dir = File(ctx.cacheDir, "books").apply { mkdirs() }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(3)?.forEach { it.delete() }
        val f = File(dir, hash(uri.toString()) + ".epub")
        ctx.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            ?: throw IOException("Fichier inaccessible")
        val raf = RandomAccessFile(f, "r")
        return EpubBook.open(ZipReader(raf.channel, raf), f.length())
    }

    fun coverFile(key: String) = File(ctx.filesDir, "covers/${hash(key)}.jpg")

    /** Couverture réduite à ~300 px de large, en JPEG. */
    private fun saveCover(bytes: ByteArray, out: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= COVER_WIDTH) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return
        val scaled = if (bmp.width > COVER_WIDTH * 1.3) {
            Bitmap.createScaledBitmap(bmp, COVER_WIDTH, (bmp.height * COVER_WIDTH / bmp.width.toFloat()).toInt(), true)
        } else bmp
        out.parentFile?.mkdirs()
        val tmp = File(out.path + ".tmp")
        tmp.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        tmp.renameTo(out)
        if (scaled !== bmp) scaled.recycle()
        bmp.recycle()
    }

    companion object {
        private const val TAG = "Library"
        private const val COVER_WIDTH = 300

        fun hash(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(10).joinToString("") { "%02x".format(it) }
    }
}

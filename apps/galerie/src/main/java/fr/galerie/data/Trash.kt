package fr.galerie.data

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Élément de la corbeille. Avant Android 11 : fichier déplacé dans le dossier privé de l'app
 * ([file], [original] = chemin d'origine). Android 11+ : corbeille du système ([storeId]).
 */
data class TrashItem(
    val key: String,
    val name: String,
    val video: Boolean,
    val mime: String,
    val trashed: Long,
    val expires: Long,
    val file: String? = null,
    val original: String? = null,
    val storeId: Long = 0,
)

/** Résultat d'une opération : faite tout de suite, ou à confirmer par Android (Android 11+). */
sealed class TrashOp {
    data class Done(val count: Int) : TrashOp()
    data class Ask(val sender: IntentSender) : TrashOp()
}

/** Index de la corbeille maison (avant Android 11) : Kotlin pur, testé sur JVM. */
object TrashIndex {
    const val RETENTION = 30L * 24 * 3600 * 1000

    fun write(items: List<TrashItem>): String = JSONArray().apply {
        items.forEach {
            put(JSONObject().put("key", it.key).put("name", it.name).put("video", it.video).put("mime", it.mime)
                .put("trashed", it.trashed).put("file", it.file).put("original", it.original))
        }
    }.toString()

    fun read(json: String?): List<TrashItem> = runCatching {
        val a = JSONArray(json ?: return emptyList())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val trashed = o.getLong("trashed")
            TrashItem(
                key = o.getString("key"), name = o.optString("name"), video = o.optBoolean("video"),
                mime = o.optString("mime", "image/*"), trashed = trashed, expires = trashed + RETENTION,
                file = o.optString("file").ifEmpty { null }, original = o.optString("original").ifEmpty { null },
            )
        }
    }.getOrDefault(emptyList())

    fun expired(items: List<TrashItem>, now: Long) = items.filter { it.expires <= now }

    /** Jours restants avant suppression définitive, arrondis au-dessus (au moins 0). */
    fun daysLeft(item: TrashItem, now: Long): Int = maxOf(0L, (item.expires - now + 86_399_999L) / 86_400_000L).toInt()

    /** « IMG_1.jpg » déjà pris → « IMG_1 (2).jpg ». */
    fun freeName(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while (exists("$base ($n)$ext")) n++
        return "$base ($n)$ext"
    }
}

/** Corbeille : celle d'Android à partir d'Android 11, celle de l'app avant. */
object Trash {
    val system get() = Build.VERSION.SDK_INT >= 30

    // --- Commun ---

    fun list(ctx: Context): List<TrashItem> =
        (if (system) SystemTrash.list(ctx) else Legacy.read(ctx)).sortedByDescending { it.trashed }

    fun trash(ctx: Context, items: List<Media>): TrashOp =
        if (system) TrashOp.Ask(SystemTrash.request(ctx, items.map { MediaRepo.uri(it) }, true)) else TrashOp.Done(Legacy.move(ctx, items))

    fun restore(ctx: Context, items: List<TrashItem>): TrashOp =
        if (system) TrashOp.Ask(SystemTrash.request(ctx, items.map { SystemTrash.uri(it) }, false)) else TrashOp.Done(Legacy.restore(ctx, items))

    fun deleteForever(ctx: Context, items: List<TrashItem>): TrashOp =
        if (system) TrashOp.Ask(SystemTrash.delete(ctx, items.map { SystemTrash.uri(it) })) else TrashOp.Done(Legacy.delete(ctx, items))

    /** Avant Android 11 : supprime ce qui a plus de 30 jours (Android le fait lui-même ensuite). */
    fun purge(ctx: Context) {
        if (!system) Legacy.delete(ctx, TrashIndex.expired(Legacy.read(ctx), System.currentTimeMillis()))
    }

    // --- Avant Android 11 : fichiers déplacés dans Android/data/fr.galerie/files/trash ---

    private object Legacy {
        private const val INDEX = "trash.json"
        private val lock = Any()

        private fun indexFile(ctx: Context) = File(ctx.filesDir, INDEX)

        fun read(ctx: Context): List<TrashItem> = synchronized(lock) {
            TrashIndex.read(indexFile(ctx).takeIf { it.exists() }?.readText())
        }

        private fun save(ctx: Context, items: List<TrashItem>) = synchronized(lock) {
            val f = indexFile(ctx)
            val tmp = File(f.path + ".tmp")
            tmp.writeText(TrashIndex.write(items))
            tmp.renameTo(f)
        }

        /** Même volume que les photos quand c'est possible : un simple renommage, même pour une longue vidéo. */
        private fun dir(ctx: Context): File {
            val d = ctx.getExternalFilesDir("trash") ?: File(ctx.filesDir, "trash")
            d.mkdirs()
            File(d, ".nomedia").takeIf { !it.exists() }?.let { runCatching { it.createNewFile() } }
            return d
        }

        private fun moveFile(src: File, dst: File): Boolean {
            if (src.renameTo(dst)) return true
            return runCatching {
                src.inputStream().use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
                if (!src.delete()) { dst.delete(); false } else true
            }.getOrDefault(false)
        }

        private fun scan(ctx: Context, path: String) = MediaScannerConnection.scanFile(ctx, arrayOf(path), null, null)

        fun move(ctx: Context, items: List<Media>): Int {
            val d = dir(ctx)
            val added = ArrayList<TrashItem>()
            val now = System.currentTimeMillis()
            for (m in items) {
                val path = m.path ?: continue
                val src = File(path)
                val ext = m.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
                val dst = File(d, UUID.randomUUID().toString() + ext)
                if (!moveFile(src, dst)) continue
                runCatching { ctx.contentResolver.delete(MediaRepo.uri(m), null, null) }
                scan(ctx, path)
                added += TrashItem(m.key, m.name, m.video, m.mime, now, now + TrashIndex.RETENTION, dst.path, path)
            }
            if (added.isNotEmpty()) save(ctx, read(ctx) + added)
            return added.size
        }

        fun restore(ctx: Context, items: List<TrashItem>): Int {
            val done = HashSet<String>()
            for (t in items) {
                val src = File(t.file ?: continue)
                val orig = File(t.original ?: continue)
                val parent = orig.parentFile ?: continue
                parent.mkdirs()
                val dst = File(parent, TrashIndex.freeName(orig.name) { File(parent, it).exists() })
                if (!src.exists() || !moveFile(src, dst)) continue
                scan(ctx, dst.path)
                done += src.path
            }
            if (done.isNotEmpty()) save(ctx, read(ctx).filter { it.file !in done })
            return done.size
        }

        fun delete(ctx: Context, items: List<TrashItem>): Int {
            if (items.isEmpty()) return 0
            val gone = items.mapNotNull { t -> t.file?.takeIf { File(it).let { f -> !f.exists() || f.delete() } } }.toSet()
            save(ctx, read(ctx).filter { it.file !in gone })
            return gone.size
        }
    }

    // --- Android 11+ : corbeille du MediaStore (vidée par Android au bout de 30 jours) ---

    @RequiresApi(30)
    private object SystemTrash {
        fun uri(t: TrashItem): Uri = ContentUris.withAppendedId(if (t.video) MediaRepo.VIDEOS else MediaRepo.IMAGES, t.storeId)

        fun request(ctx: Context, uris: List<Uri>, trash: Boolean): IntentSender =
            MediaStore.createTrashRequest(ctx.contentResolver, uris, trash).sender()

        fun delete(ctx: Context, uris: List<Uri>): IntentSender =
            MediaStore.createDeleteRequest(ctx.contentResolver, uris).sender()

        private fun PendingIntent.sender(): IntentSender = intentSender

        fun list(ctx: Context): List<TrashItem> = query(ctx, false) + query(ctx, true)

        private fun query(ctx: Context, video: Boolean): List<TrashItem> {
            val args = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY) }
            val cols = arrayOf(
                MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATE_EXPIRES, MediaStore.MediaColumns.DATE_MODIFIED,
            )
            val out = ArrayList<TrashItem>()
            runCatching {
                ctx.contentResolver.query(if (video) MediaRepo.VIDEOS else MediaRepo.IMAGES, cols, args, null)?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val expires = c.getLong(3) * 1000
                        out += TrashItem(
                            key = (if (video) "v" else "i") + id, name = c.getString(1) ?: "", video = video,
                            mime = c.getString(2) ?: if (video) "video/*" else "image/*",
                            trashed = expires - TrashIndex.RETENTION, expires = expires, storeId = id,
                        )
                    }
                }
            }
            return out
        }
    }
}

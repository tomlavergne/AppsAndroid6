package fr.galerie.data

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** Lecture des photos et vidéos du téléphone par le MediaStore. */
object MediaRepo {
    val IMAGES: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val VIDEOS: Uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI

    fun uri(m: Media): Uri = ContentUris.withAppendedId(if (m.video) VIDEOS else IMAGES, m.id)

    /** Toutes les photos et vidéos, de la plus récente à la plus ancienne. Bloquant. */
    fun load(ctx: Context): List<Media> = Grouping.sort(query(ctx, false) + query(ctx, true))

    @Suppress("DEPRECATION") // DATA : seul moyen d'avoir le chemin avant Android 10, utile à la corbeille.
    private fun query(ctx: Context, video: Boolean): List<Media> {
        val cols = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.WIDTH)
            add(MediaStore.MediaColumns.HEIGHT)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.DATA)
            if (video) {
                add(MediaStore.Video.VideoColumns.BUCKET_ID)
                add(MediaStore.Video.VideoColumns.BUCKET_DISPLAY_NAME)
                add(MediaStore.Video.VideoColumns.DATE_TAKEN)
                add(MediaStore.Video.VideoColumns.DURATION)
            } else {
                add(MediaStore.Images.ImageColumns.BUCKET_ID)
                add(MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME)
                add(MediaStore.Images.ImageColumns.DATE_TAKEN)
                add(MediaStore.Images.ImageColumns.ORIENTATION)
            }
            if (Build.VERSION.SDK_INT >= 29) add(MediaStore.MediaColumns.RELATIVE_PATH)
        }.toTypedArray()
        val out = ArrayList<Media>()
        runCatching {
            ctx.contentResolver.query(if (video) VIDEOS else IMAGES, cols, null, null, null)?.use { c ->
                val r = Reader(c)
                while (c.moveToNext()) {
                    val taken = r.long("datetaken")
                    val modified = r.long(MediaStore.MediaColumns.DATE_MODIFIED) * 1000
                    out += Media(
                        id = r.long(MediaStore.MediaColumns._ID),
                        video = video,
                        mime = r.str(MediaStore.MediaColumns.MIME_TYPE) ?: if (video) "video/*" else "image/*",
                        name = r.str(MediaStore.MediaColumns.DISPLAY_NAME) ?: "",
                        bucketId = r.long("bucket_id"),
                        bucket = r.str("bucket_display_name") ?: "",
                        date = if (taken > 0) taken else modified,
                        size = r.long(MediaStore.MediaColumns.SIZE),
                        width = r.long(MediaStore.MediaColumns.WIDTH).toInt(),
                        height = r.long(MediaStore.MediaColumns.HEIGHT).toInt(),
                        duration = if (video) r.long("duration") else 0,
                        orientation = if (video) 0 else r.long("orientation").toInt(),
                        path = r.str(MediaStore.MediaColumns.DATA),
                        relPath = r.str("relative_path"),
                    )
                }
            }
        }
        return out
    }

    /** Lecture tolérante : une colonne absente donne 0 ou null. */
    private class Reader(private val c: Cursor) {
        private val idx = HashMap<String, Int>()
        private fun i(name: String) = idx.getOrPut(name) { c.getColumnIndex(name) }
        fun long(name: String): Long = i(name).let { if (it < 0 || c.isNull(it)) 0 else c.getLong(it) }
        fun str(name: String): String? = i(name).let { if (it < 0 || c.isNull(it)) null else c.getString(it) }
    }
}

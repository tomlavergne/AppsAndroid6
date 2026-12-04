package fr.navigateur.browser

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import fr.navigateur.App
import fr.navigateur.R
import fr.navigateur.data.Download
import fr.navigateur.data.Files
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors

/**
 * Téléchargements : le fichier arrive dans Téléchargements (MediaStore à partir d'Android 10 ; avant, le dossier
 * public si l'accès au stockage est accordé, sinon le dossier du Navigateur). Progression en notification.
 */
object Downloader {
    private const val CHANNEL = "downloads"
    private val pool = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    fun channel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        ctx.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Téléchargements", NotificationManager.IMPORTANCE_LOW))
    }

    fun mime(type: String?, name: String): String = type?.substringBefore(';')?.trim()?.takeIf { it.contains('/') && it != "application/octet-stream" }
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

    private fun notify(ctx: Context, id: Int, b: NotificationCompat.Builder) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return // notifications refusées : le téléchargement se fait quand même
        runCatching { NotificationManagerCompat.from(ctx).notify(id, b.build()) }
    }

    /** Lance l'enregistrement de [body] sous [name] ; [onDone] (écran) : réussite ou non. */
    fun save(ctx: Context, body: InputStream, name: String, type: String?, length: Long, onDone: (Boolean, String) -> Unit) {
        val app = ctx.applicationContext
        val mime = mime(type, name)
        pool.execute {
            val nid = (System.currentTimeMillis() % 100000).toInt() + 100
            val base = NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_download).setContentTitle(name).setOnlyAlertOnce(true)
            notify(app, nid, base.setOngoing(true).setProgress(100, 0, length <= 0).setContentText("Téléchargement…"))
            var dbId = -1L
            var target: Target? = null
            val ok = runCatching {
                val t = open(app, name, mime)
                target = t
                dbId = App.instance.db.addDownload(t.name, t.uri, mime)
                var total = 0L
                var lastPct = -1
                body.use { input ->
                    t.out.use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            total += n
                            if (length > 0) {
                                val pct = (total * 100 / length).toInt()
                                if (pct != lastPct && pct % 5 == 0) { lastPct = pct; notify(app, nid, base.setProgress(100, pct, false)) }
                            }
                        }
                    }
                }
                t.finish()
                App.instance.db.finishDownload(dbId, total, true)
            }.isSuccess
            if (!ok) {
                runCatching { target?.abort() }
                if (dbId >= 0) App.instance.db.finishDownload(dbId, 0, false)
            }
            val done = NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_download).setContentTitle(target?.name ?: name)
                .setContentText(if (ok) "Téléchargement terminé" else "Échec du téléchargement").setAutoCancel(true)
            if (ok) target?.let { t -> openIntent(app, t.uri, mime)?.let { done.setContentIntent(PendingIntent.getActivity(app, nid, it, PendingIntent.FLAG_IMMUTABLE)) } }
            notify(app, nid, done)
            main.post { onDone(ok, target?.name ?: name) }
        }
    }

    /** Où écrire le fichier. */
    private class Target(val name: String, val uri: String, val out: OutputStream, val finish: () -> Unit, val abort: () -> Unit)

    private fun open(ctx: Context, wanted: String, mime: String): Target {
        if (Build.VERSION.SDK_INT >= 29) {
            val r = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, wanted)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("MediaStore")
            val out = r.openOutputStream(uri) ?: error("flux")
            // MediaStore choisit lui-même « nom (1).ext » si le nom est pris.
            val name = r.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: wanted
            return Target(name, uri.toString(), out,
                finish = { r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null) },
                abort = { r.delete(uri, null, null) })
        }
        val public = ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        @Suppress("DEPRECATION") // seul moyen d'écrire dans Téléchargements avant Android 10
        val dir = if (public) Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        else ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(ctx.filesDir, "downloads")
        dir.mkdirs()
        val name = Files.unique(wanted) { File(dir, it).exists() }
        val file = File(dir, name)
        return Target(name, file.absolutePath, file.outputStream(),
            finish = { if (public) MediaScannerConnection.scanFile(ctx, arrayOf(file.absolutePath), arrayOf(mime), null) },
            abort = { file.delete() })
    }

    /** Adresse lisible par les autres apps : content:// tel quel, fichier via le FileProvider. */
    fun shareUri(ctx: Context, uri: String): Uri? = when {
        uri.startsWith("content://") -> Uri.parse(uri)
        else -> runCatching { FileProvider.getUriForFile(ctx, ctx.packageName + ".files", File(uri)) }.getOrNull()
    }

    fun openIntent(ctx: Context, uri: String, mime: String): Intent? = shareUri(ctx, uri)?.let {
        Intent(Intent.ACTION_VIEW).setDataAndType(it, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun exists(ctx: Context, d: Download): Boolean = if (d.uri.startsWith("content://")) {
        runCatching { ctx.contentResolver.openFileDescriptor(Uri.parse(d.uri), "r")?.use { true } ?: false }.getOrDefault(false)
    } else File(d.uri).exists()

    fun deleteFile(ctx: Context, d: Download) {
        runCatching { if (d.uri.startsWith("content://")) ctx.contentResolver.delete(Uri.parse(d.uri), null, null) else File(d.uri).delete() }
    }
}

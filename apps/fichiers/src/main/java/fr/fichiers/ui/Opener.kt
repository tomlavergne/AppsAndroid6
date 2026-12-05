package fr.fichiers.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import fr.fichiers.data.Names
import java.io.File

/** Ouvrir un fichier dans l'app adaptée, l'ouvrir avec une autre, le partager. */
object Opener {
    private const val APK = "application/vnd.android.package-archive"

    fun mime(name: String): String {
        val e = Names.ext(name)
        if (e == "apk") return APK
        if (e == "ics") return "text/calendar"
        if (e == "vcf") return "text/x-vcard"
        if (e == "epub") return "application/epub+zip"
        if (e == "gpx") return "application/gpx+xml"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(e) ?: "application/octet-stream"
    }

    fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    /** L'app adaptée au type ; Android propose le choix s'il y en a plusieurs. */
    fun open(a: Activity, f: File) {
        val type = mime(f.name)
        // Android 6 : l'installeur ne lit pas les adresses content:// ; il faut le chemin du fichier.
        val data = if (type == APK && Build.VERSION.SDK_INT < 24) Uri.fromFile(f) else uri(a, f)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(data, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            a.startActivity(i)
        } catch (_: ActivityNotFoundException) {
            openWith(a, f)
        } catch (_: SecurityException) {
            Toast.makeText(a, "Ouverture refusée", Toast.LENGTH_SHORT).show()
        }
    }

    /** Toutes les apps qui ouvrent un fichier quelconque. */
    fun openWith(a: Activity, f: File) {
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri(a, f), "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val typed = Intent(Intent.ACTION_VIEW).setDataAndType(uri(a, f), mime(f.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(typed, "Ouvrir avec").putExtra(Intent.EXTRA_ALTERNATE_INTENTS, arrayOf(i))
        try {
            a.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(a, "Aucune app ne sait ouvrir ce fichier", Toast.LENGTH_SHORT).show()
        }
    }

    fun share(a: Activity, files: List<File>) {
        val list = files.filter { it.isFile }
        if (list.isEmpty()) { Toast.makeText(a, "Seuls les fichiers se partagent, pas les dossiers", Toast.LENGTH_SHORT).show(); return }
        val uris = ArrayList(list.map { uri(a, it) })
        val types = list.map { mime(it.name) }.distinct()
        val type = types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        i.type = type
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        try {
            a.startActivity(Intent.createChooser(i, if (uris.size == 1) "Partager « ${list[0].name} »" else "Partager ${uris.size} fichiers"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(a, "Aucune app pour partager", Toast.LENGTH_SHORT).show()
        }
    }
}

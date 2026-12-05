package fr.dictaphone.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.dictaphone.App
import fr.dictaphone.data.Files
import fr.dictaphone.data.Fmt
import fr.dictaphone.data.Rec
import java.io.File
import kotlin.concurrent.thread

/** Renommer, partager, exporter : communs à la liste et à l'écoute. */
object Actions {
    const val MIME = "audio/mp4"

    fun rename(a: Activity, r: Rec, done: (String) -> Unit) {
        val dp = a.resources.displayMetrics.density
        val field = EditText(a).apply {
            setText(r.name)
            setSelection(r.name.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine()
        }
        val box = FrameLayout(a).apply {
            setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0)
            addView(field)
        }
        MaterialAlertDialogBuilder(a)
            .setTitle("Renommer")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Renommer") { _, _ ->
                val name = field.text.toString().trim()
                if (name.isNotEmpty() && name != r.name) {
                    App.instance.db.rename(r.id, name)
                    done(name)
                }
            }
            .show()
        field.requestFocus()
    }

    /** Copie au nom de l'enregistrement (cache), puis feuille de partage d'Android. */
    fun share(a: Activity, r: Rec) {
        thread {
            val uri = runCatching {
                val dir = File(a.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
                val f = File(dir, Fmt.fileName(r.name))
                Files.m4a(a, r.key).copyTo(f, overwrite = true)
                FileProvider.getUriForFile(a, a.packageName + ".files", f)
            }.getOrNull()
            a.runOnUiThread {
                if (uri == null) { Toast.makeText(a, "Partage impossible", Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                val send = Intent(Intent.ACTION_SEND).setType(MIME)
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_TITLE, r.name)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri(r.name, uri)
                runCatching { a.startActivity(Intent.createChooser(send, "Partager « ${r.name} »")) }
            }
        }
    }

    /** Lance le choix de l'emplacement ; la copie se fait dans [exportTo]. */
    fun export(launcher: ActivityResultLauncher<String>, r: Rec) {
        runCatching { launcher.launch(Fmt.fileName(r.name)) }
    }

    fun exportTo(a: Activity, r: Rec, uri: Uri) {
        thread {
            val ok = runCatching {
                a.contentResolver.openOutputStream(uri)!!.use { out -> Files.m4a(a, r.key).inputStream().use { it.copyTo(out) } }
            }.isSuccess
            a.runOnUiThread { Toast.makeText(a, if (ok) "Enregistrement exporté" else "Export impossible", Toast.LENGTH_SHORT).show() }
        }
    }
}

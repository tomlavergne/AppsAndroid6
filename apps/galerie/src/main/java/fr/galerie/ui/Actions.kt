package fr.galerie.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import fr.galerie.data.Grouping
import fr.galerie.data.Media
import fr.galerie.data.MediaRepo
import fr.galerie.data.Trash

/** Actions communes à la grille et à la visionneuse. */
object Actions {
    /** Type commun : le type exact pour un seul genre de fichier, « image/… » pour des photos, sinon tout type. */
    fun commonMime(mimes: List<String>): String = when {
        mimes.isEmpty() -> "*/*"
        mimes.distinct().size == 1 -> mimes.first()
        else -> mimes.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
    }

    fun share(act: BaseActivity, items: List<Media>) = shareUris(act, items.map { MediaRepo.uri(it) }, commonMime(items.map { it.mime }))

    fun shareUris(act: BaseActivity, uris: List<Uri>, mime: String) {
        if (uris.isEmpty()) return
        val i = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        i.type = mime
        i.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { act.startActivity(Intent.createChooser(i, "Partager")) }.onFailure { act.snack("Aucune app pour partager") }
    }

    /** « Utiliser comme » : fond d'écran, photo de contact… selon les apps du téléphone. */
    fun useAs(act: BaseActivity, uri: Uri, mime: String) {
        val i = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { act.startActivity(Intent.createChooser(i, "Utiliser comme")) }.onFailure { act.snack("Aucune app disponible") }
    }

    /** Met à la corbeille ; avant Android 11, propose d'annuler. [done] n'est appelé qu'en cas de réussite. */
    fun trash(act: BaseActivity, items: List<Media>, done: () -> Unit = {}) {
        if (items.isEmpty()) return
        val ctx = act.applicationContext
        val keys = items.map { it.key }.toSet()
        val label = Grouping.count(items)
        act.perform({ Trash.trash(ctx, items) }) { ok ->
            if (!ok) {
                if (!Trash.system) act.snack("Impossible de déplacer dans la corbeille")
                return@perform
            }
            done()
            if (Trash.system) {
                act.snack("$label dans la corbeille")
            } else {
                act.snack("$label dans la corbeille", "Annuler") {
                    act.perform({ Trash.restore(ctx, Trash.list(ctx).filter { it.key in keys }) })
                }
            }
        }
    }
}

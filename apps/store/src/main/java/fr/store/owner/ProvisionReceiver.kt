package fr.store.owner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.store.App
import fr.store.install.Installer
import java.io.File

/**
 * Commandes de préparation, envoyées par adb (`am broadcast`). Protégées par la permission DUMP, que le
 * shell adb possède et qu'aucune app ordinaire ne peut obtenir. Le résultat s'affiche dans la réponse d'adb.
 *
 *   -a fr.store.provision.STATUS
 *   -a fr.store.provision.HIDE    --es pkgs a.b,c.d
 *   -a fr.store.provision.UNHIDE  --es pkgs a.b,c.d
 *   -a fr.store.provision.INSTALL --es file x.apk   (fichier poussé dans Android/data/fr.store/files/provision/)
 */
class ProvisionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = App.instance.prefs
        val pkgs = intent.getStringExtra("pkgs").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        resultData = when (intent.action) {
            ACTION_STATUS -> "owner=${Owner.active(ctx)} hidden=${prefs.hiddenApps.sorted().joinToString(",")}"
            ACTION_HIDE, ACTION_UNHIDE -> {
                if (!Owner.active(ctx)) "erreur : le Store n'est pas propriétaire de l'appareil"
                else {
                    val hide = intent.action == ACTION_HIDE
                    val done = pkgs.filter { Owner.hide(ctx, it, hide) }
                    prefs.hiddenApps = if (hide) prefs.hiddenApps + done else prefs.hiddenApps - done.toSet()
                    "${if (hide) "cachées" else "montrées"} : ${done.size}/${pkgs.size}" +
                        (pkgs - done.toSet()).takeIf { it.isNotEmpty() }?.let { " (échec : ${it.joinToString(",")})" }.orEmpty()
                }
            }
            ACTION_INSTALL -> {
                val name = intent.getStringExtra("file").orEmpty()
                val file = File(ctx.getExternalFilesDir("provision"), File(name).name)
                if (!file.isFile) "erreur : ${file.path} introuvable"
                else {
                    // Copie du fichier vers le moteur d'installation : hors du fil principal (sinon ANR).
                    val pending = goAsync()
                    Thread {
                        pending.resultData = runCatching { Installer.installFile(ctx, file); "installation lancée : ${file.name}" }
                            .getOrElse { "erreur : ${it.message}" }
                        pending.finish()
                    }.start()
                    return
                }
            }
            else -> "commande inconnue"
        }
    }

    companion object {
        const val ACTION_STATUS = "fr.store.provision.STATUS"
        const val ACTION_HIDE = "fr.store.provision.HIDE"
        const val ACTION_UNHIDE = "fr.store.provision.UNHIDE"
        const val ACTION_INSTALL = "fr.store.provision.INSTALL"
    }
}

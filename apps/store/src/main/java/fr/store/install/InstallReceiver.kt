package fr.store.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import fr.store.App
import fr.store.Task
import fr.store.notif.Notifier

/** Résultats de PackageInstaller : confirmation à demander, succès, échec. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = App.instance
        val pkg = intent.getStringExtra(Installer.EXTRA_PKG) ?: return
        val silent = intent.getBooleanExtra(Installer.EXTRA_SILENT, false)
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                if (confirm != null) runCatching { ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    .onFailure { app.setTask(pkg, Task.Failed("Confirmation impossible à afficher")) }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                app.setTask(pkg, null)
                app.recompute()
                app.catalog?.let { app.protect(it) }
                if (silent) Notifier.installed(ctx, app.catalog?.apps?.firstOrNull { it.pkg == pkg }?.name ?: pkg)
                Notifier.refreshUpdates(ctx)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> app.setTask(pkg, null)
            else -> {
                val msg = message(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
                app.setTask(pkg, Task.Failed(msg))
                if (silent) Notifier.failed(ctx, app.catalog?.apps?.firstOrNull { it.pkg == pkg }?.name ?: pkg, msg)
            }
        }
    }

    private fun message(status: Int, detail: String?) = when (status) {
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Installation bloquée par le téléphone"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Conflit avec l'app déjà installée (signature différente ?)"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "App incompatible avec ce téléphone"
        PackageInstaller.STATUS_FAILURE_INVALID -> "Fichier d'installation invalide"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Espace de stockage insuffisant"
        else -> "Échec de l'installation" + (detail?.let { " ($it)" } ?: "")
    }
}

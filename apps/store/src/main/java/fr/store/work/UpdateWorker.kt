package fr.store.work

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.BatteryManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.store.App
import fr.store.crash.Crashes
import fr.store.data.Resolver
import fr.store.install.Installer
import fr.store.notif.Notifier
import java.util.concurrent.TimeUnit

/**
 * Vérification quotidienne. Store privilégié + installation automatique : les mises à jour
 * s'installent en charge et en Wi-Fi. Sinon : une notification.
 */
class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val app = App.instance
        val ok = app.refresh()
        runCatching { Crashes.upload(ctx) }
        if (!ok) return Result.retry()
        val updates = Resolver.updates(app.entries.value)
        if (updates.isNotEmpty() && Installer.privileged(ctx) && app.prefs.autoInstall && charging(ctx) && unmetered(ctx)) {
            // Le Store en dernier : sa mise à jour arrête le processus.
            updates.sortedBy { it.pkg == ctx.packageName }.forEach { e ->
                runCatching { Installer.install(ctx, e, silent = true) }
                    .onFailure { Notifier.failed(ctx, e.app.name, it.message ?: "Échec") }
            }
        } else {
            Notifier.updates(ctx, app.entries.value)
        }
        Installer.cleanup(ctx)
        return Result.success()
    }

    private fun charging(ctx: Context): Boolean {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        return i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    private fun unmetered(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        return !cm.isActiveNetworkMetered
    }

    companion object {
        private const val NAME = "daily-check"

        /** (Re)programme la vérification selon les réglages. */
        fun schedule(ctx: Context) {
            val prefs = App.instance.prefs
            val wm = WorkManager.getInstance(ctx)
            if (!prefs.daily) { wm.cancelUniqueWork(NAME); return }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS, 4, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}

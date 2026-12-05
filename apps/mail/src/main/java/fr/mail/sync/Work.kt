package fr.mail.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fr.mail.App
import fr.mail.net.MailException
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/** Tâches de fond (WorkManager) : relève périodique, actions sur le serveur, envois. */
object Work {
    private val net = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    private val wm get() = WorkManager.getInstance(App.instance)

    /** Relève périodique selon le réglage (aucune si « manuelle »). */
    fun schedulePeriodic() {
        val min = App.instance.prefs.interval
        if (min <= 0 || App.instance.db.accounts().isEmpty()) { wm.cancelUniqueWork("periodic"); return }
        val req = PeriodicWorkRequestBuilder<SyncWorker>(min.toLong(), TimeUnit.MINUTES).setConstraints(net).build()
        wm.enqueueUniquePeriodicWork("periodic", ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** Relève tout de suite (après un envoi, au retour du réseau…). */
    fun syncNow() {
        wm.enqueueUniqueWork("sync", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(net).build())
    }

    /** Actions en attente, après [delayMs]. */
    fun ops(delayMs: Long) {
        val req = OneTimeWorkRequestBuilder<OpsWorker>().setConstraints(net).setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build()
        wm.enqueueUniqueWork("ops", ExistingWorkPolicy.REPLACE, req)
    }

    /** Envoi d'un message de la boîte d'envoi à son heure. */
    fun send(outboxId: Long, at: Long) {
        val delay = (at - System.currentTimeMillis()).coerceAtLeast(0)
        val req = OneTimeWorkRequestBuilder<SendWorker>().setConstraints(net).setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .setInputData(workDataOf("id" to outboxId)).build()
        wm.enqueueUniqueWork("send-$outboxId", ExistingWorkPolicy.REPLACE, req)
    }

    fun cancelSend(outboxId: Long) { wm.cancelUniqueWork("send-$outboxId") }

    /** Relève de tous les comptes, envoi de la boîte d'envoi en retard, notifications. */
    class SyncWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
        override suspend fun doWork(): Result {
            val app = App.instance
            var failed = false
            for (a in app.db.accounts()) {
                try {
                    val fresh = Sync.account(a)
                    if (fresh.isNotEmpty() && app.prefs.notify && !app.visible) Notifier.newMessages(app, a, fresh)
                    Notifier.clearAuth(app, a.id)
                } catch (e: MailException) {
                    if (e.auth) Notifier.authFailed(app, a) else failed = true
                } catch (_: Exception) {
                    failed = true
                }
            }
            // Messages restés dans la boîte d'envoi (réseau revenu)
            for (o in app.db.outbox()) if (o.state == fr.mail.data.OutState.QUEUED && o.sendAt <= System.currentTimeMillis()) send(o.id, 0)
            return if (failed && runAttemptCount < 2) Result.retry() else Result.success()
        }
    }

    class OpsWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
        override suspend fun doWork(): Result {
            val app = App.instance
            for (a in app.db.accounts()) {
                if (app.db.ops(a.id, System.currentTimeMillis()).isEmpty()) continue
                try {
                    Session.lock(a.id).withLock { Session.imap(app.db, a).use { Ops.run(it, a) } }
                } catch (e: MailException) {
                    if (e.auth) Notifier.authFailed(app, a) else return Result.retry()
                } catch (_: Exception) {
                    return Result.retry()
                }
            }
            app.touch()
            // Actions encore dans leur délai d'annulation : on repasse plus tard.
            app.db.nextOpDue()?.let { due ->
                val delay = (due - System.currentTimeMillis()).coerceAtLeast(0) + 500
                val req = OneTimeWorkRequestBuilder<OpsWorker>().setConstraints(net).setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
                WorkManager.getInstance(applicationContext).enqueueUniqueWork("ops", ExistingWorkPolicy.APPEND_OR_REPLACE, req)
            }
            return Result.success()
        }
    }

    class SendWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
        override suspend fun doWork(): Result = when (Sender.send(inputData.getLong("id", 0))) {
            Sender.Result.Done -> Result.success()
            Sender.Result.Retry -> Result.retry()
            is Sender.Result.Failed -> Result.success()
        }
    }
}

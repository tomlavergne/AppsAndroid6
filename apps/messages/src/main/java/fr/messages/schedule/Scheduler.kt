package fr.messages.schedule

import android.content.Context
import android.net.Uri
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fr.messages.App
import fr.messages.data.Scheduled
import fr.messages.data.StoredFile
import fr.messages.data.Threads
import fr.messages.mms.Attachment
import fr.messages.notif.Notifier
import fr.messages.send.Outbox
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Envois programmés : un travail WorkManager par message, qui survit au redémarrage du téléphone.
 * L'heure est respectée à la minute près (Android peut regrouper les réveils en veille).
 */
object Scheduler {
    private fun name(id: Long) = "scheduled-$id"

    fun enqueue(ctx: Context, s: Scheduled) {
        val req = OneTimeWorkRequestBuilder<ScheduledWorker>()
            .setInitialDelay(maxOf(0, s.at - System.currentTimeMillis()), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(ScheduledWorker.KEY_ID to s.id))
            .build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(name(s.id), ExistingWorkPolicy.REPLACE, req)
    }

    fun cancel(ctx: Context, id: Long) {
        WorkManager.getInstance(ctx).cancelUniqueWork(name(id))
    }

    /** Programme un message : les pièces jointes sont copiées dans l'app pour rester lisibles. */
    fun add(ctx: Context, addresses: List<String>, text: String, attachments: List<Attachment>, subId: Int, at: Long): Scheduled {
        val dir = File(ctx.filesDir, "scheduled").apply { mkdirs() }
        val files = attachments.mapNotNull { a ->
            val f = File(dir, "${System.nanoTime()}-${a.name.replace(Regex("[^A-Za-z0-9._-]"), "_")}")
            runCatching {
                ctx.contentResolver.openInputStream(a.uri)!!.use { input -> f.outputStream().use { input.copyTo(it) } }
                StoredFile(f.absolutePath, a.mime, a.name)
            }.getOrNull()
        }
        val store = App.instance.store
        val id = store.saveScheduled(Scheduled(0, addresses, text, files, subId, at))
        val s = store.scheduled(id)!!
        enqueue(ctx, s)
        return s
    }

    fun delete(ctx: Context, s: Scheduled) {
        cancel(ctx, s.id)
        s.files.forEach { File(it.path).delete() }
        App.instance.store.deleteScheduled(s.id)
    }

    /** Envoie maintenant ; renvoie null si c'est parti, sinon l'erreur. */
    fun sendNow(ctx: Context, s: Scheduled): String? {
        cancel(ctx, s.id)
        val atts = s.files.filter { File(it.path).exists() }.map { Attachment(Uri.fromFile(File(it.path)), it.mime, it.name) }
        val err = Outbox.send(ctx, s.addresses, s.body, atts, s.subId)
        if (err == null) {
            delete(ctx, s)
        } else {
            App.instance.store.saveScheduled(s.copy(failed = true))
        }
        return err
    }
}

class ScheduledWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val s = App.instance.store.scheduled(inputData.getLong(KEY_ID, -1)) ?: return Result.success()
        val err = Scheduler.sendNow(applicationContext, s)
        if (err != null) {
            Notifier.failed(applicationContext, Threads.threadId(applicationContext, s.addresses), "Envoi programmé : $err")
        }
        return Result.success()
    }

    companion object {
        const val KEY_ID = "id"
    }
}

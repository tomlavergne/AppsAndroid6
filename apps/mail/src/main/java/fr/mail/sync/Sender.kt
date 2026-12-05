package fr.mail.sync

import fr.mail.App
import fr.mail.data.Db
import fr.mail.data.OutState
import fr.mail.data.Role
import fr.mail.mime.MimeBuilder
import fr.mail.mime.Text
import fr.mail.net.MailException
import fr.mail.net.Smtp
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException

/** Envoi d'un message de la boîte d'envoi : SMTP, copie dans Envoyés, brouillon retiré. */
object Sender {
    private val db: Db get() = App.instance.db

    sealed class Result {
        data object Done : Result()
        data object Retry : Result()
        data class Failed(val message: String) : Result()
    }

    suspend fun send(outboxId: Long): Result {
        val item = db.outboxItem(outboxId) ?: return Result.Done
        if (item.sendAt > System.currentTimeMillis() + 1000) return Result.Retry
        val d = db.draft(item.draftId) ?: run { db.unqueue(outboxId); return Result.Done }
        val a = db.account(d.accountId) ?: run { db.unqueue(outboxId); return Result.Done }
        db.setOutState(outboxId, OutState.SENDING)
        App.instance.touch()
        val msgId = MimeBuilder.messageId(Text.domain(a.email))
        val out = Ops.outgoing(a, d, msgId)
        val file = File(App.instance.cacheDir, "out/${item.id}.eml").apply { parentFile?.mkdirs() }
        try {
            file.outputStream().buffered().use { MimeBuilder.write(out, Ops.attachments(d), it) }
            Session.lock(a.id).withLock {
                Session.smtp(db, a).use { it.send(a.email, out.recipients, file) }
            }
        } catch (e: Smtp.PartialException) {
            // Parti pour les autres destinataires : on ne renvoie pas.
            finish(a.id, d, file)
            Notifier.sendFailed(App.instance, d.subject, "Non remis à : " + e.refused.joinToString(", "))
            return Result.Done
        } catch (e: MailException) {
            file.delete()
            return if (e.auth || e.message?.startsWith("Impossible de joindre") != true) fail(outboxId, d.subject, e.message ?: "Erreur", item.attempts)
            else retry(outboxId, e.message ?: "Pas de réseau", item.attempts, d.subject)
        } catch (e: IOException) {
            file.delete()
            return retry(outboxId, "Pas de réseau", item.attempts, d.subject)
        }
        // Copie dans « Envoyés » (sauf si le serveur le fait lui-même), réponse marquée.
        if (!a.servers.savesSent) runCatching {
            Session.lock(a.id).withLock {
                Session.imap(db, a).use { imap ->
                    val sent = db.folderByRole(a.id, Role.SENT) ?: run {
                        runCatching { imap.create("Envoyés") }
                        Sync.listFolders(imap, a)
                        db.folderByRole(a.id, Role.SENT)
                    }
                    sent?.let { imap.append(it.raw, "\\Seen", file.readBytes()) }
                }
            }
        }
        finish(a.id, d, file)
        return Result.Done
    }

    private fun finish(accountId: Long, d: fr.mail.data.Draft, file: File) {
        file.delete()
        if (d.replyMsg > 0) db.message(d.replyMsg)?.let { Ops.setAnswered(listOf(it)) }
        Ops.deleteServerDraft(accountId, d.serverFolder, d.serverUid)
        db.outboxForDraft(d.id)?.let { db.unqueue(it.id) }
        db.deleteDraft(d.id)
        App.instance.touch()
        // Le message envoyé apparaît dans Envoyés et dans son fil.
        Work.syncNow()
    }

    private fun retry(id: Long, msg: String, attempts: Int, subject: String): Result {
        if (attempts >= 8) return fail(id, subject, msg, attempts)
        db.setOutState(id, OutState.QUEUED, msg, attemptsInc = true)
        App.instance.touch()
        return Result.Retry
    }

    private fun fail(id: Long, subject: String, msg: String, attempts: Int): Result {
        db.setOutState(id, OutState.FAILED, msg, attemptsInc = true)
        App.instance.touch()
        Notifier.sendFailed(App.instance, subject, msg)
        return Result.Failed(msg)
    }
}

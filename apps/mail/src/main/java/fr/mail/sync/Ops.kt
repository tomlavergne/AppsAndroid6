package fr.mail.sync

import fr.mail.App
import fr.mail.data.Account
import fr.mail.data.Db
import fr.mail.data.Db.OpKind
import fr.mail.data.Folder
import fr.mail.data.Msg
import fr.mail.data.Role
import fr.mail.mime.Address
import fr.mail.mime.Attachment
import fr.mail.mime.Mime
import fr.mail.mime.MimeBuilder
import fr.mail.mime.Outgoing
import fr.mail.net.Imap
import fr.mail.net.ImapParse
import fr.mail.net.MailException
import java.io.File
import java.io.IOException
import java.util.TimeZone

/**
 * Actions sur les messages : faites tout de suite sur le téléphone, puis sur le serveur (dès que
 * possible, après le délai d'annulation pour les déplacements et suppressions).
 */
object Ops {
    private val db: Db get() = App.instance.db

    /** Délai pendant lequel « Annuler » reste possible. */
    const val UNDO_MS = 8_000L

    /** De quoi défaire un déplacement : actions à retirer, messages à remettre. */
    class Undo(val ops: List<Long>, val restore: List<Triple<Long, Long, Long>>)

    fun setSeen(msgs: List<Msg>, seen: Boolean) = flag(msgs.filter { it.seen != seen }, "\\Seen", seen) { db.setFlags(it.id, seen = seen) }

    fun setFlagged(msgs: List<Msg>, flagged: Boolean) = flag(msgs.filter { it.flagged != flagged }, "\\Flagged", flagged) { db.setFlags(it.id, flagged = flagged) }

    fun setAnswered(msgs: List<Msg>) = flag(msgs.filter { !it.answered }, "\\Answered", true) { db.setFlags(it.id, answered = true) }

    private fun flag(msgs: List<Msg>, flag: String, value: Boolean, local: (Msg) -> Unit) {
        if (msgs.isEmpty()) return
        msgs.forEach(local)
        for ((key, list) in msgs.filter { it.uid > 0 }.groupBy { it.accountId to it.folderId }) {
            db.addOp(key.first, OpKind.FLAG, folderId = key.second, uids = list.map { it.uid }, flag = flag, value = value)
        }
        App.instance.touch()
        Work.ops(0)
    }

    /** Déplace des messages vers [dest] (même compte). */
    fun move(msgs: List<Msg>, dest: Folder): Undo {
        val ops = ArrayList<Long>()
        val restore = ArrayList<Triple<Long, Long, Long>>()
        val due = System.currentTimeMillis() + UNDO_MS
        for ((folderId, list) in msgs.filter { it.accountId == dest.accountId && it.folderId != dest.id }.groupBy { it.folderId }) {
            val withUid = list.filter { it.uid > 0 }
            if (withUid.isNotEmpty()) ops += db.addOp(dest.accountId, OpKind.MOVE, folderId = folderId, uids = withUid.map { it.uid }, destId = dest.id,
                msgIds = withUid.map { it.id }, due = due)
            for (m in list) { restore += Triple(m.id, m.folderId, m.uid); db.moveLocal(m.id, dest.id) }
        }
        App.instance.touch()
        Work.ops(UNDO_MS + 1000)
        return Undo(ops, restore)
    }

    /** Dossier d'archivage du compte (Archives, sinon « Tous les messages » de Gmail). */
    fun archiveFolder(accountId: Long): Folder? = db.folderByRole(accountId, Role.ARCHIVE) ?: db.folderByRole(accountId, Role.ALL)

    /** Corbeille ; dans la corbeille (ou sans corbeille) : suppression définitive. */
    fun trash(msgs: List<Msg>): Undo {
        val ops = ArrayList<Long>()
        val restore = ArrayList<Triple<Long, Long, Long>>()
        for ((acc, list) in msgs.groupBy { it.accountId }) {
            val trash = db.folderByRole(acc, Role.TRASH)
            val (inTrash, others) = list.partition { trash == null || it.folderId == trash.id }
            if (trash != null && others.isNotEmpty()) move(others, trash).let { ops += it.ops; restore += it.restore }
            if (inTrash.isNotEmpty()) deleteForever(inTrash)
        }
        return Undo(ops, restore)
    }

    fun deleteForever(msgs: List<Msg>) {
        for ((key, list) in msgs.filter { it.uid > 0 }.groupBy { it.accountId to it.folderId }) {
            db.addOp(key.first, OpKind.DELETE, folderId = key.second, uids = list.map { it.uid })
        }
        db.deleteMessages(msgs.map { it.id })
        App.instance.touch()
        Work.ops(0)
    }

    fun undo(u: Undo) {
        u.ops.forEach { db.deleteOp(it) }
        for ((id, folder, uid) in u.restore) db.restoreLocal(id, folder, uid)
        App.instance.touch()
    }

    /** Copie le brouillon sur le serveur (dossier Brouillons) dès que possible. */
    fun saveDraft(draftId: Long, accountId: Long) {
        db.addOp(accountId, OpKind.SAVE_DRAFT, draftId = draftId)
        Work.ops(0)
    }

    fun deleteServerDraft(accountId: Long, folderId: Long, uid: Long) {
        if (folderId == 0L || uid == 0L) return
        db.addOp(accountId, OpKind.DELETE_DRAFT, folderId = folderId, uids = listOf(uid))
        // La copie disparaît tout de suite de la liste.
        db.uids(folderId)[uid]?.let { db.deleteMessages(listOf(it[0])) }
        Work.ops(0)
    }

    /**
     * Fait sur le serveur les actions dues. Refus du serveur (message déjà supprimé…) : l'action est
     * abandonnée ; erreur réseau : elle reste pour la prochaine fois.
     */
    fun run(imap: Imap, a: Account) {
        val now = System.currentTimeMillis()
        for (op in db.ops(a.id, now)) {
            try {
                when (op.kind) {
                    OpKind.FLAG -> db.folder(op.folderId)?.let { f ->
                        imap.select(f.raw)
                        imap.store(Imap.set(op.uids), op.value, op.flag ?: "\\Seen")
                    }
                    OpKind.MOVE -> {
                        val src = db.folder(op.folderId)
                        val dest = db.folder(op.destId)
                        if (src != null && dest != null) {
                            imap.select(src.raw)
                            imap.move(Imap.set(op.uids), dest.raw)
                        }
                    }
                    OpKind.DELETE, OpKind.DELETE_DRAFT -> db.folder(op.folderId)?.let { f ->
                        imap.select(f.raw)
                        imap.delete(Imap.set(op.uids))
                    }
                    OpKind.SAVE_DRAFT -> uploadDraft(imap, a, op.draftId)
                }
                db.deleteOp(op.id)
            } catch (e: MailException) {
                if (e.auth) throw e
                db.deleteOp(op.id)
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                db.deleteOp(op.id)
            }
        }
    }

    private fun uploadDraft(imap: Imap, a: Account, draftId: Long) {
        val d = db.draft(draftId) ?: return
        if (d.uploaded) return
        // Déjà dans la boîte d'envoi : inutile de le copier.
        if (db.outboxForDraft(d.id) != null) return
        var folder = db.folderByRole(a.id, Role.DRAFTS)
        if (folder == null) {
            runCatching { imap.create("Brouillons") }
            Sync.listFolders(imap, a)
            folder = db.folderByRole(a.id, Role.DRAFTS) ?: return
        }
        val msgId = MimeBuilder.messageId(fr.mail.mime.Text.domain(a.email))
        val bytes = MimeBuilder.build(outgoing(a, d, msgId), attachments(d))
        val uid = imap.append(folder.raw, "\\Seen \\Draft", bytes)
            ?: run { imap.select(folder.raw); imap.search("HEADER", "Message-ID", ImapParse.quote("<$msgId>")).maxOrNull() }
        val old = d.serverUid to d.serverFolder
        db.setDraftServer(d.id, folder.id, uid ?: 0)
        if (old.first > 0 && old.second > 0) runCatching {
            db.folder(old.second)?.let { f -> imap.select(f.raw); imap.delete("${old.first}") }
            db.uids(old.second)[old.first]?.let { db.deleteMessages(listOf(it[0])) }
        }
    }

    /** Message à envoyer (ou à ranger en brouillon) d'après un brouillon. */
    fun outgoing(a: Account, d: fr.mail.data.Draft, messageId: String): Outgoing {
        val now = System.currentTimeMillis()
        return Outgoing(
            from = Address(a.name, a.email),
            to = Mime.addresses(d.to), cc = Mime.addresses(d.cc), bcc = Mime.addresses(d.bcc),
            subject = d.subject, text = d.body, inReplyTo = d.inReplyTo,
            references = (d.references + listOfNotNull(d.inReplyTo)).distinct().takeLast(20),
            date = now, offsetMin = TimeZone.getDefault().getOffset(now) / 60_000, messageId = messageId,
        )
    }

    fun attachments(d: fr.mail.data.Draft): List<Attachment> =
        d.files.filter { File(it.path).exists() }.map { f -> Attachment(f.name, f.type) { File(f.path).inputStream() } }
}

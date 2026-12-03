package fr.messages.mms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony.Mms
import fr.messages.data.Blocklist
import fr.messages.data.Phone
import fr.messages.data.Sims
import fr.messages.data.Threads
import fr.messages.notif.Notifier

/**
 * Réception d'un MMS en deux temps : l'avis (WAP push) est enregistré tel quel, puis le message
 * est téléchargé par le service MMS du système. Une fois récupéré, il remplace l'avis.
 */
object MmsReceiver {
    /** Avis de MMS reçu par [WapPushReceiver]. */
    fun onPush(ctx: Context, data: ByteArray, subId: Int) {
        val pdu = runCatching { PduParser.parse(data) }.getOrNull() ?: return
        if (pdu.type != Pdu.NOTIFICATION_IND) return
        val location = pdu.contentLocation ?: return
        val from = pdu.from.orEmpty()
        if (from.isNotEmpty() && Blocklist.isBlocked(ctx, from)) return
        // Le réseau renvoie parfois le même avis : on ne le garde qu'une fois.
        val exists = ctx.contentResolver.query(Mms.CONTENT_URI, arrayOf(Mms._ID), "${Mms.CONTENT_LOCATION}=?", arrayOf(location), null)
            ?.use { it.count > 0 } ?: false
        if (exists) return
        val threadId = Threads.threadId(ctx, listOf(from.ifEmpty { "inconnu" }))
        val uri = MmsStore.insert(
            ctx, pdu, Mms.MESSAGE_BOX_INBOX, threadId, subId, read = false, dateMs = System.currentTimeMillis(), contentLocation = location,
        ) ?: return
        download(ctx, uri, location, pdu.transactionId.orEmpty(), subId)
    }

    /** Lance (ou relance) le téléchargement d'un MMS annoncé. */
    fun download(ctx: Context, notification: Uri, location: String, transactionId: String, subId: Int) {
        val name = "dl-${notification.lastPathSegment}-${System.currentTimeMillis()}.pdu"
        try {
            MmsFileProvider.file(ctx, name).apply { delete(); createNewFile() }
            val i = Intent(ctx, MmsStatusReceiver::class.java).setAction(MmsStatusReceiver.ACTION_DOWNLOADED)
                .setData(notification).putExtra(MmsStatusReceiver.EXTRA_FILE, name)
                .putExtra(MmsStatusReceiver.EXTRA_LOCATION, location).putExtra(MmsStatusReceiver.EXTRA_TID, transactionId)
                .putExtra(MmsStatusReceiver.EXTRA_SUB, subId)
            val pi = PendingIntent.getBroadcast(ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or MmsSender.mutable())
            Sims.manager(ctx, subId).downloadMultimediaMessage(ctx, location, MmsFileProvider.uri(ctx, name), null, pi)
        } catch (e: Exception) {
            MmsFileProvider.file(ctx, name).delete()
            Notifier.onMessage(ctx, Threads.threadOfMms(ctx, notification))
        }
    }

    /** Relance le téléchargement d'un MMS non récupéré, depuis la conversation. */
    fun retry(ctx: Context, mmsId: Long) {
        val uri = Threads.mmsUri(mmsId)
        ctx.contentResolver.query(uri, arrayOf(Mms.CONTENT_LOCATION, Mms.TRANSACTION_ID, Mms.SUBSCRIPTION_ID), null, null, null)?.use {
            if (it.moveToFirst() && it.getString(0) != null) download(ctx, uri, it.getString(0), it.getString(1).orEmpty(), it.getInt(2))
        }
    }

    /** Message téléchargé : enregistré dans sa conversation à la place de l'avis. */
    fun onDownloaded(ctx: Context, notification: Uri, bytes: ByteArray, subId: Int, location: String, transactionId: String): Boolean {
        val pdu = runCatching { PduParser.parse(bytes) }.getOrNull() ?: return false
        if (pdu.type != Pdu.RETRIEVE_CONF) return false
        val own = Sims.ownNumbers(ctx)
        val from = pdu.from?.takeIf { it.isNotBlank() }
        var others = (pdu.to + pdu.cc).filter { a -> own.none { Phone.same(it, a) } }
        // Numéro de l'utilisateur inconnu : dans un MMS à deux, le seul destinataire, c'est lui.
        if (own.isEmpty() && pdu.to.size == 1 && pdu.cc.isEmpty()) others = emptyList()
        val participants = (listOfNotNull(from) + others).filter { it.isNotBlank() }.distinctBy { Phone.normalize(it) }
            .ifEmpty { listOf("inconnu") }
        val threadId = Threads.threadId(ctx, participants)
        val dateMs = if (pdu.date > 0) pdu.date * 1000 else System.currentTimeMillis()
        MmsStore.insert(ctx, pdu, Mms.MESSAGE_BOX_INBOX, threadId, subId, read = false, dateMs = dateMs, contentLocation = location)
            ?: return false
        ctx.contentResolver.delete(notification, null, null)
        Notifier.onMessage(ctx, threadId)
        acknowledge(ctx, pdu.transactionId ?: transactionId, subId)
        return true
    }

    /** Accusé de téléchargement au centre MMS (sinon certains opérateurs renvoient l'avis). */
    private fun acknowledge(ctx: Context, transactionId: String, subId: Int) {
        if (transactionId.isEmpty()) return
        val name = "ack-${System.currentTimeMillis()}.pdu"
        runCatching {
            MmsFileProvider.file(ctx, name).writeBytes(PduEncoder.notifyRespInd(transactionId))
            val i = Intent(ctx, MmsStatusReceiver::class.java).setAction(MmsStatusReceiver.ACTION_ACK)
                .setData(Uri.parse("ack:$name")).putExtra(MmsStatusReceiver.EXTRA_FILE, name)
            val pi = PendingIntent.getBroadcast(ctx, 1, i, PendingIntent.FLAG_UPDATE_CURRENT or MmsSender.mutable())
            Sims.manager(ctx, subId).sendMultimediaMessage(ctx, MmsFileProvider.uri(ctx, name), null, null, pi)
        }
    }
}

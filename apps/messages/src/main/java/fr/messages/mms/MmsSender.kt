package fr.messages.mms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony.Mms
import fr.messages.data.Phone
import fr.messages.data.Sims
import fr.messages.data.Threads

/**
 * Envoi d'un MMS : le message est enregistré dans la boîte d'envoi, encodé en PDU dans un
 * fichier, puis confié au service MMS du système. [MmsStatusReceiver] reçoit le résultat.
 */
object MmsSender {
    /** Envoie [text] et [media] (déjà préparés) à [addresses] ; renvoie l'URI du message. */
    fun send(ctx: Context, addresses: List<String>, text: String, media: List<PduPart>, subId: Int, report: Boolean): Uri? {
        val to = addresses.map { Phone.normalize(it) }.distinct()
        val content = buildList {
            addAll(media)
            if (text.isNotBlank()) add(PduPart.text(text))
        }
        val parts = listOf(PduEncoder.smil(content)) + content
        val pdu = Pdu(
            type = Pdu.SEND_REQ, transactionId = transactionId(), to = to, date = System.currentTimeMillis() / 1000,
            deliveryReport = report, contentType = Pdu.MULTIPART_RELATED, parts = parts,
        )
        val threadId = Threads.threadId(ctx, to)
        val uri = MmsStore.insert(ctx, pdu, Mms.MESSAGE_BOX_OUTBOX, threadId, subId, read = true, dateMs = System.currentTimeMillis())
            ?: return null
        transmit(ctx, uri, pdu, subId)
        return uri
    }

    /** Renvoie un MMS en échec à partir de ce qui est enregistré. */
    fun resend(ctx: Context, mmsId: Long, subId: Int, report: Boolean) {
        val uri = Threads.mmsUri(mmsId)
        val to = Threads.mmsAddresses(ctx, mmsId).filter { it.second == MmsStore.ADDR_TO || it.second == MmsStore.ADDR_CC }.map { it.first }
        val parts = MmsStore.readParts(ctx, mmsId)
        if (to.isEmpty() || parts.isEmpty()) return
        val pdu = Pdu(
            type = Pdu.SEND_REQ, transactionId = transactionId(), to = to, date = System.currentTimeMillis() / 1000,
            deliveryReport = report, contentType = Pdu.MULTIPART_RELATED, parts = parts,
        )
        MmsStore.setBox(ctx, uri, Mms.MESSAGE_BOX_OUTBOX)
        transmit(ctx, uri, pdu, subId)
    }

    private fun transmit(ctx: Context, uri: Uri, pdu: Pdu, subId: Int) {
        val name = "send-${uri.lastPathSegment}-${System.currentTimeMillis()}.pdu"
        try {
            MmsFileProvider.file(ctx, name).writeBytes(PduEncoder.encode(pdu))
            val i = Intent(ctx, MmsStatusReceiver::class.java).setAction(MmsStatusReceiver.ACTION_SENT)
                .setData(uri).putExtra(MmsStatusReceiver.EXTRA_FILE, name)
            val pi = PendingIntent.getBroadcast(ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or mutable())
            Sims.manager(ctx, subId).sendMultimediaMessage(ctx, MmsFileProvider.uri(ctx, name), null, null, pi)
        } catch (e: Exception) {
            MmsFileProvider.file(ctx, name).delete()
            MmsStore.setBox(ctx, uri, Mms.MESSAGE_BOX_FAILED)
        }
    }

    private fun transactionId() = "T" + java.lang.Long.toHexString(System.currentTimeMillis()) + (100..999).random()

    /** Le système ajoute la réponse du centre MMS à l'intent : il doit être modifiable. */
    fun mutable() = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
}

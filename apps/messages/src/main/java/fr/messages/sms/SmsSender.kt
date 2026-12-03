package fr.messages.sms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Telephony.Sms
import fr.messages.data.Sims
import fr.messages.data.Threads

/**
 * Envoi d'un SMS : il est d'abord écrit dans la boîte d'envoi, puis [SmsStatusReceiver] le passe
 * en « envoyé » ou « échec », et en « distribué » si l'accusé de réception arrive.
 */
object SmsSender {
    const val ACTION_SENT = "fr.messages.SMS_SENT"
    const val ACTION_DELIVERED = "fr.messages.SMS_DELIVERED"
    const val EXTRA_PART = "part"
    const val EXTRA_TOTAL = "total"

    fun send(ctx: Context, address: String, body: String, subId: Int, report: Boolean): Uri? {
        val threadId = Threads.threadId(ctx, listOf(address))
        val uri = Threads.insertOutgoingSms(ctx, address, body, threadId, subId, report) ?: return null
        transmit(ctx, uri, address, body, subId, report)
        return uri
    }

    /** Envoie (ou renvoie) un SMS déjà présent dans la base. */
    fun transmit(ctx: Context, uri: Uri, address: String, body: String, subId: Int, report: Boolean) {
        try {
            val sm = Sims.manager(ctx, subId)
            val parts = sm.divideMessage(body)
            val n = parts.size
            val sent = ArrayList<PendingIntent>(n)
            val delivered = ArrayList<PendingIntent>(n)
            for (i in 0 until n) {
                sent += pending(ctx, ACTION_SENT, uri, i, n)
                if (report) delivered += pending(ctx, ACTION_DELIVERED, uri, i, n)
            }
            Threads.setSmsType(ctx, uri, Sms.MESSAGE_TYPE_OUTBOX)
            sm.sendMultipartTextMessage(address, null, parts, sent, if (report) delivered else null)
        } catch (e: Exception) {
            Threads.setSmsType(ctx, uri, Sms.MESSAGE_TYPE_FAILED)
        }
    }

    private fun pending(ctx: Context, action: String, uri: Uri, part: Int, total: Int): PendingIntent {
        val i = Intent(ctx, SmsStatusReceiver::class.java).setAction(action)
            .setData(uri.buildUpon().fragment(part.toString()).build())
            .putExtra(EXTRA_PART, part).putExtra(EXTRA_TOTAL, total)
        // Mutable : le système y ajoute le PDU de l'accusé de réception.
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(ctx, 0, i, flags)
    }
}

package fr.messages.mms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Mms
import android.telephony.SmsManager
import fr.messages.App
import fr.messages.data.Threads
import fr.messages.notif.Notifier
import kotlinx.coroutines.launch

/** Fin d'un envoi ou d'un téléchargement de MMS par le service du système. */
class MmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val code = resultCode
        val file = intent.getStringExtra(EXTRA_FILE)?.let { MmsFileProvider.file(ctx, it) }
        val pending = goAsync()
        App.instance.scope.launch {
            try {
                when (intent.action) {
                    ACTION_SENT -> {
                        val uri = intent.data ?: return@launch
                        val conf = intent.getByteArrayExtra(SmsManager.EXTRA_MMS_DATA)?.let { runCatching { PduParser.parse(it) }.getOrNull() }
                        val ok = code == Activity.RESULT_OK && (conf == null || conf.responseStatus == 0 || conf.responseStatus == Pdu.RESPONSE_OK)
                        MmsStore.setBox(ctx, uri, if (ok) Mms.MESSAGE_BOX_SENT else Mms.MESSAGE_BOX_FAILED, conf?.messageId)
                        if (!ok) Notifier.failed(ctx, Threads.threadOfMms(ctx, uri))
                    }
                    ACTION_DOWNLOADED -> {
                        val uri = intent.data ?: return@launch
                        val bytes = if (code == Activity.RESULT_OK) file?.takeIf { it.exists() }?.readBytes() else null
                        val ok = bytes != null && bytes.isNotEmpty() && MmsReceiver.onDownloaded(
                            ctx, uri, bytes, intent.getIntExtra(EXTRA_SUB, -1),
                            intent.getStringExtra(EXTRA_LOCATION).orEmpty(), intent.getStringExtra(EXTRA_TID).orEmpty(),
                        )
                        // Échec : l'avis reste dans la conversation, avec « Télécharger ».
                        if (!ok) Notifier.onMessage(ctx, Threads.threadOfMms(ctx, uri))
                    }
                }
            } finally {
                file?.delete()
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_SENT = "fr.messages.MMS_SENT"
        const val ACTION_DOWNLOADED = "fr.messages.MMS_DOWNLOADED"
        const val ACTION_ACK = "fr.messages.MMS_ACK"
        const val EXTRA_FILE = "file"
        const val EXTRA_LOCATION = "location"
        const val EXTRA_TID = "tid"
        const val EXTRA_SUB = "sub"
    }
}

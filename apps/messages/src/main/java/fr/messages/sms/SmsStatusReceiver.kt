package fr.messages.sms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony.Sms
import android.telephony.SmsMessage
import fr.messages.App
import fr.messages.data.Threads
import fr.messages.notif.Notifier
import kotlinx.coroutines.launch

/** Résultat d'envoi et accusés de réception des SMS. */
class SmsStatusReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val uri = intent.data?.buildUpon()?.fragment(null)?.build() ?: return
        val part = intent.getIntExtra(SmsSender.EXTRA_PART, 0)
        val total = intent.getIntExtra(SmsSender.EXTRA_TOTAL, 1)
        val code = resultCode
        val pending = goAsync()
        App.instance.scope.launch {
            try {
                when (intent.action) {
                    SmsSender.ACTION_SENT -> if (code == Activity.RESULT_OK) {
                        if (part == total - 1) Threads.setSmsType(ctx, uri, Sms.MESSAGE_TYPE_SENT)
                    } else {
                        Threads.setSmsType(ctx, uri, Sms.MESSAGE_TYPE_FAILED, intent.getIntExtra("errorCode", code))
                        Notifier.failed(ctx, Threads.threadOfSms(ctx, uri))
                    }
                    SmsSender.ACTION_DELIVERED -> {
                        val pdu = intent.getByteArrayExtra("pdu") ?: return@launch
                        val format = intent.getStringExtra("format") ?: "3gpp"
                        val st = SmsMessage.createFromPdu(pdu, format)?.status ?: return@launch
                        Threads.setSmsStatus(ctx, uri, deliveryStatus(st, format))
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    /** Statut GSM (TP-Status) ou CDMA → statut du provider (0 = distribué, 32 = en attente, 64 = échec). */
    private fun deliveryStatus(st: Int, format: String): Int {
        if (format == "3gpp2") {
            return when ((st shr 24) and 0x03) {
                0 -> Sms.STATUS_COMPLETE
                2 -> Sms.STATUS_PENDING
                else -> Sms.STATUS_FAILED
            }
        }
        return when {
            st < 0x20 -> Sms.STATUS_COMPLETE
            st < 0x40 -> Sms.STATUS_PENDING
            else -> Sms.STATUS_FAILED
        }
    }
}

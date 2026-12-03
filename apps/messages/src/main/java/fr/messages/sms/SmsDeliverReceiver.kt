package fr.messages.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import fr.messages.App
import fr.messages.data.Blocklist
import fr.messages.data.Sims
import fr.messages.data.Threads
import fr.messages.notif.Notifier
import kotlinx.coroutines.launch

/** SMS reçu : seule l'app par défaut le reçoit, et c'est à elle de l'enregistrer. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_DELIVER_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent)?.filterNotNull().orEmpty()
        if (parts.isEmpty()) return
        val subId = Sims.fromIntent(intent)
        val pending = goAsync()
        App.instance.scope.launch {
            try {
                val first = parts.first()
                val address = first.displayOriginatingAddress ?: first.originatingAddress ?: return@launch
                if (Blocklist.isBlocked(ctx, address)) return@launch
                val body = parts.joinToString("") { it.displayMessageBody.orEmpty() }
                val uri = Threads.insertIncomingSms(ctx, address, body, first.timestampMillis, subId) ?: return@launch
                Notifier.onMessage(ctx, Threads.threadOfSms(ctx, uri))
            } finally {
                pending.finish()
            }
        }
    }
}

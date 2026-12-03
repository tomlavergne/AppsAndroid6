package fr.messages.mms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import fr.messages.App
import fr.messages.data.Sims
import kotlinx.coroutines.launch

/** Avis de MMS (WAP push) : seule l'app par défaut le reçoit. */
class WapPushReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val data = intent.getByteArrayExtra("data") ?: return
        val subId = Sims.fromIntent(intent)
        val pending = goAsync()
        App.instance.scope.launch {
            try {
                MmsReceiver.onPush(ctx, data, subId)
            } finally {
                pending.finish()
            }
        }
    }
}

package fr.messages.sms

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.telephony.TelephonyManager
import fr.messages.App
import fr.messages.data.Phone
import fr.messages.send.Outbox
import kotlinx.coroutines.launch

/** « Répondre par message » depuis l'écran d'appel entrant : envoi sans interface. */
class HeadlessSmsSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        val to = Phone.fromUri(intent?.data?.schemeSpecificPart.orEmpty())
        if (intent?.action != TelephonyManager.ACTION_RESPOND_VIA_MESSAGE || text.isNullOrBlank() || to.isEmpty()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        App.instance.scope.launch {
            try {
                Outbox.send(this@HeadlessSmsSendService, to, text, emptyList(), -1)
            } finally {
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }
}

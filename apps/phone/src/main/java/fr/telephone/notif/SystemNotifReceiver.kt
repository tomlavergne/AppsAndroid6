package fr.telephone.notif

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.content.IntentCompat
import fr.telephone.App
import fr.telephone.data.CallLogRepo
import kotlinx.coroutines.launch

/**
 * Android 8+ confie au composeur par défaut les notifications d'appels manqués et de message
 * vocal (avant, Android les affiche lui-même).
 */
class SystemNotifReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < 26) return
        val app = ctx.applicationContext
        when (intent.action) {
            TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION -> {
                val count = intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0)
                if (count <= 0) { Notifier.cancelMissed(app); return }
                val pending = goAsync()
                App.instance.scope.launch {
                    try { Notifier.missed(app, CallLogRepo.newMissed(app)) } finally { pending.finish() }
                }
            }
            TelephonyManager.ACTION_SHOW_VOICEMAIL_NOTIFICATION -> {
                val count = intent.getIntExtra(TelephonyManager.EXTRA_NOTIFICATION_COUNT, 0)
                val call = IntentCompat.getParcelableExtra(intent, TelephonyManager.EXTRA_CALL_VOICEMAIL_INTENT, PendingIntent::class.java)
                Notifier.voicemail(app, count, call)
            }
        }
    }
}

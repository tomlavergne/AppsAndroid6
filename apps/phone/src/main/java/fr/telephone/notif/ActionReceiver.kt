package fr.telephone.notif

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import fr.telephone.App
import fr.telephone.call.Calls
import fr.telephone.call.Dialer
import fr.telephone.data.CallLogRepo
import kotlinx.coroutines.launch

/** Boutons des notifications qui n'ouvrent pas d'écran. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val app = ctx.applicationContext
        when (intent.action) {
            ACTION_DECLINE -> Calls.decline()
            ACTION_HANGUP -> Calls.hangup()
            ACTION_VOICEMAIL -> Dialer.voicemail(app)
            ACTION_CALLBACK -> {
                seen(app)
                intent.getStringExtra(EXTRA_NUMBER)?.let { Dialer.call(app, it) }
            }
            ACTION_MISSED_SEEN -> seen(app)
        }
    }

    private fun seen(ctx: Context) {
        Notifier.cancelMissed(ctx)
        Dialer.cancelMissedNotification(ctx)
        val pending = goAsync()
        App.instance.scope.launch {
            try { CallLogRepo.markMissedSeen(ctx) } finally { pending.finish() }
        }
    }

    companion object {
        const val ACTION_DECLINE = "fr.telephone.DECLINE"
        const val ACTION_HANGUP = "fr.telephone.HANGUP"
        const val ACTION_CALLBACK = "fr.telephone.CALLBACK"
        const val ACTION_MISSED_SEEN = "fr.telephone.MISSED_SEEN"
        const val ACTION_VOICEMAIL = "fr.telephone.VOICEMAIL"
        const val EXTRA_NUMBER = "number"
    }
}

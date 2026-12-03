package fr.messages.notif

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import fr.messages.App
import fr.messages.data.Threads
import fr.messages.send.Outbox
import kotlinx.coroutines.launch

/** Actions des notifications : réponse rapide et « Lu ». */
class NotifActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val threadId = intent.getLongExtra(EXTRA_THREAD, -1)
        if (threadId < 0) return
        val reply = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifier.KEY_REPLY)?.toString()
        val pending = goAsync()
        App.instance.scope.launch {
            try {
                if (intent.action == ACTION_REPLY && !reply.isNullOrBlank()) {
                    val err = Outbox.send(ctx, Threads.addressesOf(ctx, threadId), reply, emptyList(), Threads.lastSubId(ctx, threadId))
                    if (err != null) Notifier.failed(ctx, threadId, err)
                }
                Threads.markRead(ctx, threadId)
                Notifier.cancel(ctx, threadId)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_REPLY = "fr.messages.REPLY"
        const val ACTION_READ = "fr.messages.READ"
        const val EXTRA_THREAD = "thread"
    }
}

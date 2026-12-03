package fr.messages.notif

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.app.TaskStackBuilder
import androidx.core.graphics.drawable.IconCompat
import fr.messages.App
import fr.messages.R
import fr.messages.data.Threads
import fr.messages.ui.ThreadActivity

/** Une notification par conversation, avec « Répondre » (sans ouvrir l'app) et « Lu ». */
object Notifier {
    private const val CHANNEL = "messages"
    private const val CHANNEL_ERRORS = "errors"
    private const val TAG = "thread"
    private const val TAG_FAILED = "failed"
    const val KEY_REPLY = "reply"

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Messages reçus", NotificationManager.IMPORTANCE_HIGH).apply {
            enableVibration(true); setShowBadge(true)
        })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ERRORS, "Échecs d'envoi", NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** Nouveau message dans [threadId] : notification, sauf si la conversation est à l'écran. */
    fun onMessage(ctx: Context, threadId: Long) {
        if (threadId < 0) return
        App.instance.touch()
        if (App.instance.visibleThread == threadId) return
        show(ctx, threadId)
    }

    /** Met à jour la notification d'une conversation avec ses messages non lus (ou la retire). */
    @SuppressLint("MissingPermission")
    fun show(ctx: Context, threadId: Long) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val app = App.instance
        val addresses = Threads.addressesOf(ctx, threadId)
        val group = addresses.size > 1
        val unread = Threads.unread(ctx, threadId, group, addresses.firstOrNull().orEmpty())
        if (unread.isEmpty()) { cancel(ctx, threadId); return }
        val me = Person.Builder().setName("Moi").setKey("me").build()
        val style = NotificationCompat.MessagingStyle(me)
        if (group) { style.conversationTitle = app.contacts.title(addresses); style.isGroupConversation = true }
        val people = HashMap<String, Person>()
        unread.forEach { m ->
            val p = people.getOrPut(m.address) {
                val c = app.contacts.get(m.address)
                Person.Builder().setName(c.name ?: app.contacts.name(m.address)).setKey(m.address)
                    .apply { c.photo?.let { setIcon(IconCompat.createWithBitmap(round(it))) } }.build()
            }
            style.addMessage(m.preview(), m.date, p)
        }
        val id = threadId.toInt()
        val open = TaskStackBuilder.create(ctx).addNextIntentWithParentStack(ThreadActivity.intent(ctx, threadId))
            .getPendingIntent(id, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val reply = RemoteInput.Builder(KEY_REPLY).setLabel("Répondre").build()
        val replyPi = PendingIntent.getBroadcast(
            ctx, id, action(ctx, NotifActionReceiver.ACTION_REPLY, threadId),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
        )
        val readPi = PendingIntent.getBroadcast(
            ctx, id, action(ctx, NotifActionReceiver.ACTION_READ, threadId), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setWhen(unread.last().date)
            .setShowWhen(true)
            .setNumber(unread.size)
            .addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_send, "Répondre", replyPi).addRemoteInput(reply)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).build()
            )
            .addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_done_all, "Lu", readPi)
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).setShowsUserInterface(false).build()
            )
            .build()
        runCatching { nm.notify(TAG, id, n) }
    }

    private fun action(ctx: Context, action: String, threadId: Long) =
        Intent(ctx, NotifActionReceiver::class.java).setAction(action).putExtra(NotifActionReceiver.EXTRA_THREAD, threadId)

    fun cancel(ctx: Context, threadId: Long) {
        NotificationManagerCompat.from(ctx).cancel(TAG, threadId.toInt())
        NotificationManagerCompat.from(ctx).cancel(TAG_FAILED, threadId.toInt())
    }

    /** Message non envoyé (SMS, MMS ou envoi programmé). */
    @SuppressLint("MissingPermission")
    fun failed(ctx: Context, threadId: Long, text: String = "Le message n'a pas pu être envoyé") {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled() || threadId < 0) return
        val title = App.instance.contacts.title(Threads.addressesOf(ctx, threadId))
        val open = TaskStackBuilder.create(ctx).addNextIntentWithParentStack(ThreadActivity.intent(ctx, threadId))
            .getPendingIntent(threadId.toInt(), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL_ERRORS)
            .setSmallIcon(R.drawable.ic_error)
            .setContentTitle("Échec de l'envoi · $title")
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(TAG_FAILED, threadId.toInt(), n) }
    }

    private fun round(src: Bitmap): Bitmap {
        val size = minOf(src.width, src.height)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        p.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        c.drawBitmap(src, ((size - src.width) / 2).toFloat(), ((size - src.height) / 2).toFloat(), p)
        return out
    }
}

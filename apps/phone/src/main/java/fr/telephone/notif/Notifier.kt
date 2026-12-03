package fr.telephone.notif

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
import android.telecom.Call
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.telephone.App
import fr.telephone.MainActivity
import fr.telephone.R
import fr.telephone.call.Calls
import fr.telephone.call.isHidden
import fr.telephone.call.number
import fr.telephone.call.st
import fr.telephone.data.CallEntry
import fr.telephone.data.Phone
import fr.telephone.ui.Fmt
import fr.telephone.ui.InCallActivity

/** Notifications : appel entrant (plein écran), appel en cours, appels manqués, messagerie vocale. */
object Notifier {
    private const val CH_INCOMING = "incoming"
    private const val CH_ONGOING = "ongoing"
    private const val CH_MISSED = "missed"
    private const val CH_VOICEMAIL = "voicemail"
    private const val ID_CALL = 1
    private const val ID_MISSED = 2
    private const val ID_VOICEMAIL = 3

    private val IMMUTABLE = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        // Android sonne déjà : le canal des appels entrants reste muet.
        nm.createNotificationChannel(NotificationChannel(CH_INCOMING, "Appels entrants", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false); setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(CH_ONGOING, "Appel en cours", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        nm.createNotificationChannel(NotificationChannel(CH_MISSED, "Appels manqués", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_VOICEMAIL, "Messagerie vocale", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun broadcast(ctx: Context, action: String, code: Int, number: String? = null) = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, ActionReceiver::class.java).setAction(action).apply { number?.let { putExtra(ActionReceiver.EXTRA_NUMBER, it) } },
        IMMUTABLE,
    )

    private fun inCall(ctx: Context, answer: Boolean) = PendingIntent.getActivity(
        ctx, if (answer) 11 else 10, InCallActivity.intent(ctx).putExtra(InCallActivity.EXTRA_ANSWER, answer), IMMUTABLE,
    )

    /** Notification de l'appel : entrant, en cours, ou retirée s'il n'y a plus d'appel. */
    @SuppressLint("MissingPermission")
    fun updateCall(ctx: Context) {
        val nm = NotificationManagerCompat.from(ctx)
        val call = Calls.primary()
        if (call == null || call.st() == Call.STATE_DISCONNECTED) { nm.cancel(ID_CALL); return }
        val app = App.instance
        val number = call.number()
        val name = if (call.isHidden()) "Numéro masqué" else app.contacts.name(number)
        val photo = if (call.isHidden()) null else app.contacts.get(number).photo
        val ringing = call.st() == Call.STATE_RINGING
        val n = NotificationCompat.Builder(ctx, if (ringing) CH_INCOMING else CH_ONGOING)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(name)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setOnlyAlertOnce(!ringing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(inCall(ctx, false))
        photo?.let { n.setLargeIcon(round(it)) }
        if (ringing) {
            n.setContentText("Appel entrant")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setFullScreenIntent(inCall(ctx, false), true)
                .addAction(R.drawable.ic_call_end, "Refuser", broadcast(ctx, ActionReceiver.ACTION_DECLINE, 20))
                .addAction(R.drawable.ic_call, "Décrocher", inCall(ctx, true))
        } else {
            val connected = call.details.connectTimeMillis
            n.setContentText(statusText(call)).setPriority(NotificationCompat.PRIORITY_LOW)
            if (call.st() == Call.STATE_ACTIVE && connected > 0) n.setUsesChronometer(true).setWhen(connected).setShowWhen(true)
            else n.setShowWhen(false)
            n.addAction(R.drawable.ic_call_end, "Raccrocher", broadcast(ctx, ActionReceiver.ACTION_HANGUP, 21))
        }
        runCatching { nm.notify(ID_CALL, n.build()) }
    }

    fun statusText(call: Call): String = when (call.st()) {
        Call.STATE_RINGING -> "Appel entrant"
        Call.STATE_ACTIVE -> "Appel en cours"
        Call.STATE_HOLDING -> "En attente"
        Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Appel terminé"
        Call.STATE_SELECT_PHONE_ACCOUNT -> "Choisir la SIM"
        else -> "Appel…"
    }

    /** Appels manqués non vus : une notification avec Rappeler et Message (un seul numéro), ou la liste. */
    @SuppressLint("MissingPermission")
    fun missed(ctx: Context, calls: List<CallEntry>) {
        val nm = NotificationManagerCompat.from(ctx)
        if (calls.isEmpty()) { nm.cancel(ID_MISSED); return }
        val app = App.instance
        val last = calls.first()
        val sameNumber = calls.all { if (last.hidden) it.hidden else !it.hidden && Phone.same(it.number, last.number) }
        val name = app.contacts.name(last.number, last.cachedName)
        val open = PendingIntent.getActivity(ctx, 30, MainActivity.missedIntent(ctx), IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CH_MISSED)
            .setSmallIcon(R.drawable.ic_notif_missed)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setAutoCancel(true)
            .setWhen(last.date).setShowWhen(true)
            .setContentIntent(open)
            .setDeleteIntent(broadcast(ctx, ActionReceiver.ACTION_MISSED_SEEN, 31))
            .setNumber(calls.size)
        if (sameNumber) {
            n.setContentTitle(if (calls.size == 1) "Appel manqué" else "${calls.size} appels manqués")
                .setContentText(name)
            if (!last.hidden) {
                app.contacts.get(last.number).photo?.let { n.setLargeIcon(round(it)) }
                n.addAction(R.drawable.ic_call, "Rappeler", broadcast(ctx, ActionReceiver.ACTION_CALLBACK, 32, last.number))
                n.addAction(R.drawable.ic_chat, "Message", PendingIntent.getActivity(ctx, 33, MainActivity.smsIntent(ctx, last.number), IMMUTABLE))
            }
        } else {
            val style = NotificationCompat.InboxStyle()
            calls.take(6).forEach { style.addLine("${Fmt.time(it.date)}  ${app.contacts.name(it.number, it.cachedName)}") }
            n.setContentTitle("${calls.size} appels manqués").setContentText(calls.map { app.contacts.name(it.number, it.cachedName) }.distinct().joinToString(", "))
                .setStyle(style)
        }
        runCatching { nm.notify(ID_MISSED, n.build()) }
    }

    fun cancelMissed(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID_MISSED)

    /** Message vocal en attente (Android 8+, confié par le système). [count] 0 : retirée. */
    @SuppressLint("MissingPermission")
    fun voicemail(ctx: Context, count: Int, callIntent: PendingIntent?) {
        val nm = NotificationManagerCompat.from(ctx)
        if (count <= 0) { nm.cancel(ID_VOICEMAIL); return }
        val call = callIntent ?: broadcast(ctx, ActionReceiver.ACTION_VOICEMAIL, 40)
        val n = NotificationCompat.Builder(ctx, CH_VOICEMAIL)
            .setSmallIcon(R.drawable.ic_notif_voicemail)
            .setContentTitle(if (count == 1) "Nouveau message vocal" else "$count nouveaux messages vocaux")
            .setContentText("Toucher pour appeler la messagerie")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(call)
            .setAutoCancel(true)
            .addAction(R.drawable.ic_voicemail, "Appeler la messagerie", call)
        runCatching { nm.notify(ID_VOICEMAIL, n.build()) }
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

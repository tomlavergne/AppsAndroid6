package fr.store.notif

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import fr.store.App
import fr.store.MainActivity
import fr.store.R
import fr.store.data.Entry
import fr.store.data.Resolver

/** « 3 mises à jour disponibles », « Contacts mis à jour », échecs d'installation automatique. */
object Notifier {
    private const val CHANNEL_UPDATES = "updates"
    private const val CHANNEL_DONE = "installed"
    private const val ID_UPDATES = 1
    private const val ID_DONE = 2
    private const val ID_FAILED = 3

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_UPDATES, "Mises à jour disponibles", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Mises à jour installées", NotificationManager.IMPORTANCE_LOW))
    }

    private fun open(ctx: Context) = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, id: Int, n: NotificationCompat.Builder) {
        val nm = NotificationManagerCompat.from(ctx)
        if (nm.areNotificationsEnabled()) runCatching { nm.notify(id, n.build()) }
    }

    /**
     * Signale les mises à jour disponibles ; retire la notification s'il n'y en a plus (version
     * retirée, mise à jour faite ailleurs). Les mêmes mises à jour ne sont signalées qu'une fois.
     */
    fun updates(ctx: Context, entries: List<Entry>) {
        val prefs = App.instance.prefs
        val updates = Resolver.updates(entries)
        val key = updates.joinToString(",") { "${it.pkg}:${it.best?.versionCode}" }
        if (updates.isEmpty()) {
            NotificationManagerCompat.from(ctx).cancel(ID_UPDATES)
            prefs.notified = ""
            return
        }
        if (key == prefs.notified) return
        prefs.notified = key
        val names = updates.joinToString(", ") { it.app.name }
        val title = if (updates.size == 1) "Mise à jour disponible" else "${updates.size} mises à jour disponibles"
        post(
            ctx, ID_UPDATES,
            NotificationCompat.Builder(ctx, CHANNEL_UPDATES)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(title)
                .setContentText(names)
                .setStyle(NotificationCompat.BigTextStyle().bigText(names))
                .setContentIntent(open(ctx))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true),
        )
    }

    /** Après une installation : la notification suit l'état réel. */
    fun refreshUpdates(ctx: Context) {
        val prefs = App.instance.prefs
        val updates = Resolver.updates(App.instance.entries.value)
        if (updates.isEmpty()) {
            NotificationManagerCompat.from(ctx).cancel(ID_UPDATES)
            prefs.notified = ""
        }
    }

    fun installed(ctx: Context, name: String) = post(
        ctx, ID_DONE,
        NotificationCompat.Builder(ctx, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("$name a été mis à jour")
            .setContentIntent(open(ctx))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW),
    )

    fun failed(ctx: Context, name: String, message: String) = post(
        ctx, ID_FAILED,
        NotificationCompat.Builder(ctx, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Échec de la mise à jour de $name")
            .setContentText(message)
            .setContentIntent(open(ctx))
            .setAutoCancel(true),
    )
}

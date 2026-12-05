package fr.lampe.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import fr.lampe.App
import fr.lampe.R
import fr.lampe.ui.LampTile
import fr.lampe.ui.MainActivity

/** État de la lampe, partagé avec l'écran et la tuile (même processus). Écouteurs appelés sur le fil principal. */
object Light {
    enum class Mode { STEADY, STROBE, SOS }

    var on = false
        internal set
    var mode = Mode.STEADY
        internal set
    /** Éclairs par seconde réellement faits par le flash en stroboscope (0 : pas encore mesuré). */
    @Volatile var actualHz = 0f
        internal set
    /** Le clignotement passe par la caméra gardée ouverte (rapide) plutôt que par setTorchMode. */
    @Volatile var viaCamera = false
        internal set

    private val listeners = LinkedHashSet<() -> Unit>()
    fun listen(l: () -> Unit) { listeners += l }
    fun unlisten(l: () -> Unit) { listeners -= l }
    internal fun changed() = listeners.toList().forEach { it() }
}

/**
 * Garde la lampe allumée hors de l'app : service au premier plan, notification « Éteindre ».
 * Fait aussi clignoter le flash (stroboscope, SOS).
 */
class LightService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var blinker: Thread? = null
    private var torchCallback: CameraManager.TorchCallback? = null
    /** Le flash allumé par nous : son extinction par une autre app (caméra ouverte…) éteint la lampe. */
    @Volatile private var expectOn = false
    /**
     * Le flash a été vu allumé depuis notre dernier allumage. À l'inscription, Android annonce l'état
     * courant, parfois encore « éteint » juste après setTorchMode : sans ce garde-fou, la lampe se coupait aussitôt.
     */
    private var seenOn = false

    /**
     * Clignotement sur un fil à part, calé sur l'horloge (pas de dérive) : rapide et régulier même quand l'écran travaille.
     * Si le flash ne suit pas (chaque bascule prend du temps sur certains téléphones), il va au plus vite et
     * [Light.actualHz] dit la vitesse atteinte.
     */
    private fun startBlink(pattern: List<Long>) {
        stopBlink()
        val level = App.instance.prefs.level
        Light.actualHz = 0f
        blinker = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
            // Avec l'autorisation caméra : flash basculé image par image, bien plus rapide sur les vieux téléphones.
            val cam = if (CamFlash.allowed(this)) { Torch.set(this, false); CamFlash.open(this) } else null
            Light.viaCamera = cam != null
            if (Thread.currentThread().isInterrupted) { cam?.close(); return@Thread }
            // Au plus un changement par image : la caméra plafonne à fps / 2 éclairs par seconde.
            val cap = cam?.let { it.fps / 2f } ?: Float.MAX_VALUE
            val cycle = pattern.sum()
            var next = SystemClock.uptimeMillis()
            var since = next
            var flashes = 0
            var i = 0
            while (!Thread.currentThread().isInterrupted) {
                val lit = i % 2 == 0
                expectOn = lit
                if (cam != null) {
                    if (!cam.set(lit)) { val me = Thread.currentThread(); main.post { if (blinker === me) off() }; break }
                } else Torch.set(this, lit, level)
                if (lit) flashes++
                next += pattern[i]
                i = (i + 1) % pattern.size
                val now = SystemClock.uptimeMillis()
                if (now - since >= 1000) {
                    Light.actualHz = minOf(cap, flashes * 1000f / (now - since))
                    flashes = 0; since = now
                    main.post { Light.changed() }
                }
                val wait = next - now
                if (wait > 0) {
                    try { Thread.sleep(wait) } catch (_: InterruptedException) { break }
                } else if (-wait > cycle) next = now // trop en retard : on repart d'ici plutôt que de rattraper en rafale
            }
            cam?.close()
            Light.viaCamera = false
        }, "Clignotement").apply { start() }
    }

    private fun stopBlink() {
        // Jusqu'à 1,5 s : la caméra doit être refermée avant que setTorchMode puisse reprendre le flash.
        blinker?.let { it.interrupt(); runCatching { it.join(1500) } }
        blinker = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_OFF -> { off(); return START_NOT_STICKY }
            ACTION_ON -> {
                val mode = intent.getStringExtra(EXTRA_MODE)?.let { runCatching { Light.Mode.valueOf(it) }.getOrNull() } ?: Light.mode
                on(mode)
            }
            ACTION_REFRESH -> if (Light.on) on(Light.mode) else { off(); return START_NOT_STICKY }
            else -> if (!Light.on) { stopSelf(); return START_NOT_STICKY }
        }
        return START_NOT_STICKY
    }

    private fun on(mode: Light.Mode) {
        channel(this)
        runCatching {
            ServiceCompat.startForeground(
                this, NOTIF_ID, notification(mode),
                fgsType(mode),
            )
        }
        stopBlink()
        Light.on = true
        Light.mode = mode
        when (mode) {
            Light.Mode.STEADY -> {
                expectOn = true
                seenOn = false
                if (!Torch.set(this, true, App.instance.prefs.level)) { failed(); return }
            }
            Light.Mode.STROBE -> startBlink(Signal.strobe(App.instance.prefs.hz))
            Light.Mode.SOS -> startBlink(Signal.SOS)
        }
        watch()
        Light.changed()
        tile()
    }

    /** Type du service au premier plan : la caméra s'y ajoute quand elle sert au clignotement (exigé hors de l'app). */
    private fun fgsType(mode: Light.Mode): Int {
        val cam = mode != Light.Mode.STEADY && CamFlash.allowed(this) && Build.VERSION.SDK_INT >= 30
        var t = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        if (cam) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        return t
    }

    private fun failed() {
        off()
        android.widget.Toast.makeText(this, "Flash indisponible (caméra utilisée par une autre app ?)", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun off() {
        stopBlink()
        Light.actualHz = 0f
        expectOn = false
        Torch.set(this, false)
        unwatch()
        Light.on = false
        Light.changed()
        tile()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Flash éteint par quelqu'un d'autre (appareil photo, autre lampe) en mode continu : la lampe s'éteint. */
    private fun watch() {
        if (torchCallback != null) return
        val cm = getSystemService(CameraManager::class.java) ?: return
        val id = Torch.id(this) ?: return
        val cb = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (cameraId != id || Light.mode != Light.Mode.STEADY) return
                if (enabled) { seenOn = true; return }
                if (seenOn && expectOn && Light.on) off()
            }
            override fun onTorchModeUnavailable(cameraId: String) {
                // Caméra ouverte par une autre app : le flash n'est plus à nous.
                if (cameraId == id && seenOn && Light.on && Light.mode == Light.Mode.STEADY) off()
            }
        }
        cm.registerTorchCallback(cb, main)
        torchCallback = cb
    }

    private fun unwatch() {
        torchCallback?.let { getSystemService(CameraManager::class.java)?.unregisterTorchCallback(it) }
        torchCallback = null
    }

    override fun onDestroy() {
        stopBlink()
        unwatch()
        if (Light.on) { Torch.set(this, false); Light.on = false; Light.changed(); tile() }
        super.onDestroy()
    }

    private fun tile() {
        if (Build.VERSION.SDK_INT >= 24) runCatching { TileService.requestListeningState(this, ComponentName(this, LampTile::class.java)) }
    }

    private fun notification(mode: Light.Mode): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, LightService::class.java).setAction(ACTION_OFF),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(when (mode) { Light.Mode.STEADY -> "Lampe allumée"; Light.Mode.STROBE -> "Stroboscope"; Light.Mode.SOS -> "SOS en cours" })
            .setContentText("Touche « Éteindre » pour l'arrêter")
            .setContentIntent(open)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(R.drawable.ic_power, "Éteindre", stop)
            .build()
    }

    companion object {
        private const val ACTION_ON = "on"
        private const val ACTION_OFF = "off"
        private const val ACTION_REFRESH = "refresh"
        private const val EXTRA_MODE = "mode"
        private const val CHANNEL = "light"
        private const val NOTIF_ID = 1

        private fun channel(ctx: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lampe allumée", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            }
        }

        fun on(ctx: Context, mode: Light.Mode = Light.Mode.STEADY) =
            ContextCompat.startForegroundService(ctx, Intent(ctx, LightService::class.java).setAction(ACTION_ON).putExtra(EXTRA_MODE, mode.name))

        fun off(ctx: Context) {
            if (!Light.on) { Torch.set(ctx, false); return }
            ctx.startService(Intent(ctx, LightService::class.java).setAction(ACTION_OFF))
        }

        fun toggle(ctx: Context) = if (Light.on) off(ctx) else on(ctx)

        /** Vitesse ou intensité changée : la lampe allumée la reprend. */
        fun refresh(ctx: Context) {
            if (Light.on) ContextCompat.startForegroundService(ctx, Intent(ctx, LightService::class.java).setAction(ACTION_REFRESH))
        }

        fun notifGranted(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
}

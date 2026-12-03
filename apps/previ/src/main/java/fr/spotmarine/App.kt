package fr.spotmarine

import android.app.Application
import fr.spotmarine.alerts.AlertWorker
import fr.spotmarine.alerts.Notifier
import fr.spotmarine.net.TrustBundle
import org.osmdroid.config.Configuration
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        TrustBundle.install(this)
        val prefs = fr.spotmarine.data.Prefs(this)
        fr.spotmarine.util.Units.wind = prefs.windUnit
        fr.suite.core.ui.Theme.apply(prefs.theme)
        fr.suite.core.ui.SuiteTheme.follow(this) { fr.suite.core.ui.Theme.apply(prefs.theme) }
        Configuration.getInstance().apply {
            userAgentValue = BuildConfig.APPLICATION_ID
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
            tileFileSystemCacheMaxBytes = 80L * 1024 * 1024
            tileFileSystemCacheTrimBytes = 60L * 1024 * 1024
            expirationOverrideDuration = 30L * 24 * 3600 * 1000 // tuiles gardées 30 jours : économie réseau
        }
        Notifier.createChannel(this)
        AlertWorker.schedule(this)
    }
}

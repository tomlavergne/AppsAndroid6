package fr.carte

import android.app.Application
import fr.carte.data.Db
import fr.carte.data.Prefs
import fr.carte.net.TrustBundle
import fr.carte.share.TileStore
import fr.carte.share.Zones
import fr.suite.core.ui.SuiteTheme
import org.osmdroid.config.Configuration
import java.io.File

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var db: Db
    /** Stockage de carte de toute la suite (voir TileProvider). */
    lateinit var tiles: TileStore

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        db = Db(this)
        tiles = TileStore(this)
        prefs.applyTheme()
        SuiteTheme.follow(this) { prefs.applyTheme() }
        // Android 6 : racines Let's Encrypt ajoutées (nos requêtes, celles du stockage commun et de MapLibre).
        TrustBundle.install(this)
        // osmdroid : tuiles lues dans le stockage commun ; son propre cache ne sert qu'en secours.
        Configuration.getInstance().apply {
            userAgentValue = fr.carte.data.Online.USER_AGENT
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
            tileFileSystemCacheMaxBytes = 20L * 1024 * 1024
            tileFileSystemCacheTrimBytes = 15L * 1024 * 1024
        }
        // Zones hors ligne interrompues : on reprend.
        Thread { runCatching { Zones.resume() } }.start()
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

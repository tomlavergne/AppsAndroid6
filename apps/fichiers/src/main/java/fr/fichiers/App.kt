package fr.fichiers

import android.app.Application
import fr.fichiers.data.Prefs
import fr.fichiers.fs.Trash
import fr.suite.core.ui.SuiteTheme

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var trash: Trash

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        trash = Trash(this)
        prefs.applyTheme()
        SuiteTheme.follow(this) { prefs.applyTheme() }
        // Corbeille : ce qui y est depuis plus de 30 jours part pour de bon.
        Thread { runCatching { trash.purge(System.currentTimeMillis()) } }.start()
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

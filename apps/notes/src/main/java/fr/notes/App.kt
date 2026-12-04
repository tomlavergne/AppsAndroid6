package fr.notes

import android.app.Application
import fr.notes.data.Db
import fr.notes.data.Prefs
import fr.suite.core.ui.SuiteTheme

class App : Application() {
    lateinit var prefs: Prefs
    lateinit var db: Db

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        db = Db(this)
        prefs.applyTheme()
        SuiteTheme.follow(this) { prefs.applyTheme() }
        // Corbeille : les notes de plus de 30 jours partent pour de bon.
        Thread { runCatching { db.purge(System.currentTimeMillis()) } }.start()
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

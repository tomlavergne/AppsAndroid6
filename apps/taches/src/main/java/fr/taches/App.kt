package fr.taches

import android.app.Application
import fr.taches.alarm.Notifier
import fr.taches.data.Db
import fr.taches.data.Prefs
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
        Notifier.channel(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}

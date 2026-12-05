package fr.habitudes

import android.app.Application
import fr.habitudes.alarm.Notifier
import fr.habitudes.data.Db
import fr.habitudes.data.Prefs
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

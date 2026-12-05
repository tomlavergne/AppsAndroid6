package fr.agenda

import android.app.Application
import fr.agenda.alarm.Notifier
import fr.agenda.data.Prefs
import fr.agenda.sync.SyncJob
import fr.agenda.sync.TrustBundle
import fr.suite.core.ui.SuiteTheme

class App : Application() {
    lateinit var prefs: Prefs

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = Prefs(this)
        prefs.applyTheme()
        SuiteTheme.follow(this) { prefs.applyTheme() }
        TrustBundle.install(this)
        Notifier.channel(this)
        runCatching { SyncJob.schedule(this) }
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
